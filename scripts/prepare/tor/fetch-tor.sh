#!/usr/bin/env bash
# Builds the Tor jar for one platform from the Tor Project's own Tor Expert Bundle.
#
#   scripts/prepare/tor/fetch-tor.sh <linux64|windows|macos>
#
# Each bundle must match the SHA-256 pinned below AND carry a good signature from the
# Tor Browser Developers signing key committed next to this script (fingerprint pinned
# below). Either failure stops the build. The bundles are then repacked by repack_tor.py
# into the layout netlayer expects (native/<os>/<arch>/tor.tar.xz) and written to
# app/tor-jars/, which the app build picks up instead of the old JitPack jars.
#
# Optional environment:
#   TOR_FETCH_SOCKS    host:port of a SOCKS5 proxy for the downloads (e.g. 127.0.0.1:9050)
#   TOR_BUNDLE_CACHE   folder for downloaded bundles (verified again on every run)
#
# To update Tor: set TOR_BUNDLE_VERSION to the new Tor Browser release, copy the four
# hashes from that release's sha256sums-signed-build.txt (after checking its signature),
# and record the result in notes/TOR-BUNDLED.md.
set -euo pipefail

TOR_BUNDLE_VERSION=16.0.3 # Tor version recorded in notes/TOR-BUNDLED.md
KEY_FINGERPRINT=EF6E286DDA85EA2A4BA7DE684E2C6E8793298290
BASE_URL="https://dist.torproject.org/torbrowser/${TOR_BUNDLE_VERSION}"
# dist.torproject.org keeps only current releases; once a newer one is out, the pinned version is
# only on the archive (16.0.1 was gone from dist by 2026-11-27). Tried second. Either way the
# file must match the pinned SHA-256 and the Tor Project's signature below.
ARCHIVE_URL="https://archive.torproject.org/tor-package-archive/torbrowser/${TOR_BUNDLE_VERSION}"

pinned_sha256() {
  case "$1" in
    linux-x86_64) echo a3fae0d3c263b81ba09e3446bd2af92bc9f8f6edf5bd8f16ab666c6140dc29f7 ;;
    macos-x86_64) echo 57b86966733bc1abf7f2aedaad95a94f4dd79517bdadf9028260f2ac97204a8a ;;
    macos-aarch64) echo 0afc78ae11288edd5e5cbb6f3ca45ede0505f275aabd95ccccd620630ee59e28 ;;
    windows-x86_64) echo b70cabe2b93b5b1fd144466e42afaabe7a1a470228912657b3b5776e9cb7a9f1 ;;
    *) echo "unknown bundle $1" >&2; return 1 ;;
  esac
}

fail() { echo "fetch-tor: $*" >&2; exit 1; }

platform="${1:-}"
case "$platform" in
  linux64) bundles="linux-x86_64" ;;
  windows) bundles="windows-x86_64" ;;
  macos) bundles="macos-x86_64 macos-aarch64" ;;
  *) fail "usage: $0 <linux64|windows|macos>" ;;
esac

here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
out="$root/app/tor-jars"
cache="${TOR_BUNDLE_CACHE:-$root/build/tor-bundles}"
mkdir -p "$cache"

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | awk '{print $1}'; else shasum -a 256 "$1" | awk '{print $1}'; fi
}

download() { # url, destination
  local proxy=()
  if [ -n "${TOR_FETCH_SOCKS:-}" ]; then
    proxy=(--socks5-hostname "$TOR_FETCH_SOCKS")
  elif [ "${CI:-}" != "true" ]; then
    # Outside the build servers, never download directly: use Tor or a filled cache.
    fail "not downloading $1 directly: set TOR_FETCH_SOCKS (e.g. 127.0.0.1:9050) or fill TOR_BUNDLE_CACHE"
  fi
  curl -sSfL --retry 3 --retry-delay 5 ${proxy[@]+"${proxy[@]}"} -o "$2.part" "$1"
  mv "$2.part" "$2"
}

fetch_release_file() { # file name, destination: the main site first, then the archive
  download "$BASE_URL/$1" "$2" 2>/dev/null || {
    echo "Not on dist.torproject.org (moved to the archive?): trying archive.torproject.org" >&2
    download "$ARCHIVE_URL/$1" "$2"
  }
}

command -v gpg >/dev/null 2>&1 || fail "gpg is required to check the Tor Project's signature"
gnupg_home="$(mktemp -d)"
trap 'rm -rf "$gnupg_home"' EXIT
chmod 700 "$gnupg_home"
GNUPGHOME="$gnupg_home" gpg --batch --quiet --import "$here/torbrowser-signing-key.asc" 2>/dev/null
imported="$(GNUPGHOME="$gnupg_home" gpg --batch --with-colons --list-keys 2>/dev/null | awk -F: '/^fpr/{print $10; exit}')"
[ "$imported" = "$KEY_FINGERPRINT" ] || fail "the committed signing key is not $KEY_FINGERPRINT (got '$imported')"

for bundle in $bundles; do
  file="tor-expert-bundle-${bundle}-${TOR_BUNDLE_VERSION}.tar.gz"
  [ -f "$cache/$file" ] || fetch_release_file "$file" "$cache/$file"
  [ -f "$cache/$file.asc" ] || fetch_release_file "$file.asc" "$cache/$file.asc"

  expected="$(pinned_sha256 "$bundle")"
  actual="$(sha256_of "$cache/$file")"
  [ "$actual" = "$expected" ] || { rm -f "$cache/$file"; fail "$file has SHA-256 $actual, expected $expected"; }

  status="$(GNUPGHOME="$gnupg_home" gpg --batch --status-fd 1 --verify "$cache/$file.asc" "$cache/$file" 2>/dev/null || true)"
  echo "$status" | grep -q "^\[GNUPG:\] VALIDSIG .* $KEY_FINGERPRINT\$" \
    || fail "$file is not signed by the Tor Browser Developers key $KEY_FINGERPRINT"
  echo "fetch-tor: $file verified (pinned SHA-256 and Tor Project signature)"
done

# On Windows (Git Bash), python3 can be the Microsoft Store stub; the real one is python.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) python_cmd="$(command -v python || command -v python3 || true)" ;;
  *) python_cmd="$(command -v python3 || command -v python || true)" ;;
esac
[ -n "$python_cmd" ] || fail "python is required to repack the bundle"
mkdir -p "$out"
# A package carries only its own platform's Tor.
rm -f "$out"/tor-binary-*.jar
"$python_cmd" "$here/repack_tor.py" --platform "$platform" --bundles "$cache" --version "$TOR_BUNDLE_VERSION" --out "$out"
