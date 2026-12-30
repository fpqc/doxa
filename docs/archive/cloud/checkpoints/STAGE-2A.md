# Stage 2a checkpoint

Review base `f0c7bf5d`, spec `7014dbe0`. Compiled input digest `cb2a5a07acc6655fe2756719f3c49c0ad36aeb0c0990dabe13836fda60eb3a53`. No deployment. Stop here for handler review.

## Runs

Ubuntu 24.04.5 on WSL2, Linux 5.15.167.4 x86-64. Host Y had at least 259 GiB free during the builds and ext4 at least 950 GiB. All fixtures were created under temporary directories. The host checkout supplied source. The two frozen builds used distinct temporary source and output trees on ext4, with the same OS, toolchain and cached crate archives. These are same-host reproducibility results.

After preparing the isolated environment in the [build instructions](../../../../tools/doxa-remote/README.md), the final validation commands from this directory were:

```sh
export H="$HOME/.doxa-2a"
export CARGO_HOME="$H/cargo" RUSTUP_HOME="$H/rustup" CARGO_TARGET_DIR="$H/target"
export PATH="$H/local/usr/bin:$CARGO_HOME/bin:$PATH"
export LD_LIBRARY_PATH="$H/local/usr/lib/x86_64-linux-gnu"
export LIBRARY_PATH="$LD_LIBRARY_PATH"
df -h / /mnt/y
cargo fmt
cargo test --frozen --target x86_64-unknown-linux-musl
cargo build --frozen --features fault-tests --target x86_64-unknown-linux-musl
DOXA_MATRIX=1 python3 test.py "$H/target/x86_64-unknown-linux-musl/debug/doxa-remote"
export PATH="$H/emulator/usr/bin:$PATH"
python3 reproduce.py > "$H/final.log" 2>&1
cargo fmt --check
rustc -Vv
git -C "$H/advisories" rev-parse HEAD
cargo metadata --frozen --format-version 1
for t in x86_64-unknown-linux-musl aarch64-unknown-linux-musl armv7-unknown-linux-musleabihf; do
    cargo tree --frozen --target "$t" -e features
    sha256sum "$(rustc --print target-libdir --target "$t")"/libstd-*.rlib
done
sha256sum "$(rustc --print sysroot)/lib/rustlib/x86_64-unknown-linux-gnu/bin/rust-lld"
```

### A1–A3

* Three Rust tests passed. SHA-256 vectors include empty, abc, multi-block and million-a with six read sizes. Shared canonical fixtures include UTF-16 ordering, escaping, combining marks, decimal and bit strings, sorted references and integer bounds. Set ordering is supplied by the typed producer. Event-specific validation belongs to 2b.
* Native subprocess checks cover framing failures, malformed values, pinning an open root across a path swap, links, FIFO and a link to a device, read-only denial, operation conflicts, duplicate content under different generation IDs, independent content hashes, interrupted stage and atomic publication.
* Final native matrix exercised 24 staging barriers with SIGKILL and 62 commit barriers with SIGKILL, hangup, broken output and SIGPIPE. Injected write/space and sync errors at operation boundaries. Interrupted finalize-only recovery for both published and unpublished states. Repeated recovery of a synthetic deletion intent and tombstone with surviving content left it unreadable and unchanged. No helper delete command exists at this stage.
* No physical disk exhaustion, power cut, filesystem crash, real SSH transport, SFTP client or actual device run. File-level evidence tests use fresh helper processes. Cross-mode equivalence with the future Kotlin implementation and actual removal require later stages. No power-loss, throughput or whole-platform compatibility claim.

* An initial pagination test hard-coded a final page size and overlooked earlier failed stages retained in the same fixture. The corrected test compares both pages with an independent inventory of all stage directory names. It also rejects a stale token. A same-length corruption check verifies a retry leaves damaged bytes untouched.

### A4

Both release builds passed ELF checks (architecture, hard-float on armv7, no interpreter or dynamic dependencies), binary and manifest comparisons and basic plus retirement fixtures. ARM ran under QEMU user mode 10.2.1. QEMU 8.2 reported unknown syscall 437 on both ARM architectures. No insecure filesystem fallback was added. The one-time physical Pi check remains I7.

| Static target | Bytes | SHA-256 |
| --- | ---: | --- |
| x86_64-unknown-linux-musl | 661568 | `47a584e40c5f4f184cdd5c38135c65646f598945ff64cc6bc8e43151ed9799cd` |
| aarch64-unknown-linux-musl | 572216 | `78ebebc2618f8780f2d7bb6d081fcb784094f9b11dd4b4ecb7f8e55363e50962` |
| armv7-unknown-linux-musleabihf | 550036 | `787b91a127aa04683e953ccd86ac1c39d9db806480cf61bd2b255b9646caa8e2` |

The helper directory enforces LF after detecting a Windows CRLF mismatch in the canonical fixture. Checked the compiled inputs against the Git index independently. Target standard library rlib SHA-256 values for this compiler are below.

| Target | libstd SHA-256 |
| --- | --- |
| x86-64 | 81d53296aa4beb7de66d14876a1b49bdcacc41f13f9e671f67c2ae3d50e7cec3 |
| ARMv7 | 623667d4438e84a064909314c90432395111d31ea4c77e10ad1bb3894bd79bee |
| ARM64 | dc9d21e294c66c13bc76d4c5b9c197187ceaa16c18754720b5154459ea441086 |

## Read-only review and pin choices

Reviewed the amended storage spec, repository instructions and build guide. Inspected resolved manifests, feature trees, license files, build script command and output sites, and RustSec advisory markdown at `bc59f0e1a3b483937cc168f612e1fee83e0216ec`. No real library was inspected.

* Rust 1.101.0 (4fe83d837), LLVM 23.1.8 and rust-lld SHA-256 `7fa817a10335ee7ab49d5fef9805794fb4734eb89c72062dbab970c3bfc1b5d8`. Earlier Rust 1.93 trial removed. Updated the spec's proposed sha2 0.10.9 to 0.11.3 and serde_json 1.0.145 to 1.0.157. Adjusted digest formatting and repeated all vectors. Direct serde 1.0.230 and libc 0.2.192. The working graph is frozen by Cargo.lock.
* RustSec review of package-name matches found RUSTSEC-2026-0649, 0650 and 0659 for serde_json (fixed by 1.0.157), and RUSTSEC-2021-0100 for old sha2 releases. This was a manual comparison with the checked-out advisory ranges. Repeat at the release refresh.
* All 21 locked external packages offer MIT. Retain Unicode-3.0 as well for unicode-ident. Archive SHA-256 checks and temporary notice assembly cover the whole lock. No active derive proc macro or native links package. Active build scripts check compiler features and generate configuration or private modules for cpufeatures, libc, serde, serde_core, serde_json and zmij. Packaging still needs final toolchain and runtime notices, environment pins and distribution review.

## Review boundaries

The helper currently handles first publication and recognition of first-generation retirement evidence. B3 will supply the full chain and destructive action rules. Stage verification markers are under the operation directory and the operation directory lock is distinct from the stable publication lock. Failure before the dirty transition permits an explicit aborted receipt with no counter advance. A failed initialization can leave a nonempty directory requiring inspection. Namespace pages currently rescan on each request and intent uniqueness scans prior operations. Measure those costs before claiming suitability for large catalogs. Keep the application-wide stable dependency refresh for the 1.0.0 run-up.
