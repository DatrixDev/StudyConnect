"""Local safety tests: temporary files and mocked services only, never SSH/deploy."""
import importlib.util
import io
from pathlib import Path
import struct
import tarfile
import tempfile
import unittest
import unittest.mock
from unittest.mock import patch, call
import zipfile

DEPLOY = Path(__file__).resolve().parents[1]


def load(name):
    spec = importlib.util.spec_from_file_location(name, DEPLOY / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


runtime = load("runtime")
bundle = load("bundle")


class DeploymentTests(unittest.TestCase):
    def test_missing_gui_never_stops_existing_server(self):
        with patch.object(runtime, "preflight", side_effect=RuntimeError("No GUI")), \
                patch.object(runtime, "systemctl") as service, patch.object(runtime, "point_current") as switch:
            with self.assertRaisesRegex(RuntimeError, "No GUI"):
                runtime.activate(Path("/app"), Path("/app/releases/new"))
            service.assert_not_called()
            switch.assert_not_called()

    def test_success_switches_only_after_preflight_and_stop(self):
        events = []
        root, old, new = Path("/app"), Path("/app/releases/old"), Path("/app/releases/new")
        with patch.object(runtime, "preflight", side_effect=lambda r: events.append("preflight") or (old, True)), \
                patch.object(runtime, "systemctl", side_effect=lambda *a, **k: events.append(a[0])), \
                patch.object(runtime, "point_current", side_effect=lambda *a: events.append("switch")), \
                patch.object(runtime, "wait_healthy", side_effect=lambda *a: events.append("health")):
            runtime.activate(root, new)
        self.assertEqual(["preflight", "stop", "switch", "reset-failed", "start", "health"], events)

    def test_health_failure_restores_old_release_and_ai_requirement(self):
        root, old, new = Path("/app"), Path("/app/releases/old"), Path("/app/releases/new")
        with patch.object(runtime, "preflight", return_value=(old, True)), \
                patch.object(runtime, "systemctl") as service, \
                patch.object(runtime, "point_current") as switch, \
                patch.object(runtime, "wait_healthy", side_effect=[RuntimeError("New unhealthy"), None]) as health:
            with self.assertRaisesRegex(RuntimeError, "New unhealthy"):
                runtime.activate(root, new)
            self.assertEqual([call(root, new), call(root, old)], switch.call_args_list)
            self.assertEqual([call(root, True), call(root, True)], health.call_args_list)
            self.assertEqual(2, service.call_args_list.count(call("start", runtime.SERVICE)))

    def test_failure_to_restore_is_reported_not_hidden(self):
        with patch.object(runtime, "preflight", return_value=(Path("/old"), False)), \
                patch.object(runtime, "systemctl"), patch.object(runtime, "point_current"), \
                patch.object(runtime, "wait_healthy", side_effect=RuntimeError("Unhealthy")):
            with self.assertRaisesRegex(RuntimeError, "AND rollback failed"):
                runtime.activate(Path("/app"), Path("/new"))

    def test_expired_xfce_session_fails_before_touching_service(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            auth = root / "authority"
            auth.write_text("test")
            proc = root / "proc"
            proc.mkdir()
            uid = auth.stat().st_uid
            actual_path = Path
            def paths(value):
                return proc if value == "/proc" else actual_path(value)
            with patch.object(runtime.os, "getuid", return_value=uid, create=True), \
                    patch.object(runtime, "Path", side_effect=paths), patch.object(runtime, "command") as command:
                with self.assertRaisesRegex(RuntimeError, "no longer alive"):
                    runtime.verify_gui({"uid": uid, "DISPLAY": ":10.0", "XAUTHORITY": str(auth)})
                command.assert_not_called()

    def test_invalid_display_is_rejected(self):
        with patch.object(runtime.os, "getuid", return_value=1, create=True):
            with self.assertRaises(RuntimeError):
                runtime.verify_gui({"uid": 1, "DISPLAY": "remote:10"})

    def archive(self, path, name, symlink=False):
        with tarfile.open(path, "w:gz") as archive:
            member = tarfile.TarInfo(name)
            if symlink:
                member.type = tarfile.SYMTYPE
                member.linkname = "/etc/passwd"
                archive.addfile(member)
            else:
                member.size = 1
                archive.addfile(member, io.BytesIO(b"x"))

    def test_archive_rejects_paths_links_and_runtime_data(self):
        for name, symlink in [("../escape", False), ("/absolute", False),
                              ("server-data/config/server.properties", False), ("server.jar", True)]:
            with self.subTest(name=name), tempfile.TemporaryDirectory() as temp:
                root = Path(temp)
                archive = root / "bad.tar.gz"
                self.archive(archive, name, symlink)
                with self.assertRaises(RuntimeError):
                    runtime.unpack(root, archive, "test")
                self.assertFalse((root / "releases/test").exists())

    def test_invalid_release_id_cannot_escape_releases(self):
        with self.assertRaisesRegex(RuntimeError, "Invalid release ID"):
            runtime.unpack(Path("/app"), Path("unused"), "../shared")

    def test_bundle_removes_database_credentials_and_roundtrips_release(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            target = root / "target"
            (target / "lib").mkdir(parents=True)
            with zipfile.ZipFile(target / "server-1.jar", "w") as jar:
                jar.writestr("database.properties", "db.password=must-not-be-shipped")
                jar.writestr("example.class", b"unit-fixture")
            (target / "lib/common-1.jar").write_bytes(b"unit-fixture")
            output = root / "bundle.tar.gz"
            bundle.build(target, output, "unit-test")
            release = runtime.unpack(root, output, "unit-test")
            with zipfile.ZipFile(release / "server.jar") as jar:
                self.assertNotIn("database.properties", jar.namelist())
                self.assertIn("example.class", jar.namelist())
            self.assertEqual("unit-test\n", (release / "RELEASE").read_text())
            self.assertTrue((release / "lib/common-1.jar").exists())

    def test_health_rejects_ports_owned_by_different_release(self):
        with patch.object(runtime, "service_pid", return_value=123), \
                patch.object(runtime, "process_env", return_value={"STUDYCONNECT_RELEASE": "wrong"}), \
                patch.object(runtime, "ping") as ping:
            with self.assertRaisesRegex(RuntimeError, "does not match"):
                runtime.health(Path(tempfile.gettempdir()) / "app")
            ping.assert_not_called()

    def ping_socket(self, response):
        class Peer:
            def __init__(self): self.data = bytearray(response); self.sent = b""
            def __enter__(self): return self
            def __exit__(self, *args): pass
            def sendall(self, data): self.sent = data
            def recv(self, count):
                # Deliberately fragment the TCP response into one-byte reads.
                data = bytes(self.data[:1]); del self.data[:1]; return data
        return Peer()

    def test_ping_uses_real_protocol_and_handles_fragmented_tcp_reads(self):
        fields = ["RESPONSE", "deploy-health", "SUCCESS", "OK", "PONG"]
        peer = self.ping_socket(b"".join(runtime.utf(f) for f in fields) + struct.pack(">q", 1000))
        with patch.object(runtime.socket, "create_connection", return_value=peer), \
                patch.object(runtime.time, "time", return_value=1):
            runtime.ping()
        expected = runtime.utf("deploy-health") + runtime.utf("PING") + b"\0" + runtime.utf("") + struct.pack(">q", 1000)
        self.assertEqual(expected, peer.sent)

    def test_ping_retries_over_tls_when_the_server_requires_it(self):
        fields = ["RESPONSE", "deploy-health", "SUCCESS", "OK", "PONG"]
        plain = self.ping_socket(b"")
        raw = self.ping_socket(b"")
        tls = self.ping_socket(b"".join(runtime.utf(f) for f in fields) + struct.pack(">q", 1000))
        context = unittest.mock.Mock()
        context.wrap_socket.return_value = tls
        with patch.object(runtime.socket, "create_connection", side_effect=[plain, raw]), \
                patch.object(runtime, "tls_context", return_value=context):
            runtime.ping()
        context.wrap_socket.assert_called_once_with(raw)
        self.assertTrue(tls.sent.startswith(runtime.utf("deploy-health") + runtime.utf("PING")))

    def test_ping_does_not_fall_back_to_tls_after_a_wrong_plain_answer(self):
        fields = ["RESPONSE", "deploy-health", "SUCCESS", "OK", "NOT-PONG"]
        peer = self.ping_socket(b"".join(runtime.utf(f) for f in fields) + struct.pack(">q", 1000))
        with patch.object(runtime.socket, "create_connection", return_value=peer), \
                patch.object(runtime, "tls_context") as context:
            with self.assertRaisesRegex(RuntimeError, "PING failed"):
                runtime.ping()
        context.assert_not_called()

    def test_tls_probe_accepts_only_tls_1_2_and_newer(self):
        context = runtime.tls_context()
        self.assertEqual(runtime.ssl.TLSVersion.TLSv1_2, context.minimum_version)
        self.assertFalse(context.check_hostname)

    def test_ping_rejects_an_unrelated_service_response(self):
        fields = ["RESPONSE", "deploy-health", "SUCCESS", "OK", "NOT-PONG"]
        peer = self.ping_socket(b"".join(runtime.utf(f) for f in fields) + struct.pack(">q", 1000))
        with patch.object(runtime.socket, "create_connection", return_value=peer):
            with self.assertRaisesRegex(RuntimeError, "PING failed"):
                runtime.ping()


if __name__ == "__main__":
    unittest.main()
