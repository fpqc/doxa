# Retire the standalone Cloud Librarian protocol

**Phased implementation plan • Doxa • baseline `eca550e6264d11d75971fec6d2373e6bfb317444`**

## Release boundary

- **1.0.0** covers 01–09, R1/R1-P, R2/R2-P and V1–V2. A supported device request must reach storage with a concrete grant. The standalone protocol must remain inaccessible even though some internal implementations and unused client code still exist.
- **1.0.1** covers R3–R5 with their matching pin commits and K1–K11. Repeat V1–V2 against the resulting binaries and saved-state fixtures. Preserve existing local data throughout.

## Post-release progress

- R3, R4 and R5 each passed the local helper suite and two clean builds for all three targets. Each source change has its own pin commit. ARM checks used emulation.
- K1 and K2 add synthetic upgrade fixtures and a versioned reading checkpoint. The app checks the scope and profile before replacing a checkpoint and reads the replacement back before acknowledging edits. An unassigned journal with pending edits stays on disk.
- K3–K11 removed the standalone setup, projected catalog publication, journal transport, per-device SFTP reading files and legacy retirement actions. App connections require a profile. The internal SFTP delegate still reads immutable records for Owner publication. Permanent deletion requires the gate.
- The package named `v3` still contains shared record and event types used by v4. The Android checkpoint decoder recognizes the old local envelope. Persisted transfer names remain decodable. None of these reopen a standalone transport.
- WSL verification at `e227466a` used disposable fixtures. All 152 Cloud Library tests, 76 packaged interoperability cases, four handoff cases with the previous `a8121e91` bundle, 2,247 Libre app tests and the loopback OpenSSH integration passed without skips. The suites overlap. These checks exercise the current client, not a physical upgrade from an older APK.
- Before release, repeat the signed-app upgrade and final APK surface checks from V1 and V2. The 1.0.0 measurements below are historical.

## Decision and boundary

Remove the schema 3 **library protocol** from the shipped Linux executable and Android client. Keep the v4 library layout, protocol string `1.0`, schema 3 book records and event bodies, canonical encodings and all supported account, device and invitation flows. Keep personal SFTP, withdrawn Owner fallback and the existing handoff rules. No server data conversion, directory cleanup or automatic key removal belongs in this change.

The baseline binary included the old dispatcher. A normal restricted grant already has a command and argument allowlist. The gate also has a test for an obsolete root-only SSH line. This review found no evidence that a restricted reader can select the standalone dispatcher. The concern is maintaining an additional executable interface, especially with stale server configurations and future changes to routing. Removing it reduces the number of paths that must stay isolated. A full account login retains account privileges.

**First release decision.** Confirm that no supported external integration requires schema 3 libraries or the standalone CLI. The repository describes it as a test harness. If a real external dependency exists, document its transition before cutting support. A schema 3 library must stay untouched and produce a clear unsupported-library result. Do not initialize it as v4. No compatibility switch in the release binary.

## Acceptance contract

| Entry | Keep | Prove after retirement |
|---|---|---|
| CLI | `--version`, `--admin`, validated device and invitation grant forms, eight `--key-transaction` modes | Empty argv, `--read-only`, root alone, root plus read-only, malformed and extra flags all fail closed. The long grant form still begins with `--root`. |
| Device | Current role-scoped commands, grant-derived profile, roster checks, access revisions | No standalone init, version, event list/append, cleanup, raw positions, segment and catalog operations, external deletion manifests or retained-generation writes. Preserve the gated forms of shared command names. |
| Ticket and Owner | Ticket enrollment only, current admin operations, separate account key utility | No crossover between entry points. Existing revocation, handoff and managed-line rules continue to pass. |
| Kotlin | GateProvider and OwnerLibrary, including personal SFTP and withdrawn fallback | No production launcher for the standalone interface. Guest annotations stay local. A failed gate check never authorizes SFTP writes. |
| Data | Stable profiles, book generations, deletion evidence, local queued work and profile checkpoints | Upgrade does not silently erase or replay pending edits. A previously read book opens with the same data. |

For each rejected operation check an explicit failure, no successful body and unchanged durable state in a controlled fixture. Include a matching positive control. Keep the tests independent of incidental error wording. Keep `list`, staged hashes and other currently supported v4 operations in scope for regression tests. Review any further API cuts separately.

## How to land the commits

Use the existing shared WSL checkout on Doxa. Recheck the baseline, coordinate overlapping files, and follow the current AGENTS instructions, monitored build wrappers and shared device queue. The 27 numbered rows plus five pin commits give 32 proposed commits. Follow the release boundary above. Each numbered row is one proposed commit, independently testable on its parent. Each test listed is a minimum. A row is complete only once its replacement checks actually execute. Record test counts, skips and results. Do not count a missing fixture, emulator, binary or filtered-out test as a pass.

**Pin rule.** Every Rust source change alters the source digest, even when the release binary is identical. For each R row below, run the native tests and clean three-target reproduction against that source, then make an immediate separate pin commit Rn-P naming the exact source commit, reviewed source digest and three reproduced binary digests in `reproduce.py`. Verify packaging, interop and CI on the pair. The R commit alone is source-testable, not packageable with the old pins. Treat the pair as one landing and revert unit. Never bypass the pin check, publish an intermediate source-only revision or defer all pin updates to the end. Python-only fixture changes are outside the current compiler input list.

### 1 · Preserve coverage before removing callers

| ID | Proposed commit | Independent proof |
|---|---|---|
| 01 | **Record the supported command matrix.** Add data-driven tests alongside `gate_test.py`, `role_test.py` and `gate_ssh.py`. Classify old standalone positives separately from existing gate denials. | Run baseline with disposable roots. Check each role, the ticket and admin. Keep the stale forced-line and already-open SSH revocation tests. |
| 02 | **Extract neutral Python fixture utilities.** Move frame, UUID, digest, book and canonical JSON helpers from `test.py` to a shared fixture module. Change imports without changing the exercised protocol. | Run the existing standalone and gated suites. Compare canonical bytes, operation scopes and test counts. Check device and K5 scripts for imports. |
| 03 | **Port publication failure tests to the gate.** Carry the existing process barriers into grant-bound stage, publish, duplicate, status and finalize tests. | Kill before and after publication. Retry the same intent, verify one visible book and clean revision, and preserve ambiguous outcomes. Run the fault build only in disposable tests. |
| 04 | **Port reading and lifecycle coverage.** Map segment-era invariants to v4 profile, notes and delete suites. Document tests that only specified retired behavior. | Check concurrent notes, stale position writes, corrupt-file isolation, deletion interruption and deliberate re-add. Verify a three-device profile after one grant is revoked. |
| 05 | **Add executable checks on all release architectures.** Introduce a v4 smoke runner for `reproduce.py` alongside the existing tests. | Run x86-64, ARM64 and ARMv7. Establish a successful authenticated read and write plus a denial on each target. If user-mode QEMU cannot initialize the gate, use an isolated compatible Linux VM or real target. Keep this step open until positive coverage works. A version probe alone is insufficient. |
| 06 | **Move packaged Kotlin interop to v4 fixtures.** Update `checkCatalogInterop`, including the explicit `RemoteSetupTest.sftpOnlyLoopback` filter. Run personal SFTP record snapshots and gate setup through current entry points. | Execute the packaged interop task. Verify named tests ran against the staged x86-64 helper and the personal case used SFTP. Preserve canonical-vector coverage. |
| 07 | **Move the OpenSSH integration suite to current connections.** Update `OpenSshIntegration.kt`, `ssh_fixture.py` and `ssh_faults.py`. Replace legacy recovery expectations with current diagnostic behavior. | Explicitly run `:cloud-library:checkOpenSsh`. The ordinary JVM test task excludes this suite. Check real SSH round trips, interrupted upload, pinned host refusal, revocation and personal single-writer refusal. |
| 08 | **Move Android and benchmark fixtures off standalone setup.** Update `CloudStageFourTest`, `pixel_test.py`, disposable device fixtures and any remaining standalone K5 launchers. Port or retire `measureV3` with its callers. | Compile instrumentation, run the selected transfer-sheet test and an actual disposable connection round trip. Check CI selectors and retained K5 workloads. Preserve K5 personal SFTP coverage. |
| 09 | **Switch helper check runners to replacement suites.** Update `check.sh`, `reproduce.py` and the helper README. Remove superseded standalone positive runners once their coverage map is complete. | Run quick and full helper checks and all three Kotlin tasks. Search all tracked runners for stale invocations and imports. Retain rejection fixtures. |

### 2 · Close the executable entry points first

| ID | Proposed commit | Independent proof |
|---|---|---|
| R1 | **Remove standalone CLI dispatch.** In `main.rs` accept only the explicit surviving entry forms. Remove root injection and the standalone read-only option. Ensure only a parsed grant can reach device storage. Flip the CLI matrix to required denials. | Run the CLI matrix against debug and reproduced release binaries, then packaged binaries at R1-P, including a valid old request with no launcher flags. Assert refusal before initialization or mutation. Recheck version, account utility, ticket, Owner and restricted-device success. |
| R2 | **Require a concrete grant in the store dispatcher.** Remove standalone capabilities, schema 3 root initialization and binding, optional authorization branches and legacy operation advertisement in `store.rs`. Keep shared directory names and time helpers. | Run all roles, stale access revision, revoked grant, wrong root, profile isolation, paging and streaming inventory. Verify admin init still works. |
| R3 | **Remove segment and per-device position I/O.** Delete the old stream engine, position writer and routing in `store/events.rs`, `store.rs` and `disk.rs`. Preserve device IDs, UUIDv7, position validation, event-body validation and reference checks. | Run profile and notes fixtures, conflicting event identity, invalid references, progress replacement, and unchanged notes and ink after a page turn. |
| R4 | **Remove standalone catalog storage.** Delete catalog-specific staging, slot reads, commit and `replace_catalog`. Keep shared book staging and scan output. | Reject catalog forms. Verify publication, duplicate handling, part hashing, oversized record handling, metadata discovery and unchanged v4 catalog interoperability. |
| R5 | **Narrow deletion to the gated manifest.** Remove staged manifest support, legacy sidecar traversal, retention and cleanup routing. Keep exact inline confirmation, bounds, journal evidence, tombstones and failure recovery. | Run the full gate deletion fault matrix. Reject changed scopes, preserve unexpected files and profile data, and verify terminal tombstone selection after repeated re-adds. |

After R1 the legacy routes must remain closed throughout cleanup. Remove newly orphaned private helpers in the same commit as the last caller where practical. Do not introduce a hidden test-only dispatch option to keep old fixtures alive.

### 3 · Retire Kotlin callers and preserve local data

Use paths relative to `modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/` unless marked app. Port tests that directly reference a removed API in the same commit as the removal. Run `:cloud-library:test` at every K step and Libre app tests for app and persisted-model changes.

| ID | Proposed commit | Independent proof |
|---|---|---|
| K1 | **Capture saved-state upgrade fixtures.** Freeze synthetic examples from the old serializer in app tests for `CloudReading.kt`, connection state, queue and uncertain operations. Include a v4 profile with an empty legacy journal and an old checkpoint containing actual segments or pending edits. | Load with the baseline reader. Record scope, pending identities, fingerprints, consumed intents, profile checkpoint, positions and outstanding operation IDs. Include damaged and wrong-profile inputs. |
| K2 | **Separate checkpoint decoding from remote journals.** Add a versioned decoder and an explicit scope field. Preserve pending work and the original bytes until a validated atomic replacement succeeds. | Round-trip each fixture twice. Interrupt the write, reopen offline and recover. If a populated legacy journal cannot be mapped unambiguously, preserve it and surface recovery guidance. Never discard edits, guess profile ownership or upload old history automatically. |
| K3 | **Route app reading through the profile capability.** Remove old position commit, pull and push branches in app `CloudReading.kt`. Keep local guest behavior and distinguish unavailable data from empty data. | Exercise Guest, Friend, Manager, Owner, offline reopening, failed delivery and retry. Confirm no guest remote reading writes and no duplicate edits after restart. |
| K4 | **Retire legacy setup negotiation.** Remove `Proposal`, standalone propose/accept/reconnect and obsolete removal flow in `v3/Setup.kt`, `ShellProvider` in `Provider.kt` and its launcher in `Transport.kt`. Remove stale root-only key generation in app `CloudVault.kt` when unused. | Test fresh and returning gate setup, personal SFTP, owner handoff, key utility installation, restore and stale saved connections. Preserve current Installer functions, gate scan streaming and the fixed device launcher. |
| K5 | **Retire projected catalog publication.** Remove the app publication queue for providers without profile support and the old projected catalog path in `SharedCatalog.kt`. Keep current record snapshots. | Verify a metadata-only change with unchanged inventory revision, cold/warm open, rebuild, stale cache rejection and no personal visibility in shared records. Exercise the internal SFTP provider used during Owner publication. |
| K6 | **Remove obsolete damage-recovery actions.** Delete legacy recovery dialog and actions in app `CloudActivityHealth.kt` and `PrimaryLibrary.kt` and the retained-generation write plan in `DamagedGeneration.kt`. Keep membership evidence and diagnostics. | Verify a damaged record is reported, the original remains available locally and diagnosis cannot initiate retirement. Confirm ordinary approved gated deletion still works. |
| K7 | **Retire SFTP-only deletion and legacy manifest construction.** Remove unreachable retirement handlers in `SftpProvider.kt` and old file enumeration and manifest staging in `LibraryClient.kt`. Preserve the personal SFTP deletion refusal. | Check hide, remove download, gated batch deletion, status recovery and exact metadata confirmation. Both personal and withdrawn SFTP must refuse permanent deletion. |
| K8 | **Remove old SFTP repair and projected catalog branches.** Remove the now-unused legacy repair implementation, obsolete slot codec branches and unused transport methods after the last caller. Keep `ownerRecords`, `publishRecords`, current scan and record-only codec. | Verify warm personal refresh, revision advance, fallback cache exclusion, lost publication reply, changed metadata and large-library warning. Compare current SFTP workload request counts. |
| K9 | **Remove per-device SFTP position and segment handlers.** Remove position, stream index, append, list and read paths from `SftpProvider.kt`. Retain book-key validation and leftover-file detection. | Run personal and fallback reading-data round trips. Check single-writer enforcement and interrupted publication. Old files in a fixture must remain untouched. |
| K10 | **Delete the network journal and obsolete command values.** Remove `RemoteProvider.pull/push/positions`, stream assembly and unused wire enum values. Keep a minimal local compatibility decoder as long as persisted data requires it. | Search production callers and compile all variants and test sources. Reload K1 fixtures. Verify current annotations, conflict resolution, bookshelf membership, transfer recovery and offline edits. Preserve persisted enum spellings or decode them explicitly. |
| K11 | **Tighten application provider contracts.** Expose profile-aware connections at the app boundary. Keep the internal SFTP storage delegate distinct. Remove leftover null-profile routing in app integration only where the connection contract guarantees it. | Test both providers, Guest access, disconnected state, the OwnerLibrary delegate’s internal publication and reconnect after changed permissions. No forced non-null assertions on absent connections. |

**Important dependency.** The app sees a profile reader on both GateProvider and OwnerLibrary. OwnerLibrary itself delegates shared book work to SftpProvider. That internal delegate can call `discover` without a profile reader. Preserve the direct v4 inventory path or replace it with an explicit internal method before deleting legacy discovery. Never equate a null reader on an internal component with a schema 3 server.

### 4 · Prove the release transition

| ID | Proposed commit | Independent proof |
|---|---|---|
| V1 | **Add a previous-build handoff and upgrade rehearsal.** Use disposable copies of a populated v4 library and the exact previously approved helper and app. Add compatibility fixtures for old app/current gate and current app/old gate. | Record supported and refused operations. Check the Owner setup mismatch path explicitly. Verify active grants, pending edits, profiles, current generation, handoff evidence and inventory after a supported transition. |
| V2 | **Enforce the final packaged surface and update documentation.** Make the command matrix a release check, remove obsolete setup examples and update the manual, helper README and active contract. | Run the full matrix below, compare the resulting interface to the acceptance contract, and record source revisions, target digests, exercised tests and any unsupported combinations. |

## 1.0.0 qualification record

R1 closed standalone entry points. R2 removed 122 net lines from the Rust dispatcher. Device dispatch, inventory and publication now require a grant. The old Kotlin proposal and root-only key formatting code is scheduled for K4. No supported setup path depends on it. Never reuse those lines for a device grant.

**R2 compiler inputs** at `a2625931e92c49f432ff8773894c000bf2aec0e5` produced source digest `f14475082a7ec2210c9cec2dd3fc8eb1e0eb10a8ab74ab3a658f86823d14e64f`.

| Target | Bytes | SHA-256 |
| --- | ---: | --- |
| `aarch64-unknown-linux-musl` | 1073352 | `02edd965ed0344e3726cc9ad39d74728f7f197228ae1c41b2e36f10214e26f2e` |
| `armv7-unknown-linux-musleabihf` | 1104988 | `e3ee02bce8f136f9102c4c62fdacf405985faba2bbf8fecc60cf30d434dbc028` |
| `x86_64-unknown-linux-musl` | 1306464 | `99685168b604b5d0fe8c29b03eee620ad47522a6bca8d7293e2257298fdcda35` |

WSL ran 158 Cloud Library tests, 50 catalog interoperability checks and one OpenSSH integration test without skips. Two clean builds agreed on all three targets. Native checks included the command matrix, publication and deletion recovery, concurrent profile edits, revocation, handoff and OpenSSH. ARM execution used Linux guests. Physical Pi testing is separate.

### Previous-build rehearsal

On x86-64 Linux, preserve the previous verified `assets/doxa-remote/` contents including the manifest in `build/handoffV1/previous/` before staging the new package. Run `:cloud-library:checkPreviousHandoff` with the monitored launcher. For direct Gradle runs an alternate directory can be specified with `-PpreviousHelperAssets=path`. Use only trusted artifacts. This test executes real binaries in disposable accounts represented by temporary directories.

The four cases passed for each of two earlier bundles, signed build 80 (`cd48c58b`, helper `aa741507`) and R1-P (`52818623`, helper `a8121e91`). The production Kotlin sources were identical. The tests paired that client with each bundle. They did not perform an Android package upgrade.

| Case | Result |
| --- | --- |
| Personal SFTP | Reopened saved state without installing a helper. |
| Dirty revision or missing active helper | Refused the transition. No implicit fallback. |
| Different active helper digest in either direction | Existing grants could reconnect. Owner setup and handoff stopped. Separate approved key utility installation left the gate unchanged. |
| Matching old Owner build withdraws and uninstalls, new build takes over | Preserved the ticket and receipt through a personal session, reinstall and explicit reactivation. Checked grant roster, managed lines, generation, original bytes, separate profiles and delivery of a pending edit. A stale roster review failed. |

### Package verification

The [release command checks](../../tools/doxa-remote/README.md#release-command-checks) exercise staged assets and the optimized APK. A synthetic ZIP fixture accepted identical entries and rejected a modified ARMv7 entry. Use the matching CI run for the actual APK, Android unit tests and emulator results. Physical multi-device checks and installed-app upgrades remain separate release checks.

## Upgrade and rollback runbook

1. Rehearse before distributing a new build. An app update alone leaves the old helper installed. `OwnerPlan.kt` and `OwnerHandoff.kt` compare the installed executable against the app artifact. An unfamiliar digest must still stop setup. Verify the current helper and the key utility separately.
2. On a disposable store, test whether the matching old app can complete withdrawal and verified removal, then whether the new app can consume the same handoff evidence, reinstall and reactivate. Include already-withdrawn and personal stores. Verify before promising this route to users. If the transition fails, block rollout and design a reviewed migration separately. Never replace an active gate behind its recorded identity.
3. Test a clean store and a store with outstanding work. Drain or explicitly reconcile operations before changing access. Verify that an unrecognized or absent executable, dirty revision or changed roster does not enable fallback. Check that the previous app can still read local data before promising rollback across a checkpoint rewrite.
4. For a regression before distribution, revert the affected logical change and its associated pins together and rerun the matching checks. After deployment use only a verified handoff path. Preserve recovery evidence and local queues. Do not reinstall the standalone dispatcher as an automatic fallback.
5. Inventory obsolete standalone executables and SSH entries separately with the server owner. An old root-only forced line pointing at the new binary should fail. One pointing at an old binary still invokes that old binary. No automated edits to unrelated keys or old libraries.

## Final test matrix

- **Native helper.** Use the monitored `tools/doxa-remote/Check-Remote.ps1` runner for quick checks and full reproduction. Keep fault injection out of packaged builds. Compare two clean outputs on all three architectures. Confirm the source digest and packaged bytes match pins.
- **Kotlin and packaging.** Use the monitored WSL Gradle wrapper for `:cloud-library:test`, `:cloud-library:checkCatalogInterop`, `:cloud-library:checkOpenSsh` and `:app:testLibreDebugUnitTest`. Verify the packaged Libre helper assets and the optimized SSH login path. Record which jobs ran locally and which ran in CI.
- **Android.** Use the shared queue and the designated Pixel Test profile for any device work. Reopen a saved book offline, reconnect, edit on multiple devices, revoke one device and verify convergence and isolation. Check an Owner personal library and a withdrawn interval. Exercise app upgrade with outstanding reading edits. Use disposable fixtures and preserve original user data.
- **Repository.** Check active scripts, task filters, tests, launcher templates, manuals and CI jobs for retired positive calls. Classify remaining references as rejection tests, saved-data readers, valid schema 3 records or historical documents. Run `git diff --check`. Compare source lines and binary sizes after correctness is established.

## Scope and estimates

The static estimate is 750–850 Rust lines, 900–1,050 Kotlin module lines and roughly 100–180 Android integration lines before new compatibility and test code. These are planning ranges, not a success threshold. Leave package moves, supported v4 command pruning, enrollment consolidation and a new damaged-book recovery operation for separate reviews.

## Source map

- [Current library contract](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/docs/specs/doxa-remote-v4.md) and [helper test protocol](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/README.md)
- [CLI](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/src/main.rs), [dispatcher](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/src/store.rs), [events](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/src/store/events.rs) and [deletion](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/src/store/lifecycle.rs)
- [Helper checks](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/check.sh), [source pins and reproduction](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/reproduce.py), [SSH tests](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/tools/doxa-remote/gate_ssh.py) and [Gradle test selectors](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/modules/cloud-library/build.gradle.kts)
- [Kotlin shared and legacy code](https://github.com/fpqc/doxa/tree/eca550e6264d11d75971fec6d2373e6bfb317444/modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3), [profile and gate code](https://github.com/fpqc/doxa/tree/eca550e6264d11d75971fec6d2373e6bfb317444/modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4), [Android checkpoints](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/app/src/main/kotlin/CloudReading.kt) and [app library integration](https://github.com/fpqc/doxa/blob/eca550e6264d11d75971fec6d2373e6bfb317444/app/src/main/kotlin/PrimaryLibrary.kt)
