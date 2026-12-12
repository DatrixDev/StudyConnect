#!/usr/bin/env python3
"""Package only the Server, Common/runtime dependencies and release launcher."""
import argparse
import io
from pathlib import Path
import tarfile
import zipfile


def build(target, output, revision):
    jars = list(target.glob("server-*.jar"))
    libraries = sorted((target / "lib").glob("*.jar"))
    if len(jars) != 1 or not any(p.name.startswith("common-") for p in libraries):
        raise RuntimeError("Build server with -Pdeploy-dist first; runtime/Common JAR is missing")
    # Credentials on the runner must never replace the VPS database configuration.
    sanitized = io.BytesIO()
    with zipfile.ZipFile(jars[0]) as original, zipfile.ZipFile(sanitized, "w", zipfile.ZIP_DEFLATED) as jar:
        for member in original.infolist():
            if member.filename != "database.properties":
                jar.writestr(member, original.read(member))
    output.parent.mkdir(parents=True, exist_ok=True)
    with tarfile.open(output, "w:gz") as archive:
        def add_bytes(name, data):
            member = tarfile.TarInfo(name)
            member.size = len(data)
            member.mode = 0o644
            archive.addfile(member, io.BytesIO(data))
        add_bytes("server.jar", sanitized.getvalue())
        add_bytes("RELEASE", (revision + "\n").encode())
        add_bytes("deploy/runtime.py", Path(__file__).with_name("runtime.py").read_bytes())
        for library in libraries:
            add_bytes("lib/" + library.name, library.read_bytes())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", type=Path, default=Path("server/target"))
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--revision", required=True)
    args = parser.parse_args()
    build(args.target, args.output, args.revision)
    print(f"Bundle built: {args.output}")
