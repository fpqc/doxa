#!/usr/bin/env bash
# Additional prerequisites for the offline Cloud Librarian packager.
set -euo pipefail
df -h . /tmp
toolchain=$(python3 -c 'import tomllib; print(tomllib.load(open("modules/office-oxide-bridge/rust-toolchain.toml","rb"))["toolchain"]["channel"])')
rustup target add --toolchain "$toolchain" x86_64-unknown-linux-musl aarch64-unknown-linux-musl armv7-unknown-linux-musleabihf
export RUSTUP_TOOLCHAIN="$toolchain" RUSTUP_HOME="${RUSTUP_HOME:-$HOME/.rustup}"
cargo fetch --locked --manifest-path tools/doxa-remote/Cargo.toml
printf 'RUSTUP_TOOLCHAIN=%s\nRUSTUP_HOME=%s\n' "$RUSTUP_TOOLCHAIN" "$RUSTUP_HOME" >> "$GITHUB_ENV"
