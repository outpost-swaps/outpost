"""Check that a built package carries a working Tor for its own platform.

    python3 scripts/ci/check-package-tor.py <folder with the app's jars> <linux64|macos|windows>

Fails (exit 1, with a ::error:: line) unless:
  - exactly one Tor jar is in the folder, tor-binary-<platform>.jar, and tor-binary-geoip.jar
    is there too, and none of the old JitPack Tor jars (tor-binary-*-0.4.8.9.jar);
  - the tor program inside it runs here and reports Tor 0.4.9 or later. On Apple silicon an
    invalid code signature stops the program at once, so this also checks the signature.
"""

import io
import os
import re
import subprocess
import sys
import tarfile
import tempfile
import zipfile

RESOURCE = {
    "linux64": "native/linux/x64/tor.tar.xz",
    "macos": "native/osx/x64/tor.tar.xz",
    "windows": "native/windows/x86/tor.tar.xz",
}
PROGRAM = {"linux64": "tor", "macos": "tor", "windows": "tor.exe"}


def fail(message):
    print(f"::error title=tor::{message}")
    sys.exit(1)


def main():
    if len(sys.argv) != 3 or sys.argv[2] not in RESOURCE:
        fail("usage: check-package-tor.py <folder> <linux64|macos|windows>")
    folder, platform = sys.argv[1], sys.argv[2]
    names = sorted(os.listdir(folder))
    tor_jars = [n for n in names if n.startswith("tor-binary-") and n.endswith(".jar")]
    expected = sorted([f"tor-binary-{platform}.jar", "tor-binary-geoip.jar"])
    if tor_jars != expected:
        fail(f"{folder} has Tor jars {tor_jars}, expected exactly {expected}")

    with zipfile.ZipFile(os.path.join(folder, f"tor-binary-{platform}.jar")) as jar:
        archive = jar.read(RESOURCE[platform])
    with zipfile.ZipFile(os.path.join(folder, "tor-binary-geoip.jar")) as jar:
        if not {"geoip", "geoip6"} <= set(jar.namelist()):
            fail("tor-binary-geoip.jar has no geoip / geoip6")

    with tempfile.TemporaryDirectory() as work:
        with tarfile.open(fileobj=io.BytesIO(archive), mode="r:xz") as tar:
            for member in tar.getmembers():
                if member.issym() or member.islnk() or member.name.startswith("/") or ".." in member.name.split("/"):
                    fail(f"unexpected entry {member.name} in the Tor archive")
            tar.extractall(work)
        program = os.path.join(work, PROGRAM[platform])
        if not os.path.isfile(program):
            fail(f"no {PROGRAM[platform]} in {RESOURCE[platform]}")
        os.chmod(program, 0o755)
        env = dict(os.environ)
        if platform == "linux64":
            env["LD_LIBRARY_PATH"] = work
        try:
            result = subprocess.run([program, "--version"], capture_output=True, text=True, timeout=60, env=env, cwd=work)
        except OSError as error:
            fail(f"the bundled Tor does not start: {error}")
        output = (result.stdout + result.stderr).strip()
        match = re.search(r"Tor version (\d+)\.(\d+)\.(\d+)\.(\d+)", output)
        if result.returncode != 0 or not match:
            fail(f"the bundled Tor does not run (exit {result.returncode}): {output[:300]}")
        version = tuple(int(part) for part in match.groups())
        if version < (0, 4, 9, 0):
            fail(f"the bundled Tor is {'.'.join(map(str, version))}, older than 0.4.9")
        print(f"::notice title=tor::the {platform} package carries Tor {'.'.join(map(str, version))} and it runs on this machine")


if __name__ == "__main__":
    main()
