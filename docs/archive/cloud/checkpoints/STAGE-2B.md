# Stage 2b review

Baseline `3b287d67`, specification `7014dbe0`. No Stage 3 or deployment. The helper stores immutable facts. Kotlin still owns projection and conflict resolution.

## Execution

Ran from Windows PowerShell in the canonical Doxa checkout. The [runner](../../../../tools/doxa-remote/Check-Remote.ps1) invokes [check.sh](../../../../tools/doxa-remote/check.sh) on Ubuntu-Calibre and records output in the ignored build/monitor.log. The monitor is a passive reader with a per-session mutex. Only the runner is needed for builds.

```powershell
& ./tools/doxa-remote/Check-Remote.ps1 -Reproduce
git diff --cached --check
git ls-files --eol tools/doxa-remote
```

The executable scripts preserve the exact environment and arguments. Additional checks and preparation in Ubuntu-Calibre from tools/doxa-remote included the following. Downloaded SSH packages were extracted under the private build directory only. No system sshd, user authorized_keys, firewall, real library or phone settings changed.

```sh
df -h / /mnt/y
(cd "$H/ssh-test" && apt-get download openssh-server openssh-client libwrap0)
cargo fmt
cargo metadata --frozen --format-version 1
git -C "$H/advisories" rev-parse HEAD
for t in x86_64-unknown-linux-musl aarch64-unknown-linux-musl armv7-unknown-linux-musleabihf; do
  cargo tree --frozen -e features --target "$t" | sha256sum
done
```

The environment was the same Y-backed WSL2 instance as 2a with at least 258 GiB free on the host and 950 GiB on ext4. Builds used separate Linux source copies, Cargo homes and output directories on the same host. ARM tests used QEMU 10.2.1. Temporary sshd listened only on IPv4 loopback with ephemeral synthetic keys, strict modes and a temporary directory in the Linux home. The fixture terminated it on exit.

## Evidence

* B1 exercised canonical event envelopes, append, retry, list, paged cursors and revision mismatch, segment digest reads, altered history, sequence gaps, invalid ranges, event ID conflicts, cyclic and missing note references, event size and count bounds, retained batches and seals. Position replacement tests included conflicting and stale sequences, interrupted replacement and unchanged revision and operation files.
* B2 checked every read-only command and rejected mutations, indirect writes, root replacement and administrative commands. Real OpenSSH 9.6p1 exercised a restricted key, an alternate command, PTY, forwarding and subsystem requests. The guard file outside the bound library stayed unchanged.
* B3 checked exact scope confirmation, an intervening position update, staged manifests, denial of live cleanup, tombstone-first deletion, failed unlink, explicit cleanup, old generation suppression, late sidecars, fresh re-add, conflicting successor, fork and unlinked generation. Fault builds used SIGKILL around dirtying, tail/seal publication, tombstones, receipts and completion. Recovery ran twice and preserved the bytes remaining at interruption. Repeated Stage 2a vectors and the native 24 staging and 62 commit barriers.
* A4 repeated the frozen archive, license, notice, feature, ELF, byte and manifest checks. The 21 external packages and Cargo.lock are unchanged from 2a. Read-only review covered the repository instructions, build guide, spec, prior helper checkpoint, resolved dependency metadata and RustSec snapshot `bc59f0e1a3b483937cc168f612e1fee83e0216ec`. Manually compared the four matching serde_json and sha2 advisory ranges with the locked versions. No new dependency was added.

## Problems found and retested

* A retired object was initially misreported as physically removed. Recovery now checks its actual directory independently of live membership. The failure fixture distinguishes interruptions before and after unlink.
* The local sshd fixture needed libwrap and a private home-relative key directory for strict permission checks. Both were supplied without changing the host SSH configuration.
* The earlier reproduction script missed nested source modules. It now copies and hashes Rust files recursively. Independent comparison with the Git index verified the build input digest.
* Publishing a segment leaves an empty staging directory. Inventory ignores those containers. Pagination fixtures now create actual abandoned payloads.

## Review boundaries

* The event and locator payload shapes are the Stage 2b wire candidate. The helper validates structure, bindings, links and file integrity. It does not interpret reader-specific coordinates or select winners.
* Event list and read validate history on the server. Paging limits reply size, not the cost of server-side replay. Measure that cost in K5. Position commits use a bounded inline request with atomic staging on the helper. No per-position receipt or revision is created.
* Destructive scopes cover one generation per operation. Cleanup currently accepts only complete, confirmed sets of recognized files in retired generations. Abandoned upload stages, partial position temporaries and unknown files are not automatically removed. Arbitrary cleanup and repair are unavailable.
* The single-writer assumption for SFTP remains. No Android or Kotlin integration, SFTP interoperability, power-loss, physical Pi or throughput claim. The unchanged SSH account, optional unrestricted credentials and external administrators are outside the forced key boundary. Stop for handler review.

## Reproduced binaries

Compiled source digest `5f3534a9632eb20e8c9f559fe8fb8e6a90a65eac2fc3eaaee29b9e4459b0b3b1`. Both builds produced identical binaries and manifests. Basic and event suites ran on each release binary. Fault injection ran separately on native x86-64.

| Static target | Bytes | SHA-256 |
| --- | ---: | --- |
| x86_64-unknown-linux-musl | 813152 | `15ba9470347b7db9d066de3f60d7b8d955b5f25fcd473e0210521670a767437f` |
| aarch64-unknown-linux-musl | 682920 | `4c25ad43dfa154e90480bb8b933ec78f3a1a25713f837809779a66e9f1ad517b` |
| armv7-unknown-linux-musleabihf | 670660 | `0c7c07c0f876bd17393013ef446648cd75bf6d5645dab034cbc20e12f70dc26b` |
