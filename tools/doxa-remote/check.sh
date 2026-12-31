#!/usr/bin/env bash
# Run from the canonical checkout. The observer has no connection to this process.
set -euo pipefail
mkdir -p build
stem=${2:-monitor}
[[ $stem =~ ^monitor(-[A-Za-z0-9_-]{1,48})?$ ]] || exit 2
exec >>"${DOXA_MONITOR_DIR:-build}/$stem.log" 2>&1
trap 'rc=$?; if [ "$rc" -eq 0 ]; then echo BUILD PASSED; else echo BUILD FAILED "$rc"; fi' EXIT
export H=$HOME/.doxa-2a CARGO_HOME=$HOME/.doxa-2a/cargo RUSTUP_HOME=$HOME/.doxa-2a/rustup
export PATH=$CARGO_HOME/bin:$PATH
export CARGO_TARGET_DIR=$H/target
df -h / /mnt/y
export PATH=$H/local/usr/bin:$PATH
export LD_LIBRARY_PATH=$H/local/usr/lib/x86_64-linux-gnu
export LIBRARY_PATH=$LD_LIBRARY_PATH
cd tools/doxa-remote

export PYTHONDONTWRITEBYTECODE=1
export PATH="$H/emulator/usr/bin:$PATH"
target=x86_64-unknown-linux-musl
binary="$CARGO_TARGET_DIR/$target/debug/doxa-remote"
total=5
if [[ ${1:-quick} == all ]]; then total=6; fi
echo "[1/$total] Formatting and wire tests"
cargo fmt --check
cargo test --frozen --target "$target"
echo "[2/$total] Building the isolated fault-test helper"
cargo build --frozen --features fault-tests --target "$target"
echo "[3/$total] Gated publication, inventory and crash recovery"
python3 -u command_matrix.py "$binary"
python3 -u gate_io_test.py "$binary"
python3 -u gate_publish_test.py "$binary"
echo "[4/$total] Profiles, deletion, grants and handoff"
python3 -u gate_test.py "$binary"
DOXA_MATRIX=1 python3 -u gate_delete_test.py "$binary"
python3 -u role_test.py "$binary"
python3 -u handoff_test.py "$binary"
python3 -u link_test.py "$binary"
echo "[5/$total] Loopback OpenSSH with disposable grants"
export LD_LIBRARY_PATH="$H/ssh-test/usr/lib/x86_64-linux-gnu:$H/ssh-test/lib/x86_64-linux-gnu:${LD_LIBRARY_PATH:-}"
export TEST_SSHD="${TEST_SSHD:-$H/ssh-test/usr/sbin/sshd}"
python3 -u gate_ssh.py "$binary"
python3 -u ssh_faults.py "$binary"
if [[ $total == 6 ]]; then
    echo "[6/6] Reproducing three static targets in two clean environments"
    python3 -u reproduce.py
fi
