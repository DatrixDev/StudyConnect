    #!/usr/bin/env python3
"""StudyConnect releases and XFCE session bridge. Python stdlib, Ubuntu only."""
import argparse
import json
import os
from pathlib import Path
import re
import signal
import socket
import ssl
import struct
import subprocess
import sys
import tarfile
import time

SERVICE = "studyconnect-admin.service"
TCP_PORTS = {2006, 2007}
UDP_PORTS = {50000, 50001}


def command(args, *, env=None, timeout=30, check=True):
    result = subprocess.run(args, env=env, text=True, capture_output=True, timeout=timeout)
    if check and result.returncode:
        raise RuntimeError(f"{args[0]} failed (exit {result.returncode}); check the local journal")
    return result


def manager_env():
    env = os.environ.copy()
    env["XDG_RUNTIME_DIR"] = f"/run/user/{os.getuid()}"
    env["DBUS_SESSION_BUS_ADDRESS"] = f"unix:path={env['XDG_RUNTIME_DIR']}/bus"
    return env


def systemctl(*args, check=True):
    return command(["systemctl", "--user", *args], env=manager_env(), timeout=50, check=check)


def service_pid():
    pid = int(systemctl("show", SERVICE, "--property=MainPID", "--value").stdout.strip())
    if pid <= 0:
        raise RuntimeError("Managed Admin is not running; finish the one-time setup first")
    return pid


def process_env(pid):
    return dict(item.decode().split("=", 1) for item in
                Path(f"/proc/{pid}/environ").read_bytes().split(b"\0") if b"=" in item)


def verify_gui(data):
    if data.get("uid") != os.getuid() or not re.fullmatch(r":\d+(?:\.\d+)?", data.get("DISPLAY", "")):
        raise RuntimeError("No saved local X11 session for this user")
    auth = Path(data.get("XAUTHORITY", ""))
    if not auth.is_file() or auth.stat().st_uid != os.getuid():
        raise RuntimeError("Missing XAUTHORITY owned by the deployment user")
    matches = []
    for proc in Path("/proc").iterdir():
        if not proc.name.isdigit():
            continue
        try:
            if proc.stat().st_uid == os.getuid() and (proc / "comm").read_text().strip() == "xfce4-session":
                if process_env(proc.name).get("DISPLAY") == data["DISPLAY"]:
                    matches.append(proc.name)
        except (OSError, UnicodeError):
            continue
    if not matches:
        raise RuntimeError("Saved XFCE session is no longer alive; existing Server will not be stopped")
    env = os.environ.copy()
    for key in ("DISPLAY", "XAUTHORITY", "DBUS_SESSION_BUS_ADDRESS", "XDG_RUNTIME_DIR"):
        if data.get(key):
            env[key] = data[key]
    command(["xdpyinfo"], env=env, timeout=5)
    return env


def gui_env(root):
    return verify_gui(json.loads((root / "shared/gui-session.json").read_text()))


def capture_session(root):
    data = {key: os.environ.get(key, "") for key in
            ("DISPLAY", "XAUTHORITY", "DBUS_SESSION_BUS_ADDRESS", "XDG_RUNTIME_DIR")}
    data["XAUTHORITY"] = data["XAUTHORITY"] or str(Path.home() / ".Xauthority")
    data["uid"] = os.getuid()
    verify_gui(data)
    # Never silently move an already-running Admin to another desktop.
    active = command(["systemctl", "--user", "is-active", "--quiet", SERVICE], env=manager_env(), check=False)
    if active.returncode == 0 and process_env(service_pid()).get("DISPLAY") != data["DISPLAY"]:
        raise RuntimeError("Admin is running on another DISPLAY; keep that XFCE session")
    destination = root / "shared/gui-session.json"
    temporary = destination.with_suffix(".tmp")
    with temporary.open("w") as output:
        os.chmod(temporary, 0o600)
        json.dump(data, output)
    os.replace(temporary, destination)
    systemctl("start", SERVICE)
    print("XFCE session saved; Admin service started (or already running)")


def classpath(root):
    return f"{root}/shared:{root}/current/server.jar:{root}/current/lib/*"


def run_admin(root):
    env = gui_env(root)
    env["STUDYCONNECT_RELEASE"] = (root / "current").resolve(strict=True).name
    os.chdir(root)
    os.execvpe("/usr/bin/java", ["/usr/bin/java", "-Xms128m", "-Xmx768m", "-Dfile.encoding=UTF-8",
                              "-cp", classpath(root), "com.studyconnect.server.ServerApplication", "--auto-start"], env)


def owned_ports(pid):
    inodes = set()
    for fd in Path(f"/proc/{pid}/fd").iterdir():
        try:
            link = os.readlink(fd)
            if link.startswith("socket:["):
                inodes.add(link[8:-1])
        except OSError:
            continue
    tcp, udp = set(), set()
    for name, ports, state in [("tcp", tcp, "0A"), ("tcp6", tcp, "0A"),
                               ("udp", udp, "07"), ("udp6", udp, "07")]:
        for line in Path(f"/proc/{pid}/net/{name}").read_text().splitlines()[1:]:
            fields = line.split()
            if fields[9] in inodes and fields[3] == state:
                ports.add(int(fields[1].rsplit(":", 1)[1], 16))
    return tcp, udp


class IncompleteResponse(RuntimeError):
    pass


def read_exact(stream, length):
    data = bytearray()
    while len(data) < length:
        chunk = stream.recv(length - len(data))
        if not chunk:
            raise IncompleteResponse("Incomplete TCP health response")
        data.extend(chunk)
    return bytes(data)


def utf(value):
    data = value.encode("ascii")
    return struct.pack(">H", len(data)) + data


def ping_exchange(stream):
    stream.sendall(utf("deploy-health") + utf("PING") + b"\0" + utf("") + struct.pack(">q", int(time.time() * 1000)))
    def field():
        length, = struct.unpack(">H", read_exact(stream, 2))
        return read_exact(stream, length)
    header, request_id, status, _message, data = [field() for _ in range(5)]
    read_exact(stream, 8)
    if (header, request_id, status, data) != (b"RESPONSE", b"deploy-health", b"SUCCESS", b"PONG"):
        raise RuntimeError("TCP application PING failed")


def tls_context():
    # Only a liveness probe over loopback: no password or token is sent, so the (usually self-signed) certificate
    # is not verified. The Server offers TLS 1.2/1.3 on the same port (server.tls.mode).
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_CLIENT)
    context.check_hostname = False
    context.verify_mode = ssl.CERT_NONE
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    return context


def ping():
    try:
        with socket.create_connection(("127.0.0.1", 2006), timeout=3) as stream:
            ping_exchange(stream)
        return
    except (IncompleteResponse, ConnectionResetError, BrokenPipeError):
        # server.tls.mode=required closes plain connections without answering: retry the same PING over TLS.
        pass
    try:
        with socket.create_connection(("127.0.0.1", 2006), timeout=3) as raw:
            with tls_context().wrap_socket(raw) as stream:
                ping_exchange(stream)
    except ssl.SSLError as error:
        raise RuntimeError("TCP application PING failed over plain TCP and TLS") from error


def health(root, require_ai=False):
    pid = service_pid()
    env = process_env(pid)
    if env.get("STUDYCONNECT_RELEASE") != (root / "current").resolve().name:
        raise RuntimeError("Running process does not match current release")
    tcp, udp = owned_ports(pid)
    if not (TCP_PORTS | ({8081} if require_ai else set())) <= tcp or not UDP_PORTS <= udp:
        raise RuntimeError("Admin does not own all required TCP/UDP listeners")
    ping()
    # Use exactly the running service's env, including its local DB password override.
    command(["/usr/bin/java", "-Djava.awt.headless=true", "-cp", classpath(root),
             "com.studyconnect.server.DeploymentDatabaseCheck"], env=env, timeout=20)


def wait_healthy(root, require_ai, timeout=60):
    deadline = time.monotonic() + timeout
    while True:
        try:
            health(root, require_ai)
            return
        except (OSError, RuntimeError, subprocess.SubprocessError, ValueError):
            if time.monotonic() >= deadline:
                raise RuntimeError("Health check timed out: inspect journalctl --user -u " + SERVICE)
            time.sleep(2)


def preflight(root):
    if not (root / "current").is_symlink():
        raise RuntimeError("No rollback release: finish the one-time bootstrap")
    current = (root / "current").resolve(strict=True)
    if current.parent != (root / "releases").resolve() or not (current / "server.jar").is_file():
        raise RuntimeError("current must point to a complete local release")
    if not (root / "shared/database.properties").is_file():
        raise RuntimeError("External database.properties is missing; refusing deployment")
    env = gui_env(root)
    pid = service_pid()
    if process_env(pid).get("DISPLAY") != env["DISPLAY"]:
        raise RuntimeError("Saved desktop does not match the running Admin")
    require_ai = 8081 in owned_ports(pid)[0]
    health(root, require_ai)
    return current, require_ai


def point_current(root, release):
    temporary = root / f".current-{os.getpid()}"
    temporary.symlink_to(release)
    os.replace(temporary, root / "current")


def activate(root, release):
    previous, require_ai = preflight(root)  # All validation BEFORE stop.
    try:
        systemctl("stop", SERVICE)
        point_current(root, release)
        systemctl("reset-failed", SERVICE)
        systemctl("start", SERVICE)
        wait_healthy(root, require_ai)
    except BaseException:
        print("Deployment failed; restoring previous release", file=sys.stderr)
        try:
            systemctl("stop", SERVICE, check=False)
            point_current(root, previous)
            systemctl("reset-failed", SERVICE)
            systemctl("start", SERVICE)
            wait_healthy(root, require_ai)
        except BaseException as rollback_error:
            raise RuntimeError("Deployment AND rollback failed; inspect the local service journal") from rollback_error
        print("Rollback healthy; deployment still returns failure", file=sys.stderr)
        raise
    print(f"Deployment healthy: {release.name}")


def unpack(root, archive, release_id):
    if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._-]{0,100}", release_id):
        raise RuntimeError("Invalid release ID")
    release = root / "releases" / release_id
    if release.exists():
        raise RuntimeError("Release already exists; use a new release ID")
    with tarfile.open(archive, "r:gz") as bundle:
        members = bundle.getmembers()
        for item in members:
            if not item.isfile() or not re.fullmatch(r"server\.jar|RELEASE|lib/[\w.+-]+\.jar|deploy/runtime\.py", item.name):
                raise RuntimeError("Unexpected archive member (links/data/config are not permitted)")
        if sum(item.size for item in members) > 200 * 1024 * 1024:
            raise RuntimeError("Bundle exceeds 200 MB")
        names = [item.name for item in members]
        if len(names) != len(set(names)) or not {"server.jar", "deploy/runtime.py", "RELEASE"} <= set(names):
            raise RuntimeError("Incomplete or duplicate archive members")
        if not any(name.startswith("lib/common-") for name in names):
            raise RuntimeError("Common runtime JAR missing")
        release.mkdir(parents=True)
        for item in members:
            path = release / item.name
            path.parent.mkdir(parents=True, exist_ok=True)
            with bundle.extractfile(item) as source, path.open("wb") as output:
                output.write(source.read())
    return release


def deploy(root, archive, release_id):
    import fcntl  # Only the remote Ubuntu command needs flock.
    with (root / "shared/deploy.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        preflight(root)
        release = unpack(root, archive, release_id)
        activate(root, release)  # Recheck graphical session after unpacking.


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["session", "run", "preflight", "health", "deploy", "unpack"])
    parser.add_argument("--root", type=Path, default=Path("/opt/studyconnect"))
    parser.add_argument("--archive", type=Path)
    parser.add_argument("--release")
    args = parser.parse_args()
    root = args.root.resolve()
    os.chdir(root)
    if args.action in {"deploy", "unpack"} and (not args.archive or not args.release):
        parser.error("--archive and --release are required")
    def interrupted(_signum, _frame):
        raise RuntimeError("Deployment interrupted")
    if args.action == "deploy":
        signal.signal(signal.SIGTERM, interrupted)
        signal.signal(signal.SIGHUP, interrupted)
    if args.action == "session": capture_session(root)
    elif args.action == "run": run_admin(root)
    elif args.action == "preflight": preflight(root); print("Preflight OK")
    elif args.action == "health": health(root); print("Health OK")
    elif args.action == "deploy": deploy(root, args.archive, args.release)
    else: print(unpack(root, args.archive, args.release))


if __name__ == "__main__":
    try:
        main()
    except Exception as exception:
        print(f"ERROR: {exception}", file=sys.stderr)
        sys.exit(1)
