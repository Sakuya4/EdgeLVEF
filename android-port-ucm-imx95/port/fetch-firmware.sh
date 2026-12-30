#!/usr/bin/env bash
set -euo pipefail
dest=${1:-/mnt/d/AndroidBuild/summit95}
mkdir -p "$dest"
tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT
curl -fLsS --retry 2 -o "$tmp" https://github.com/Ezurio/SonaNX-Release-Packages/releases/download/LRD-REL-12.103.8.3/summit-nx61x-firmware-12.103.8.3.tar.bz2
echo "cbd9b84dac10739983e16001ca3c64ab99fe681fee4b17cbfe1197f1fc039ff8  $tmp" | sha256sum -c -
tar -xjf "$tmp" -C "$dest" --wildcards 'lib/firmware/nxp/rgpower*' lib/firmware/nxp/wifi_prod_params.conf lib/firmware/nxp/sduart_nw61x_v1.18.99.3.p21.15.1.bin.se
