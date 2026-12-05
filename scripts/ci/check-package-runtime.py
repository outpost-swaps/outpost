"""Check that a built package's Java runtime has every module the app needs.

    python3 scripts/ci/check-package-runtime.py <the package's runtime folder>

The list is scripts/package/runtime-modules.txt (jpackage's default set plus jdk.charsets, without which
every QR code fails). Reads the runtime's module image with the build JDK's jimage.
"""
import os
import pathlib
import subprocess
import sys


def fail(message):
    print(f"FAIL: {message}")
    sys.exit(1)


def main():
    if len(sys.argv) != 2:
        fail("usage: check-package-runtime.py <runtime folder>")
    runtime = pathlib.Path(sys.argv[1])
    images = [p for p in runtime.rglob("modules") if p.parent.name == "lib" and p.is_file()]
    if len(images) != 1:
        fail(f"expected one lib/modules under {runtime}, found {len(images)}")
    java_home = os.environ.get("JAVA_HOME", "")
    jimage = pathlib.Path(java_home) / "bin" / ("jimage.exe" if os.name == "nt" else "jimage")
    if not jimage.is_file():
        fail(f"jimage not found at {jimage} (set JAVA_HOME to the JDK the package was built with)")
    listing = subprocess.run([str(jimage), "list", str(images[0])], capture_output=True, text=True, check=True).stdout
    present = {line[len("Module: "):].strip() for line in listing.splitlines() if line.startswith("Module: ")}
    wanted_file = pathlib.Path(__file__).resolve().parents[2] / "scripts" / "package" / "runtime-modules.txt"
    wanted = {name.strip() for name in wanted_file.read_text().split(",") if name.strip()}
    missing = sorted(wanted - present)
    if missing:
        fail(f"the runtime is missing {len(missing)} module(s): {', '.join(missing)}")
    print(f"OK: the runtime has all {len(wanted)} modules, including jdk.charsets")


if __name__ == "__main__":
    main()
