#!/usr/bin/env bash
# Prepare ARM Linux test inputs outside the checkout. Packaging never calls this.
set -euo pipefail
vm=${DOXA_GATE_VM:-"$HOME/.doxa-2a/gate-vm"}
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
fetch() {
    curl -fsSL --retry 3 "https://ports.ubuntu.com/ubuntu-ports/pool/main/$1" -o "$tmp/item.deb"
    printf '%s  %s\n' "$2" "$tmp/item.deb" | sha256sum --check
    dpkg-deb -x "$tmp/item.deb" "$tmp/image"
}
fetch b/busybox/busybox-static_1.36.1-6ubuntu3_arm64.deb \
    1a8c03948f99dfbb90efd93d9214418b416ac0737ed4c90938ebbcd645f10682
fetch l/linux-signed/linux-image-6.8.0-31-generic_6.8.0-31.31_arm64.deb \
    7d0168a6ea0ebc7263fed3cce3dc45153ddd4e0e4a4b2737f74f0bd72cbaa292
mkdir -p "$vm"
install -m 755 "$tmp/image/usr/bin/busybox" "$vm/busybox"
install -m 644 "$tmp/image/boot/vmlinuz-6.8.0-31-generic" "$vm/vmlinuz"
