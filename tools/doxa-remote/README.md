# doxa-remote

Cloud Librarian is the Linux helper bundled with the Android Libre edition. See [Cloud Library v4](../../docs/specs/doxa-remote-v4.md) for the current contract and the [build guide](../../docs/BUILDING.md) for Android packaging.

Use only disposable libraries for these tests. Linux must provide openat2, renameat2 with no replacement, directory fsync, advisory locks and /proc/self/fd. An unsupported primitive fails closed.

## Libre packaging for schema 4

Libre packages the schema 4 gate from the checked-out compiler inputs. `reproduce.py --package` checks the pinned source digest before building all three targets offline, then checks each binary against its independently reproduced hash. A source archive without Git history works. Changed inputs fail the packaging check until the pins are refreshed from a clean `python3 reproduce.py` run. Keep the source revision at the last commit that changed these compiler inputs.

Run `:cloud-library:checkCatalogInterop` on x86-64 Linux to exercise the packaged executable with a disposable v4 gate, enrollment and personal SFTP record snapshots. Run `:cloud-library:checkOpenSsh` explicitly for an OpenSSH round trip. The regular `:cloud-library:test` task excludes this integration suite.

## Release command checks

Run the command matrix from the repository root on x86-64 Linux with Python 3.11+, OpenSSH client tools and assertions enabled. Use the staged check after `:app:stageLibreRemote`. Use the APK check after `:app:assembleLibreRelease` on the same checkout.

```sh
python3 -B tools/doxa-remote/command_matrix.py --staged
python3 -B tools/doxa-remote/command_matrix.py --apk app/build/outputs/apk/libre/release/app-libre-release-unsigned.apk
```

CI runs the staged check alongside the three gate smoke tests. Before uploading the optimized APK, CI compares its manifest and all three helpers byte for byte with the staged assets, then runs the full entry matrix on the x86-64 helper from that APK. The matrix uses temporary accounts and disposable library directories.

Cloud Librarian accepts `--version`, `--admin`, eight named `--key-transaction` modes and the complete device or invitation launcher. A device request needs a validated grant to reach storage. A root path alone never grants access. Existing schema 3 libraries stay untouched. Schema 3 book records and event bodies remain valid inside schema 4 libraries.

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
cd ../..
TEST_SSHD=/usr/sbin/sshd bash tools/doxa-remote/check.sh quick monitor-gate
cd tools/doxa-remote
python3 reproduce.py
```

The quick runner uses the prepared toolchain above, OpenSSH client tools and a local sshd executable. It writes to `build/monitor-gate.log` at the repository root. The `all` argument adds the reproduction run. Both modes stop on the first failed check.

The fault feature accepts test-only process barriers. Never package this build. The reproduction script makes two temporary clean source, home, registry and output trees on the same host. It checks archive hashes and license expressions, assembles dependency notices in the temporary tree, compares static ELF binaries and generated manifests, and prints the manifest. The build ID hashes the compiled inputs so uncommitted source is distinguishable. The packaging task installs the checked binaries and notices in the generated Libre assets directory.

## What the runners exercise

| Path | Checks |
|---|---|
| [Entry matrix](command_matrix.py) | Owner, Manager, Friend, Guest, invitation and admin. Empty arguments, root-only launches, the old read-only flag and malformed arguments fail before any request can change a library. The full device and invitation launchers still bind the root through a validated grant. |
| [Gate I/O](gate_io_test.py) | Framing, stream length, duplicate publication, same-size file damage, file types, paged and streaming inventory. |
| [Publication](gate_publish_test.py) | Stage, commit, duplicate and finalization interruption points. Verify publication after SIGHUP and SIGPIPE, exercise lock contention and directory-handle stability, inject write and sync failures and preserve an ambiguous operation. Process interruption cannot establish power-loss durability. |
| [Loopback SSH](gate_ssh.py) and [interrupted SSH](ssh_faults.py) | Only disposable accounts and keys. Exercise the current grant with channel restrictions, stale root-only rejection, live revocation, interrupted publication and recovery. |
| [Clean reproductions](reproduce.py) | Each tree runs the native command matrix, gate I/O, profiles and deletion on its release build. All three targets exercise version, grant, publication, exact read-back, a progress write and stale update refusal. |

## Reading and deletion coverage

The gate suites use disposable libraries. Run the quick checks with the fault-test helper to include interruptions.

| Guarantee | Executable check |
|---|---|
| A writer cannot discard earlier facts, change an event, omit a tombstone or roll back a position. Corrupt chunks or truncated files stop replacement without blocking independent files. | [Profile tests](gate_test.py) cover stale revisions and digests, conflicting per-device positions, sealed notes, delta limits, cross-chunk references and damaged files. |
| Concurrent edits survive a stale write and a reread. Revoking one of three grants preserves the shared profile for the other two. | [Reading history](gate_delete_test.py) pauses an actual transfer, publishes its peer, checks rejection, resubmits both versions and resolves the conflict after revocation. It also checks duplicate IDs, missing versions and cycles. |
| Removal is fenced before unlink. Re-adding the same bytes starts fresh without overwriting the old profile. | [Deletion tests](gate_delete_test.py) run the interruption matrix, confirm the exact scope and check progress and note isolation across generations. |

Standalone-only expectations end with the legacy protocol. These include per-device segment ordinals, contiguous batches and seal chains, event-list cursors, the raw position slot and its prior-sequence field, remote catalog slot replacement, external deletion manifests, retained-generation writes and scoped cleanup. Gated clients instead exchange revisioned envelopes and use inline deletion scopes. Personal SFTP has separate client-side coverage.

## Gated publication

See [Cloud Library v4](../../docs/specs/doxa-remote-v4.md). The [gate client](gate_test.py) sends one framed request on stdin and closes its input. Each granted operation is bound to the library and the current grant. The server determines the profile, root and role. A writer supplies the expected access revision for mutations.

* Stage each of content, record and optional cover with the same operation ID. Each header contains kind, length and sha256, followed by exactly the declared bytes. A verified marker outside the staged directory proves each stream reached EOF. After a partial stream retain the stage and use a fresh operation.
* Commit and status carry operationId and args.scope. The first-publication scope contains action=publish, sha256, length, generationId, recordDigest, predecessorTombstoneDigest=null and expectedRevision. Status is read-only. Only commit with args.finalizeOnly=true may settle a proven interrupted operation without starting new work. An aborted receipt requires a new attempt. A duplicate result references the verified existing generation.
* Stat returns the library ID and revision. Scan and list use a cursor with the same revision for subsequent pages. For a complete inventory request scan with records and stream both true. Consume every framed page through the final null cursor and verify the revision and EOF. The bundle1 layout publishes each complete generation at `objects/<sha256>.<generationId>` with one directory rename. The client refuses older experimental roots. Hash accepts a stageId or the published sha256 and generationId. Read returns published bytes. Both require a kind.

## Windows build monitor

Run `./tools/doxa-remote/Check-Remote.ps1 -Reproduce` on the prepared host. Omit `-Reproduce` for the short suite. The foreground WSL job appends to `build/monitor-<label>.log`. The default label is a short hash of the Codex thread ID. Outside Codex the fallback is `build/monitor.log`. Use `-MonitorId library` for a stable task label and choose different labels for simultaneous jobs. The launcher requests a minimized viewer without activation and ends it when the job finishes. The log persists across runs. Closing it leaves the build alone. To reopen the example without building, run `./tools/doxa-remote/Watch-Build.ps1 -Log ./build/monitor-library.log` in another PowerShell terminal. The named mutex prevents duplicate observers for that log name. Phase progress measures completed steps. The runner expects the local Y-drive Ubuntu-Calibre tool layout in check.sh. It does not install packages, switch repositories or invoke Gradle.
