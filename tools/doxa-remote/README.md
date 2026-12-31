# doxa-remote

Cloud Librarian is the Linux helper bundled with the Android Libre edition. See [Cloud Library v4](../../docs/specs/doxa-remote-v4.md) for the current contract and the [build guide](../../docs/BUILDING.md) for Android packaging.

Use only disposable libraries for these tests. Linux must provide openat2, renameat2 with no replacement, directory fsync, advisory locks and /proc/self/fd. An unsupported primitive fails closed.

## Libre packaging for schema 4

Libre packages the schema 4 gate from the checked-out compiler inputs. `reproduce.py --package` checks the pinned source digest before building all three targets offline, then checks each binary against its independently reproduced hash. A source archive without Git history works. Changed inputs fail the packaging check until the pins are refreshed from a clean `python3 reproduce.py` run. Keep the source revision at the last commit that changed these compiler inputs.

Run `:cloud-library:checkCatalogInterop` on x86-64 Linux to exercise the packaged executable with a disposable v4 gate, enrollment and the existing catalog fixture.

## Check all three gate executables

Full reproduction and CI run [the gate smoke test](gate_smoke.py) on x86-64 Linux and in two disposable, networkless ARM Linux guests. Each run checks a pending grant refusal, activation, publication, revision and an exact read-back. ARMv7 runs in the ARM64 kernel’s 32-bit compatibility mode. These tests do not cover physical Raspberry Pi hardware. User-mode QEMU can report the emulator’s inode for `/proc/self/exe`, which fails the helper’s executable identity check.

Before full reproduction, put `qemu-system-aarch64` (Ubuntu package `qemu-system-arm`) and `cpio` on PATH. Run `bash prepare-gate-vm.sh` once with curl and dpkg-deb. This verifies two Ubuntu ARM64 package hashes and extracts a kernel and static BusyBox into `$DOXA_GATE_VM` (default `~/.doxa-2a/gate-vm`). No guest files go into Doxa. Ordinary Android packaging stays offline and requires no VM.

To repeat the CI check after packaging, run from this directory.

```sh
assets=../../app/build/generated/doxaRemote/assets/doxa-remote
for target in x86_64-unknown-linux-musl aarch64-unknown-linux-musl armv7-unknown-linux-musleabihf; do
  python3 -B gate_smoke.py "$target" "$assets/$target" || exit 1
done
```

## Reproduce the helper build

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
DOXA_MATRIX=1 python3 events_test.py "$CARGO_TARGET_DIR/x86_64-unknown-linux-musl/debug/doxa-remote"
TEST_SSHD=/usr/sbin/sshd python3 forced.py "$CARGO_TARGET_DIR/x86_64-unknown-linux-musl/debug/doxa-remote"
python3 reproduce.py
```

The fault feature accepts test-only process barriers. Never package this build. The reproduction script makes two temporary clean source, home, registry and output trees on the same host. It checks archive hashes and license expressions, assembles dependency notices in the temporary tree, compares static ELF binaries and generated manifests, and prints the manifest. The build ID hashes the compiled inputs so uncommitted source is distinguishable. Distribution packaging and persisted notices belong to the later app gate.

## Reading and deletion coverage

The gate suites use disposable libraries. Run the quick checks with the fault-test helper to include interruptions.

| Guarantee | Executable check |
|---|---|
| A writer cannot discard earlier facts, change an event, omit a tombstone or roll back a position. Corrupt chunks or truncated files stop replacement without blocking independent files. | [Profile tests](gate_test.py) cover stale revisions and digests, conflicting per-device positions, sealed notes, delta limits, cross-chunk references and damaged files. |
| Concurrent edits survive a stale write and a reread. Revoking one of three grants preserves the shared profile for the other two. | [Reading history](gate_delete_test.py) pauses an actual transfer, publishes its peer, checks rejection, resubmits both versions and resolves the conflict after revocation. It also checks duplicate IDs, missing versions and cycles. |
| Removal is fenced before unlink. Re-adding the same bytes starts fresh without overwriting the old profile. | [Deletion tests](gate_delete_test.py) run the interruption matrix, confirm the exact scope and check progress and note isolation across generations. |

Standalone-only expectations end with the legacy protocol. These include per-device segment ordinals, contiguous batches and seal chains, event-list cursors, the raw position slot and its prior-sequence field, remote catalog slot replacement, external deletion manifests, retained-generation writes and scoped cleanup. Gated clients instead exchange revisioned envelopes and use inline deletion scopes. Personal SFTP has separate client-side coverage.

## Standalone test protocol

See the [current Cloud Library contract](../../docs/specs/doxa-remote-v4.md). The examples below describe the original test harness. The executable takes one framed request on stdin and requires EOF. The test client in test.py is the executable wire example. Use lowercase UUIDs, an existing empty absolute root directory and operation IDs for init and stage. A failed partial initialization needs inspection. No helper command deletes existing files to retry.

* Stage each of content, record and optional cover with the same operation ID. Each header contains kind, length and sha256, followed by exactly the declared bytes. A verified marker outside the staged directory proves each stream reached EOF. After a partial stream retain the stage and use a fresh operation.
* Commit and status carry operationId and args.scope. The first-publication scope contains action=publish, sha256, length, generationId, recordDigest, predecessorTombstoneDigest=null and expectedRevision. Status is read-only. Only commit with args.finalizeOnly=true may settle a proven interrupted operation without starting new work. An aborted receipt requires a new attempt. A duplicate result references the verified existing generation.
* Stat returns the library ID and revision. Scan and list use a cursor with the same revision for subsequent pages. For a complete inventory request scan with records and stream both true. Consume every framed page through the final null cursor and verify the revision and EOF. The bundle1 layout publishes each complete generation at `objects/<sha256>.<generationId>` with one directory rename. The client refuses older experimental roots. Hash accepts a stageId or the published sha256 and generationId. Read returns published bytes. Both require a kind.

## Standalone event tests

[events_test.py](events_test.py) provides executable requests. Always supply the library ID on bound requests. Use `--root /absolute/safe/path` with the optional `--read-only` flag for a forced key. In this mode omit root in requests. The helper ignores the original SSH command. The server owner must install the forced key with `restrict` and keep other credentials separate. The server fixture uses only a temporary loopback listener and disposable account keys, with strict file permissions. Never deploy a test build.

* Stage a canonical segment with kind `segment`, then send `event append` with the same operationId and a scope containing action `append`, sha256, generationId, deviceId, segmentDigest and expectedRevision. Use `status` and finalize-only commit for uncertain outcomes. Ordinals begin at zero, event sequences at one. Both batches and seals carry previousSealed and previousBatch, null initially. A seal repeats all events for the ordinal and references the final batch. Every event row has event and digest. Kotlin owns projections.
* `event list` accepts sha256, generationId and optional deviceId and afterSequence. Pass the returned revision and cursor for subsequent pages. Read a segment by kind, sha256, generationId, deviceId and segmentDigest. The validation baseline reconstructs per-book structural evidence on each command. The K5 review retains the segment layout with one SFTP writer.
* Position commit takes an inline position and previousSequence. The helper stages and replaces the 16 KiB slot locally on the server. Read kind position to reconcile. No revision, journal or sidecar event is created for a position update.
* Delete and cleanup use the SHA-256 of the exact canonical scope as confirmation. Bind to rootId from stat, operationId, libraryId, expectedRevision, action, sha256, generationId, recordDigest, tombstone, files, localEffects and retained. Files use paths relative to the selected generation prefixed by objects or sidecars and map to length and sha256. The helper independently enumerates and hashes the generation. It accepts only complete exact sets and an empty retained array. For large scopes, stage kind manifest with the same operation ID, then supply manifestDigest in place of scope. Cap staged manifests at 16 MiB. Recovery never repeats an unlink. Cleanup is confined to verified retired generations, including late sidecars. Unknown entries or live references block cleanup. Re-add uses a new generation and the previous tombstone digest.

## Windows build monitor

Run `./tools/doxa-remote/Check-Remote.ps1 -Reproduce` on the prepared host. Omit `-Reproduce` for the short suite. The foreground WSL job appends to `build/monitor-<label>.log`. The default label is a short hash of the Codex thread ID. Outside Codex the fallback is `build/monitor.log`. Use `-MonitorId library` for a stable task label and choose different labels for simultaneous jobs. The launcher requests a minimized viewer without activation and ends it when the job finishes. The log persists across runs. Closing it leaves the build alone. To reopen the example without building, run `./tools/doxa-remote/Watch-Build.ps1 -Log ./build/monitor-library.log` in another PowerShell terminal. The named mutex prevents duplicate observers for that log name. Phase progress measures completed steps. The runner expects the local Y-drive Ubuntu-Calibre tool layout in check.sh. It does not install packages, switch repositories or invoke Gradle.
