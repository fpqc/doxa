# doxa-remote · Stage 2a review

Linux core only. No Android installation, forced commands, event publication, destructive commands or production deployment. Never run the fixtures against an existing library. Linux must provide openat2, renameat2 with no replacement, directory fsync, advisory locks and /proc/self/fd. An unsupported primitive fails closed.

## Reproduce the checkpoint

Use an x86-64 Linux host with Python 3.11+, a working host C linker, readelf and qemu-arm and qemu-aarch64 with openat2 support (tested with QEMU 10.2.1). Keep build outputs and temporary directories on a Linux filesystem. Check space on the volume holding the WSL virtual disk too. Run here, without root. The current compiler commit is checked in reproduce.py. Use a dedicated Cargo home.

```sh
df -h / /mnt/y
export CARGO_HOME="$HOME/.doxa-2a/cargo"
export RUSTUP_HOME="$HOME/.doxa-2a/rustup"
export CARGO_TARGET_DIR="$HOME/.doxa-2a/target"
export PATH="$CARGO_HOME/bin:$PATH"
export RUSTUP_TOOLCHAIN=1.101.0
rustup toolchain install "$RUSTUP_TOOLCHAIN" --profile minimal --component rustfmt \
  --target x86_64-unknown-linux-musl,aarch64-unknown-linux-musl,armv7-unknown-linux-musleabihf
cargo fetch --locked
cargo fmt --check
cargo test --frozen --target x86_64-unknown-linux-musl
cargo build --frozen --features fault-tests --target x86_64-unknown-linux-musl
DOXA_MATRIX=1 python3 test.py "$CARGO_TARGET_DIR/x86_64-unknown-linux-musl/debug/doxa-remote"
python3 reproduce.py
```

The fault feature accepts test-only process barriers. Never package this build. The reproduction script makes two temporary clean source, home, registry and output trees on the same host. It checks archive hashes and license expressions, assembles dependency notices in the temporary tree, compares static ELF binaries and generated manifests, and prints the manifest. The build ID hashes the compiled inputs so uncommitted source is distinguishable. Distribution packaging and persisted notices belong to the later app gate.

## Exercising the protocol

See [the v3 specification](../../docs/specs/doxa-remote.md). The executable takes one framed request on stdin and requires EOF. The test client in test.py is the executable wire example. Use lowercase UUIDs, an existing empty absolute root directory and operation IDs for init and stage. A failed partial initialization needs inspection. No helper command deletes existing files to retry.

* Stage each of content, record and optional cover with the same operation ID. Each header contains kind, length and sha256, followed by exactly the declared bytes. A verified marker outside the staged directory proves each stream reached EOF. After a partial stream retain the stage and use a fresh operation.
* Commit and status carry operationId and args.scope. The first-publication scope contains action=publish, sha256, length, generationId, recordDigest, predecessorTombstoneDigest=null and expectedRevision. Status is read-only. Only commit with args.finalizeOnly=true may settle a proven interrupted operation without starting new work. An aborted receipt requires a new attempt. A duplicate result references the verified existing generation.
* Stat returns the library ID and revision. Scan and list use a cursor with the same revision for subsequent pages. Inventory is bounded in memory and rescans the namespace per page. It is a correctness baseline for later measurements. Hash accepts a stageId or the published sha256 and generationId. Read returns published bytes. Both require a kind.
* Retirement recovery consumes fixture evidence only. A first-generation fence suppresses reads. Publication of tombstones, successor chains and event semantics wait for Stage 2b. The --read-only switch tests mutation rejection and does not confine a forced key.
