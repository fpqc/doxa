# Doxa Remote · Stage 4 review

Libre v3, Linux x86-64 and Pixel 8 Pro Test. Only synthetic data and temporary credentials. This is a coverage record, not a claim that every acceptance case in [the specification](../../docs/specs/doxa-remote.md) passed.

## Reproduction

Use the monitored WSL workflow in AGENTS.md with disk and memory preflight. Allow several GiB of scratch space under the test user's home. Run as an unprivileged Linux user with OpenSSH client and server, Python 3, the extracted sshd and libraries under `~/.doxa-2a/ssh-test/` used by `ssh_fixture.py`, JDK 21 at `/usr/lib/jvm/java-21-openjdk-amd64` for the Pixel SFTP fixture and the normal packaged helper inputs. Do not supply a real library path or account keys.

- Run `:cloud-library:test`, `:cloud-library:checkCatalogInterop` and `:cloud-library:checkOpenSsh`. The last task always executes. It starts a private loopback sshd with disposable keys, points the test launcher at a temporary home and uses the packaged helper. It never edits the account's SSH configuration. The harness controls the store directly for independent evidence and fault injection.
- Run `:app:testLibreDebugUnitTest` and `:shared:testAndroidHostTest`.
- Run the quick helper checks with `tools/doxa-remote/Check-Remote.ps1`. With the resulting fault-enabled Linux x86-64 debug binary, run `python3 -B -u ssh_faults.py /absolute/path/to/doxa-remote` from this directory in WSL under a monitor. The SSH forced command wraps a real subprocess at numbered barriers. Setup and reconciliation use the local fixture. This is process interruption testing, not a power-loss test.
- For Pixel only, set `ORG_GRADLE_PROJECT_doxaStageFour=true` in the WSL build environment and run `:app:assembleLibreDebug`, `:app:assembleLibreDebugAndroidTest` and `:cloud-library:preparePixelSftp`. Copy the matching Libre debug APK, instrumentation APK and `pixel_test.py` into the Windows mirror's ignored `build/stage4/` as `app.apk`, `test.apk` and `pixel_test.py`. The opt-in application ID ends in `.stage4.debug`. Normal installs are separate.
- Probe the shared queue first. Start with the Pixel 8 Pro unlocked in Test (11) on the launcher or the regular Debug app. Run `python build/stage4/pixel_test.py` from the mirror for forced read-only SSH, then separately with `--writable` for forced writable SSH or `--writable --sftp` for an Apache SSHD server without exec. Add `--auto` to the latter on Wi-Fi to exercise the fresh defaults. The script uses the shared runner, a temporary reverse port and an isolated in-memory database. Require exit zero, a matching SUCCESSFUL request and fixture teardown. Never run instrumentation against an existing library.

## Evidence and limits

The monitored WSL run reported 24 cloud tests, one catalog interop case and one OpenSSH case (2m 16s). Libre Debug and shared host reports contained 1,902 and 3,318 tests respectively, with no errors, failures or skips (8m 12s including reused tasks). The isolated instrumentation rebuild took 49s incrementally. These are elapsed task runs, not a filesystem comparison.

Pixel 8 Pro Test queue successes were #2480 (forced writable), #2481 (forced read-only) and #2482 (SFTP manual verification). The tests drive the real Library details UI and coordinator against a disposable store. The extra default Wi-Fi run (#2484) stopped at the lock screen before installation, so automatic verification remains unconfirmed on device. They use the same pinned SSH connection flow but do not navigate the full app from launch.

| Gate | Exercised | Still open |
| --- | --- | --- |
| I1 | Install declined and approved, unsafe parent mode and UID, lost install and uninstall in the Host double, execution refusal over SSH, uninstall followed by SFTP, forced read-only and writable keys on Pixel, no-exec SFTP transport. | Execution refusal uses exit 126, not a real noexec mount. No exhaustive OS, authentication, rollback or interrupted deployment matrix. |
| I2 | Alternating Shell and SFTP sessions. 150 and 200 MiB in each mode with SHA-256 at source, stage, publication, download staging and destination. Shell verification avoids a download. SFTP read-back, opt-out, pending marker and manual retry. Replacement and rename-only position paths. | No physical Wi-Fi loss during a read, full offline queue migration, two physical devices or end-to-end additional source browsing. |
| I3 | 209 SIGKILL, 62 SIGHUP and 62 SIGPIPE injections over OpenSSH. Same and different hash publication races both returned BUSY to one session. SFTP handoff completed a proven rename and blocked an ambiguous one. A test-only independent stream experiment crossed the 512-event boundary, caught a second device's note despite unchanged revision and compared incremental and full replay. Mixed metadata still invalidated the catalog. | No change to the single-writer SFTP contract. The experiment interleaves two logical installations. It does not prove arbitrary concurrent publication safe. Remaining gaps include exhaustive disconnects around deletion, late saves, cleanup and uninstall. |
| I4 | Deleted the entire disposable catalog repeatedly, invoked the rebuild provider in both modes and compared membership, metadata, hidden state, positions and conflicting notes against seeded facts. Repeated after confirmed delete and identical-byte re-add. Checked unchanged authoritative files. Separately exercised the actual Rebuild control on Pixel and late retired sidecars in SFTP tests. | The large restore and Pixel UI drills are separate. Missing or malformed records remain withheld. Receipt-based membership recovery, Recover as a new book, damaged covers and cross-device re-extraction still need implementation or proof. |
| I5 | Pixel downloaded, removed and downloaded again, protected an external original, cancelled permanent deletion, checked the disabled button and confirmed with the checkbox. Read-only hide and local removal left the remote unchanged. Checked mismatched confirmation, stale scope and selected helper removal. | The test opens the confirmation through the coordinator. It does not swipe the library sheet. Permission revocation and partial batches still need coverage. |
| I6 | Repeated rebuilds and verification in Library details. SFTP cost warning. Flipped one byte without changing size, deleted one record, truncated another, removed content and added a leftover in a disposable tree. Both modes diagnosed damage, refused shared publication and preserved revision and authoritative files. | Still need the full interruption matrix for cache replacement, final scan checks, progress cancellation and partial results on device. |

I7 remains the one-time Raspberry Pi 4 check before 1.0.0.

## Regressions found

- Approval cleanup could resolve to coroutine cancellation. Explicit proposal cleanup now preserves the caller's job.
- The helper's successful `tombstoned` state was interpreted as failure. Normalize only that confirmed outcome and preserve pending removal.
- Report a protected original explicitly and distinguish length and digest failures. Report late files under a retired SFTP generation as Leftover files without inheriting them.
