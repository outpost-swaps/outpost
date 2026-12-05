"""Repack a verified Tor Expert Bundle into the jar layout netlayer loads.

Called by fetch-tor.sh after the bundles' hashes and signatures were checked. netlayer
looks for one archive per platform at native/<os>/<arch>/tor.tar.xz (the old Bisq/JitPack
"tor-binary" layout): tor and its libraries at the top (no pluggable transports: Outpost
uses no bridges). Only these paths exist in netlayer: native/osx/x64, native/linux/x64
and native/windows/x86, so the 64-bit Windows Tor goes under "x86" (the path is only a
name) and macOS gets one universal binary (Intel + Apple silicon, combined with lipo and
signed ad hoc, because the Tor Project's arm64 binary does not pass a strict signature
check on its own and Apple silicon refuses arm64 code without a valid signature).

The geoip files go into a separate jar at its root, as before.

Output is reproducible: fixed file order, owner, permissions and dates.
"""

import argparse
import io
import lzma
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile

FIXED_TIME = 1794268800  # 2026-11-10 00:00:00 UTC, the bundle's release day
ZIP_TIME = (2026, 11, 10, 0, 0, 0)

PLATFORMS = {
    # platform: (bundles, resource path)
    "linux64": (["linux-x86_64"], "native/linux/x64/tor.tar.xz"),
    "windows": (["windows-x86_64"], "native/windows/x86/tor.tar.xz"),
    "macos": (["macos-x86_64", "macos-aarch64"], "native/osx/x64/tor.tar.xz"),
}
LEFT_OUT = {"tor-gencert.exe"}  # relay tool, not needed by a client


def extract(bundle_path, into):
    with tarfile.open(bundle_path, "r:gz") as archive:
        for member in archive.getmembers():
            name = member.name
            if not (name.startswith("tor/") or name.startswith("data/")):
                continue
            if member.issym() or member.islnk() or ".." in name.split("/"):
                raise SystemExit(f"repack_tor: unexpected entry {name} in {bundle_path}")
            target = os.path.join(into, name)
            if member.isdir():
                os.makedirs(target, exist_ok=True)
                continue
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with archive.extractfile(member) as source, open(target, "wb") as dest:
                shutil.copyfileobj(source, dest)
            os.chmod(target, 0o755 if member.mode & 0o111 else 0o644)


def stage(tor_dir, into):
    """tor/<files> -> <files>: tor and its libraries only.

    The pluggable transports (bridges) are left out: Outpost never configures bridges, and
    0.1.0 shipped without them too. They would triple the size of every package.
    """
    os.makedirs(into, exist_ok=True)
    for name in sorted(os.listdir(tor_dir)):
        source = os.path.join(tor_dir, name)
        if os.path.isfile(source) and name not in LEFT_OUT:
            shutil.copy2(source, os.path.join(into, name))


def is_macho(path):
    with open(path, "rb") as handle:
        magic = handle.read(4)
    return magic in (b"\xcf\xfa\xed\xfe", b"\xfe\xed\xfa\xcf", b"\xca\xfe\xba\xbe")


def universal_macos(intel_tor, arm_tor, into):
    if sys.platform != "darwin":
        raise SystemExit("repack_tor: the macOS jar needs lipo and codesign, so it is built on macOS")
    stage(intel_tor, into)
    for root, _dirs, files in os.walk(into):
        for name in files:
            path = os.path.join(root, name)
            if not is_macho(path):
                continue
            relative = os.path.relpath(path, into)
            arm = os.path.join(arm_tor, relative)
            subprocess.run(["lipo", "-create", path, arm, "-output", path + ".universal"], check=True)
            os.replace(path + ".universal", path)
            os.chmod(path, 0o755)
            subprocess.run(["codesign", "--force", "--sign", "-", path], check=True,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            for arch in ("x86_64", "arm64"):
                check = subprocess.run(["codesign", "--verify", "--strict", "--arch", arch, path],
                                       stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
                if check.returncode != 0:
                    raise SystemExit(f"repack_tor: {relative} ({arch}) has no valid signature: {check.stderr.strip()}")


def tar_xz(staged):
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w", format=tarfile.PAX_FORMAT) as archive:
        entries = []
        for root, dirs, files in os.walk(staged):
            dirs.sort()
            for name in dirs + files:
                entries.append(os.path.relpath(os.path.join(root, name), staged))
        for relative in sorted(entries):
            path = os.path.join(staged, relative)
            info = archive.gettarinfo(path, arcname=relative.replace(os.sep, "/"))
            info.uid = info.gid = 0
            info.uname = info.gname = ""
            info.mtime = FIXED_TIME
            info.pax_headers = {}
            if info.isdir():
                info.mode = 0o700
                archive.addfile(info)
            else:
                info.mode = 0o700 if os.access(path, os.X_OK) or relative.endswith(".exe") else 0o600
                with open(path, "rb") as handle:
                    archive.addfile(info, handle)
    return lzma.compress(buffer.getvalue(), preset=9 | lzma.PRESET_EXTREME)


def write_jar(path, entries):
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as jar:
        for name, data in entries:
            info = zipfile.ZipInfo(name, ZIP_TIME)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            jar.writestr(info, data)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--platform", required=True, choices=sorted(PLATFORMS))
    parser.add_argument("--bundles", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    bundles, resource = PLATFORMS[args.platform]
    with tempfile.TemporaryDirectory() as work:
        extracted = []
        for bundle in bundles:
            into = os.path.join(work, bundle)
            extract(os.path.join(args.bundles, f"tor-expert-bundle-{bundle}-{args.version}.tar.gz"), into)
            extracted.append(into)

        staged = os.path.join(work, "staged")
        if args.platform == "macos":
            universal_macos(os.path.join(extracted[0], "tor"), os.path.join(extracted[1], "tor"), staged)
        else:
            stage(os.path.join(extracted[0], "tor"), staged)

        tor_jar = os.path.join(args.out, f"tor-binary-{args.platform}.jar")
        write_jar(tor_jar, [(resource, tar_xz(staged))])

        data = os.path.join(extracted[0], "data")
        geoip_jar = os.path.join(args.out, "tor-binary-geoip.jar")
        with open(os.path.join(data, "geoip"), "rb") as v4, open(os.path.join(data, "geoip6"), "rb") as v6:
            write_jar(geoip_jar, [("geoip", v4.read()), ("geoip6", v6.read())])

    for jar in (tor_jar, geoip_jar):
        print(f"repack_tor: wrote {jar}")


if __name__ == "__main__":
    main()
