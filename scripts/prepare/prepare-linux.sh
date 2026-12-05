#!/bin/sh
set -eu

cd "$(dirname "$0")/../.."

# Tor, from the Tor Project's signed Tor Expert Bundle (pinned hash + signature check).
# Outside the build servers the download goes through the local Tor (or a filled cache).
if [ "${CI:-}" != "true" ]; then TOR_FETCH_SOCKS="${TOR_FETCH_SOCKS:-127.0.0.1:9050}"; export TOR_FETCH_SOCKS; fi
bash scripts/prepare/tor/fetch-tor.sh linux64
cd xmr-btc-swap
cargo build --release
# The ASB must be built with the 5.0 protocol feature; the workspace default does not enable it.
cargo build --release -p swap --bin asb --features protocol-v5
mkdir -p ../app/src/main/resources/binaries
cp target/release/asb ../app/src/main/resources/binaries/asb
cp target/release/price_ticker ../app/src/main/resources/binaries/price_ticker
cp target/release/daemon_pool_proxy ../app/src/main/resources/binaries/daemon_pool_proxy
cd ..
cargo build --release
cp target/release/libatomicswap.so app/src/main/resources/libatomicswap.so

sh scripts/prepare/write-build-manifest.sh
