# Doxa roadmap

**Confirmed for 1.0 · [Cloud Library v4](specs/doxa-remote-v4.md).** Share a collection without sharing a reading position. An owner can keep using a personal library. A second reader can open the same book and see a different page, different notes and different shelves.

Android now uses schema 4 for personal SFTP and Cloud Librarian owner connections. [Linking a second phone](ssh-access.md#how-to-enroll-another-device) grants access to the same owner profile. Guest, Friend and Manager enrollment and the [three Owner setup paths](ssh-access.md) still need two-phone release validation. Keep v3 as a private test baseline.

## Before 1.0

Release a dependable reader on Android 15 and later. Local reading must work without an account, network connection or server. Complete the [cloud checkpoints](#cloud-library-checkpoints) before freezing the candidate.

| Order | Remaining release check | Evidence to keep |
| --- | --- | --- |
| 1 | Finish the reader and library polish pass on optimized Libre. Check rapid overview jumps, pagination under the slider, bookmark targets, large text, RTL, transfers, reconnects and switching libraries. | Reproduce reported failures on real books and repeat the gestures after fixes. Check that each jump ends on a complete, readable page. |
| 2 | Repeat the [credential provisioning tests](../tools/doxa-remote/STAGE-4.md#pixel-8-pro-test-evidence) on v4. The v3 secure-lock PIN and key replacement drills passed on Pixel 8 Pro. | Repeat the drills if authentication changes. Expiry uses a test clock and key loss uses a disposable alias. Never promote an existing test import automatically. |
| 3 | Rehearse an in-place update and backup restore. Check books, positions, speech resume after process death, bookmarks, notes, shelves and preferences. Verify pending edits survive a disconnect. | Compare the restored library with a known fixture. Account for the [backup exclusions](PRIVACY.md#credentials-and-backups-on-android). Confirm the original files still hash identically. |
| 4 | Freeze dependencies and repeat the [performance comparison](benchmarks.md) on the signed optimized candidate. Include one large single-file book and a book with hundreds of small files. | Record cold import, pagination completion, warm reopen, peak memory and repeated overview swipes against the same reference. Repeat the held-scrub memory comparison with matched gestures. |
| 5 | Finish [F-Droid preparation](#f-droid-preparation) and freeze the candidate. | Retain the exact source revisions, signing choice, APK and helper digests, build log and test record. |
| 6 | **Last before submission**, run [I7 on a Raspberry Pi 4](specs/doxa-remote.md#one-time-acceptance-before-100) once on each OS width. | Record target detection, install, hash, stage, commit, byte-identical read and kill-during-commit recovery on 64-bit and 32-bit systems. Use disposable libraries. |

### Release order

Use `v1.0.0-rc1` for the GitHub prerelease and Android version code **77**. Give every subsequent candidate a higher code. Publish `v1.0.0` as **Latest** with a code higher than every candidate (**78** if RC1 is the last). Keep the Libre package and signing identity unchanged for in-place upgrades. The `-libre` suffix belongs to the Android build label only.

### F-Droid preparation

- Use **Libre**, package `io.github.fpqc.doxa.libre`. Check the package, minimum SDK, version and changelog against the built manifest. Replace inherited listing images with current Libre screens using books cleared for redistribution.
- Rehearse an unsigned Libre build from a clean source checkout using the [manual build check](../.github/workflows/android-libre-fdroid-check.yml). This check has no publishing step. Pin the matching Compose Content revision and build the Office bridge and all three helper binaries from source. Check native licenses, scanner findings, bundled digests and the actual ARM payload.
- Validate the build recipe in the F-Droid environment. Resolve signing and update compatibility before choosing a distribution path. If reproducible signing is required, compare independent builds of the whole APK. Matching helper binaries alone only establish helper reproducibility.
- Review the [submission guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/), [inclusion policy](https://f-droid.org/en/docs/Inclusion_Policy/) and [reproducible build requirements](https://f-droid.org/en/docs/Reproducible_Builds/). Finish the Pi check above and obtain explicit approval before submission.

## Cloud Library checkpoints

**The release test.** Alex and Sam open the same EPUB. Alex stops at chapter 6 on a phone and continues on a tablet. Sam still sees chapter 2. Alex adds a note and files the book under Research. Sam sees neither change. Sam can hide the book without removing Alex’s copy. After Alex revokes Sam’s lost tablet, its queued edits cannot reach the library. Sam’s other authorized device still works. Revocation cannot erase files already downloaded to a device.

### From v3 to v4 for Doxa 1.0

Use [these milestones](specs/doxa-remote-v4.md#from-v3-to-v4) for development only. Do not ship intermediate formats or require a production v3 importer.

1. **3.1 · Personal library.** Create and reopen a schema 4 store over SFTP. Verify stable library and owner IDs, immutable transfers and a shared scan independent of other readers.
2. **3.2 · Cloud Librarian.** Bind the stable gate to a revocable roster. Verify the same store through the helper and reject stale credentials.
3. **3.3 · Reading data and shelves.** The [internal cloud module](specs/doxa-remote-v4.md#checkpoint-33--reading-data-shelves-and-shared-metadata) separates personal files and queues from shared metadata. Check offline edits, deleted generations and activation across transports.
4. **3.4 · More owner devices.** [Link a second device](specs/doxa-remote-v4.md#checkpoint-34--owner-linking-and-recovery) without copying a permanent private key. Test the [manual first key and optional OpenSSH configuration](ssh-management.md#manual-setup), then test a single scan for restricted access and both scans plus approval for full Owner access on two devices. Rehearse cancellation, expired invitations, reinstall and recovery after losing every device.
5. **3.5 · Sharing.** [Check Guest, Friend and Manager grants](specs/doxa-remote-v4.md#checkpoint-35--sharing) on each operation. Keep Guest data local, scope Friend data to a profile and verify Manager deletion through the last book.
6. **3.6 · Isolation and recovery.** Run the four-client release test above. [Exercise owner handoff](specs/doxa-remote-v4.md#checkpoint-36--isolation-and-recovery), interrupted publication, concurrent edits and revocation on open sessions.
7. **3.7 · Performance.** Review [the measured v3 and v4 comparison](specs/doxa-remote-k5-37.md). Owner traffic stayed constant as unrelated profiles grew. Review the [follow-up measurements](specs/doxa-remote-k5-pre-freeze.md) for fresh SFTP connections and annotation uploads before accepting the format.

**4.0** marks acceptance of the storage contract. The app release remains Doxa 1.0.

See [roles](specs/doxa-remote-v4.md#roles-and-storage), [personal files](specs/doxa-remote-v4.md#personal-files), [enrollment](specs/doxa-remote-v4.md#one-time-enrollment) and [access tests](specs/doxa-remote-v4.md#access-acceptance-tests) for the proposed rules.

### Decisions still open

- When someone adds a previously deleted book again, should Doxa offer to restore surviving shelf memberships? Old notes and positions must stay retired.

## 1.1 candidates

| Priority | Candidate | When it earns a place |
| --- | --- | --- |
| 1 | **A per-book transfer and reading-data status** in the existing details sheet | A reader can tell which device last saved a position, which edits are waiting, and what to do next after an offline conflict. Keep routine reading free of extra progress bars. |
| 2 | **Resumable catalog rebuilds** for large libraries | Measured rebuilds on real servers still keep readers waiting. Keep the last usable listing, reconnect to a bounded job and prove interruption recovery before enabling it. |
| 3 | **[Opt-in audiobook storage](specs/doxa-remote-v4.md#optional-audiobooks)** | Start with a single recording and a clear size estimate. Require verified resume after interruption and a separate, default-off choice. Defer multipart transfers until every part can be published and recovered as one recording. |

Systemd-backed grants remain an [open investigation](specs/doxa-remote-v4.md#unresolved--systemd-backed-ssh-grants). Leave new storage providers, a standalone server and experimental renderer changes on separate tracks.

## Deferred Kotlin refactoring

Once Cloud Library is working reliably, revisit these temporary [CI line limits](../gradle/root.gradle.kts).
Each new limit matches the file at `6b1d1526`. Keep the 1,500-line default for new files.
Move one responsibility at a time, cover it with tests and lower the limit after each extraction.
Consider the largest reader screens and `MainViewModel` first.

| File | Previous | Temporary | Candidate for extraction |
| --- | ---: | ---: | --- |
| `SharedMobileAudiobooksUi.kt` | 2,841 | 2,977 | Sleep timer dialog |
| `HtmlParser.kt` | 1,881 | 1,977 | Image layout |
| `Paginator.kt` | 2,399 | 2,440 | Table cell measurements |
| `FolderSyncWorker.kt` | 1,500 | 1,534 | Sidecar migration and merge rules |
| `SharedMobileEpubReader.kt` | 4,832 | 4,843 | Reader state snapshots |
| `AudiobooksUi.kt` | 1,865 | 1,875 | Audiobook list models and filtering |
| `CloudFolderSyncWorker.kt` | 4,505 | 4,515 | Metadata work scheduling |
| `TtsPlaybackManager.kt` | 3,272 | 3,281 | Retry and completion rules |
| `CssParser.kt` | 2,195 | 2,203 | CSS tokenization |
| `SharedMobilePdfReaderScreen.kt` | 7,097 | 7,104 | PDF reader state and actions |
| `ReaderExtrasModels.kt` | 1,698 | 1,704 | Auto-scroll settings |
| `TtsService.kt` | 1,817 | 1,821 | Audio data and errors |
| `MainViewModel.kt` | 10,608 | 10,611 | Reading position persistence |
| `PdfVerticalReader.kt` | 3,798 | 3,800 | Page visibility calculations |
