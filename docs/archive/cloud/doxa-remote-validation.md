# Cloud Library validation · Libre

Run against disposable stores. The Pixel check uses the Test profile. The [release scenario](../../roadmap.md#cloud-library-checkpoints) still needs a physical run across devices.

| Case | Evidence and expected result |
|---|---|
| Interrupted deletion | [Deletion fixture](../../../tools/doxa-remote/gate_delete_test.py) covers nine process interruptions. A crash while writing the issuer or intent or before the journal rename leaves the operation absent. Finalization cannot delete the book. The test repeats the confirmed request and verifies that staging evidence survives. |
| Reading and revocation | [Four-client test](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/GateReadersTest.kt) opens one EPUB under two identities. It checks independent chapters, notes, shelves and hidden state, then retries offline work after one device loses access. |
| Access changes | [User access](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/UserAccessTest.kt) checks stale work across permission changes. [Local book tests](../../../app/src/test/kotlin/ReaderLibraryAccessTest.kt) distinguish verified bytes from a detached Room entry. A detached entry has no checkmark. Old Guest history stays local. |
| Profile recovery | [Profile tests](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileReaderTest.kt) retry a missing notes file after restoration and a shelf creation after a lost reply and peer rename. [Reading tests](../../../app/src/test/kotlin/CloudReadingTest.kt) cover note ancestry, clearing the final PDF comment, position ties and independent retries. |
| Shelf identity | [Shelf tests](../../../app/src/test/kotlin/CloudShelvesTest.kt) require an unambiguous, unchanged projection for the immediately preceding Friend or Manager permission. Pending edits, Guest history and unrelated grants stay separate. Existing independent local shelves are never bulk merged. |
| Enrollment | [Reader links](../../../app/src/test/kotlin/ReaderLinksTest.kt) and [Owner links](../../../app/src/testDebug/kotlin/CloudEnrollmentTest.kt) check uncertain cancellation, quotas and QR lifetime. Test a fresh exchange with the physical cameras separately. |
| Writer handoff | [Owner fallback](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerFallbackTest.kt) checks explicit writer changes, stale sessions, sealed notes and recovery after lost replies. [OpenSSH](../../../tools/doxa-remote/gate_ssh.py) exercises activation, withdrawal and reactivation. |
| File transfers and restoration | [OpenSSH integration](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/OpenSshIntegration.kt) checks 150 and 200 MiB at five boundaries in Shell and SFTP and repeats the catalog restore. This test covers the shared transfer machinery. Use the separate schema 4 fixtures above for user behavior. |
| Library refresh | [Compose](../../../app/src/androidTest/kotlin/CloudStageFourTest.kt) checks the width beside hidden and visible controls. On a signed build use long titles at the wrapping threshold. Pull with an active session, then again after it idles. The filter strip and title widths should stay fixed. A terminal connection failure must still show offline status. |

## Local helper measurements

The [K5 runner](../../../tools/doxa-remote/k5_gate.py) now supplies the access revision and checks the Owner response for the current user model. These medians in milliseconds use three repetitions on WSL with the pre-deletion-fix x86-64 helper (`d64eb09e`). Cold and changed include a full scan. Warm reads one revision. The comparison excludes SSH, rendering and any simulated latency.

| Books | v3 cold | v4 cold | v4 warm | v4 changed |
|---:|---:|---:|---:|---:|
| 100 | 26.3 | 23.2 | 2.2 | 21.2 |
| 1,000 | 103.4 | 108.8 | 1.4 | 93.7 |
| 5,000 | 438.4 | 491.1 | 1.2 | 452.0 |
| 20,000 | 2,009.9 | 2,085.5 | 1.3 | 1,803.5 |

Warm checks stay small. The measured scan cost grows with the collection. See the [earlier SFTP and annotation experiments](doxa-remote-k5-pre-freeze.md) for separate workloads. Timing changes on a shared host alone cannot establish a regression.

## Remaining physical checks

Repeat the fresh Owner and reader QR flows, a live role change with a detached book, same-user reading on a second device, and the interrupted transfer and revocation scenario. Check the release UI under a real lock prompt. Use a disposable account and public-domain books. Leave the two Raspberry Pi OS checks until after F-Droid preparation. Process interruption tests make no power-loss claim.
