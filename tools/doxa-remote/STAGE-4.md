# Doxa Remote · Stage 4 review

Libre v3. All destructive tests use synthetic libraries and temporary credentials. Do not point a fixture at an existing library. The scope is the v3 acceptance plan in [the spec](../../docs/specs/doxa-remote.md).

## What changed

A missing or truncated record no longer has to cost a reader the entire history. During explicit inspection, the helper or SFTP provider checks the live directory and lifecycle fence, matches a unique publication intent to a complete receipt, then streams the content to check the exact SHA-256 and length. A cached record can supply descriptive fields only when its digest matches. A cold client falls back to a short hash. An unknown format requires a matching local copy before opening. The projection cannot be published as a record or used to evict the original. Damaged metadata stays visible in Library details. Deliberate edits outrank extracted fields. Regenerated covers stay on the device.

The exceptional journal lookup walks operations. It is intentionally absent from normal discovery. SFTP can transfer an entire damaged book and reads the operation journals during inspection. Rebuild warns before that transfer. An interrupted inventory, disputed evidence or missing content keeps the previous catalog. Verify is read-only.

If the receipt is missing but one valid intent, predecessor and verified object remain, **Recover as a new book** requires a matching local source, write access and explicit confirmation. The app stages the verified replacement before retiring the old generation. Retirement keeps all old files and authorizes zero unlinks. A new generation starts empty with the retirement fence as predecessor. A competing generation, bad digest, inconsistent receipt or unproven predecessor blocks recovery. No automatic cleanup. The fence and new publication are separate transactions. Losing the connection in between can leave a retired generation and staged bytes. Never mistake this for a successful new upload.

## Reproduction

Use the monitored WSL workflow in AGENTS.md with disk and RAM preflight. Allow several GiB of scratch space. Use the unprivileged Ubuntu-Calibre checkout, Python 3, OpenSSH client, the extracted sshd and libraries at `~/.doxa-2a/ssh-test`, and JDK 21. The real execution-denial test needs an existing writable `noexec` mount at `/run/lock`. The test creates and removes a private temporary directory there. No mount changes.

1. Run `tools/doxa-remote/Check-Remote.ps1 -Reproduce` for the helper. Run `python3 -B -u ssh_faults.py /absolute/path/to/doxa-remote` in this directory in WSL under a monitor using the fault-enabled x86-64 debug helper from that run. The forced command wraps a real subprocess. Reconciliation uses the local fixture. Process interruption does not simulate power loss.
2. Run `:cloud-library:test`, `:cloud-library:checkCatalogInterop`, `:cloud-library:checkOpenSsh`, `:app:testLibreDebugUnitTest` and `:shared:testAndroidHostTest`. The OpenSSH integration starts a private loopback sshd with disposable keys, installs the packaged helper into a temporary home and inspects the synthetic tree independently.
3. For the Pixel, build `:app:assembleLibreDebug`, `:app:assembleLibreDebugAndroidTest` and `:cloud-library:preparePixelSftp`. Keep the regular `io.github.fpqc.doxa.libre.debug` app installed. Check hashes, application IDs and signing identities. Use the same existing debug identity for both APKs. Upgrade the app in place through the shared queue in Test only. Copy the matching signed instrumentation APK as `build/stage4/test.apk` and this directory's `pixel_test.py` to `build/stage4/` in the Windows mirror.
4. Probe the shared queue first. Start on the Pixel 8 Pro launcher in unlocked Test (11). From the Windows mirror run `python build/stage4/pixel_test.py` with one row of flags per session. Require exit zero, a matching SUCCESSFUL request and successful server teardown. Only the instrumentation package is removed. Each run uses a unique credentials file, disposable app storage and preferences, an in-memory Room database, an ephemeral reverse port and a new server fixture. The server checks its final state independently.

| Flags | Coverage |
| --- | --- |
| none | Forced read-only. Local removal and hide leave the server unchanged. |
| `--writable` | Forced writable. Download, local removal, redownload, upload, protect original and confirm permanent deletion. |
| `--writable --sftp` | No exec. Automatic verification off, pending marker and manual retry. |
| `--writable --sftp --auto` | Default automatic verification on Wi-Fi. |
| `--writable --sftp --lost-wifi` | Simulate connectivity service loss during automatic verification and retry. No change to device radio settings. |
| `--writable --damage` or `--writable --sftp --damage` | Damaged record and missing receipt. Cancel, confirm, rebuild again, check old and new bytes. |
| `--sftp --cancel-verify` | Cancel a 16 MiB read-back using the UI. Compare the store with the initial snapshot. |

## Evidence

The final WSL run took 8m 11s with reused tasks. Reports contained 28 cloud, 1,902 app and 3,318 shared host tests plus the two dedicated integrations, with no failures or skips. Both clean builds produced identical helper bytes for all three musl targets. ARM checks used emulation. The normal Libre Debug installation was upgraded in place in Test (#2507). Runs #2508–2511 passed verification cancellation, simulated connectivity loss with verification on the next request, and the recovery flow again over Shell and SFTP. The simulated loss makes the application connectivity service unavailable during the read. The physical radio stays on.

- **I1.** Fresh installation, refusal, wrong key pin and password, unsafe ancestor and owner, interrupted installation and uninstall, actual SSH execution refusal on a noexec filesystem, forced keys, digest checks, selected uninstall and SFTP reconnect. Post-uninstall comparison checks all eight live book identities and authoritative bytes.
- **I2.** Alternated modes. Transferred 150 MiB and 200 MiB in each with independent hashes at source, stage, publication, download staging and final destination. Shell verification avoided a download. Exercised SFTP manual and automatic read-back, position overwrite and rename-only behavior.
- **I3.** 351 real OpenSSH signal injections (227 SIGKILL, 62 SIGHUP, 62 SIGPIPE), including retention, unlink and cleanup. Same-hash and different-hash races returned BUSY to one writer. A second handler completed proven publications. Handoff after a confirmed tombstone cannot inherit unlink permission. An ambiguous pre-rename outcome stays dirty. Two logical writers exercised independent stream replay across a seal, overlapping position saves and generation changes. The production single-writer SFTP requirement remains.
- **I4.** Deleted the disposable catalog directory, rebuilt repeatedly through both providers and compared membership, hidden state, metadata, positions, note conflicts, generations and unchanged authoritative files. Tested missing and truncated records, missing and corrupt covers, mismatched content and predecessor, missing receipt, read-only refusal, bad replacement source, cross-mode recovery events and edit priority. A late restored record and retired sidecars did not reappear in the new generation. Pixel Test #2497 and #2498 exercised the actual Library details entry point and confirmation with both providers.
- **I5.** Pixel Test #2499–2502 repeated the baseline transfers on the persistent installation. #2503 and #2504 swiped up from the collapsed selection sheet, checked the confirmation guard and exercised read-only hide. Revoked unlink permission left a visible pending removal and a durable retirement fence.
- **I6.** Verified catalog slot rotation, corrupt and stale slots, lost replies, publication failure and read-only fallback. Mid-scan failure, cancellation and changed or odd tokens cannot replace the accepted cache. Verification diagnosed damaged content, missing/truncated records, missing content and leftovers with no authoritative changes.

## Limits

A single physical phone and disposable WSL peers do not prove simultaneous operation on two physical devices. The independent-stream experiment does not authorize concurrent SFTP writers. The tests separate large-file provider transfers from UI checks. They do not exercise every external additional-library server, every multi-book interaction or every server disconnect timing. Missing or contradictory transaction evidence can still require manual review. The recovery tests check cover integrity on the server and local-only metadata events. They do not visually compare generated covers on two devices. **I7** remains a one-time Raspberry Pi 4 check before 1.0.0.

## Cloud Librarian device enrollment

The Android credential changes at `184c2987` replace the old saved-import reconnect exercise. The app signs ordinary requests with a generated device key. A setup password or Full-access key can inspect and configure the library. The setup connection closes before routine transfers. Keep the [reader instructions](../../docs/cloud-library.md) separate from this disposable test.

1. Build Libre Debug, its instrumentation APK and `:cloud-library:preparePixelSftp`. Use a temporary test profile and the shared queue. Run `python3 -B tools/doxa-remote/device_fixture.py app/build/generated/doxaRemote/assets/doxa-remote/x86_64-unknown-linux-musl` from the checkout in the host test supervisor. Repeat with `--sftp` for the virtual SFTP-only root. Close stdin and wait for fixture exit in cleanup.
2. Map the reported loopback port with the queue. For each phase start a separate instrumentation process for `CloudVaultStorageTest#deviceEnrollment`, passing the JSON configuration fields as arguments, renaming `port` to `fixturePort` and setting `devicePhase`. Use only the synthetic UUID and library created by this fixture.
3. Run `generate`, then `deny`. Send the single public line from the debug app’s `cache/grant-test-<library UUID>.pub` to fixture stdin. Wait for `linked`. Run `link` then `restart`. The second process checks silent reconnect, drops the live session and requests a refresh. SFTP requires explicit single-writer acknowledgment at initial link.
4. Send `revoke` on its own line and wait for `revoked`. Run `revoke` to confirm a new login fails. Always run `cleanup` to remove the test alias, public line and fixture preferences. Removing a public line cannot end an already authenticated SSH session.
5. To exercise recovery, after the first revocation and before cleanup, run `replace-lost`. The test removes only its own disposable alias, checks the recovery message and keeps the profile. Send the replacement public line from the same cache path, wait for `linked`, run `relink` and `restart`, then revoke again. The fixture rejects reuse of the first public key.

### Interactive Full-access test

Use a Test profile with a secure lock already configured by the operator. Never set or reset the device lock in the test. Use the same supervisor with `--sftp --admin`, which accepts a single temporary RSA key only in the virtual SFTP root. Never pass it a real credential.

1. Run `admin-import` instead of `generate`. The test creates an encrypted RSA key in memory, rejects an incorrect passphrase, imports it into Android Keystore and writes the public line. Send that line to the fixture and wait for `linked`.
2. In a new instrumentation process run `admin-login` with a supervisor timeout of at least 200 seconds. Cancel the first system prompt, tap the retry button and authenticate at the second system prompt. The test verifies the saved key cannot start a device login, a different endpoint cannot reuse the grant and successful setup leaves no provider or authorization for transfers.
3. Revoke the public line and run `cleanup` even if a check fails. Confirm the test alias was removed and the virtual server exited. The ordinary storage test separately exercises the generated P-256 key policy and missing-alias recovery.

### Pixel 8 Pro Test evidence

- #2994 passed the encrypted import, cancellation and PIN retry, saved-key sign-in after process restart and cleanup. This used the Android credential path. No fingerprint or face enrollment was exercised.
- #2995 (OpenSSH with Cloud Librarian) and #2996 (virtual SFTP) passed enrollment, silent reconnect, forced session loss, revocation, local alias loss, replacement, restart and cleanup. Both checked Android's 900-second authentication policy on generated admin keys. The SFTP fixture does not establish OpenSSH account confinement.
- `CloudAuthorizationTest` advances a test clock through the 15-minute and background expiry boundaries. Key loss uses disposable alias removal. Neither a physical lock reset nor a real-time 15-minute wait is required by this drill.
