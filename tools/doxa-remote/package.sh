#!/usr/bin/env bash
# Run in tools/doxa-remote. No network access or runtime downloads.
set -euo pipefail
if [[ -d "$HOME/.doxa-2a/rustup" ]]; then
    export H="$HOME/.doxa-2a"
    export RUSTUP_HOME="$H/rustup" CARGO_HOME="$H/cargo"
    export PATH="$H/local/usr/bin:$CARGO_HOME/bin:$PATH"
    export LD_LIBRARY_PATH="$H/local/usr/lib/x86_64-linux-gnu"
    export LIBRARY_PATH="$LD_LIBRARY_PATH"
fi
df -h / .
export CARGO_BUILD_JOBS=2
python3 -u reproduce.py --package
