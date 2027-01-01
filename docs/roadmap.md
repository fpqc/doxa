# Doxa roadmap

**Confirmed for 1.0 · [Cloud Library v4](specs/doxa-remote-v4.md).** Share a collection without sharing a reading position. An owner can keep using a personal library. A second reader can open the same book and see a different page, different notes and different shelves.

Personal SFTP and Cloud Librarian share the owner profile. [Link another device](guides/ssh-access.md#how-to-enroll-another-device) to keep one reading history, or invite a separate reader. Repeat the two-phone enrollment checks on the signed candidate.

## Before 1.0

Release a dependable reader on Android 15 and later. Local reading must work without an account, network connection or server. Complete the [cloud checkpoints](#cloud-library-checkpoints) before freezing the candidate.

| Order | Remaining release check | Evidence to keep |
| --- | --- | --- |
| 1 | Finish the reader and library polish pass on optimized Libre. Check rapid overview jumps, pagination under the slider, bookmark targets, large text, RTL, transfers, reconnects and switching libraries. | Reproduce reported failures on real books and repeat the gestures after fixes. Check that each jump ends on a complete, readable page. |
| 2 | Repeat the credential provisioning tests on v4. The v3 secure-lock PIN and key replacement drills passed on Pixel 8 Pro. | Repeat the drills if authentication changes. Expiry uses a test clock and key loss uses a disposable alias. Never promote an existing test import automatically. |
| 3 | Rehearse an in-place update and backup restore. Check books, positions, speech resume after process death, bookmarks, notes, shelves and preferences. Verify pending edits survive a disconnect. | Compare the restored library with a known fixture. Account for the [backup exclusions](PRIVACY.md#credentials-and-backups-on-android). Confirm the original files still hash identically. |
| 4 | Close [standalone Cloud Librarian entry points](specs/doxa-remote-v3-retirement.md) and require a grant for device storage (R1–R2). | Reproduce all three targets, rehearse the previous-build handoff and verify the packaged command surface (V1–V2). |
| 5 | Freeze dependencies and repeat the [performance measurements](guides/reader-performance.md) on the signed optimized candidate. Include one large single-file book and a book with hundreds of small files. | Record cold import, pagination completion, warm reopen, peak memory and repeated overview swipes against the same reference. Repeat the held-scrub memory comparison with matched gestures. |
| 6 | Finish [F-Droid preparation](#f-droid-preparation) and freeze the candidate. | Retain the exact source revisions, signing choice, APK and helper digests, build log and test record. |
| 7 | Physical Raspberry Pi 4 testing was waived for 1.0.0. | The [helper checks](specs/doxa-remote-v3-retirement.md) include ARM emulation. Neither 32-bit nor 64-bit Raspberry Pi OS was tested on hardware. |

### Release order

[Doxa 1.0.0](https://github.com/fpqc/doxa/releases/tag/v1.0.0) shipped with version code **80**, following RC1 (77), RC2 (78) and the internal RC3 (79). Keep the Libre package and signing identity unchanged for in-place upgrades. The `-libre` suffix belongs to the Android build label only.

### F-Droid preparation

- Use **Libre**, package `io.github.fpqc.doxa.libre`. Check the package, minimum SDK, version and changelog against the built manifest. Verify the listing screenshots show only original sample books and current Libre controls.
- Rehearse an unsigned Libre build from a clean source checkout using the [manual build check](../.github/workflows/android-libre-fdroid-check.yml). This check has no publishing step. Pin the matching Compose Content revision and build the Office bridge and all three helper binaries from source. Check native licenses, scanner findings, bundled digests and the actual ARM payload.
- Keep the [GitHub signing identity on F-Droid](reference/fdroid.md). Verify the complete APK by copying the upstream signature onto an independent rebuild. Test updates in both directions without uninstalling.
- Review the [submission guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/), [inclusion policy](https://f-droid.org/en/docs/Inclusion_Policy/) and [reproducible build requirements](https://f-droid.org/en/docs/Reproducible_Builds/). Obtain explicit approval before submission.

## Cloud Library checkpoints

**The release test.** Alex and Sam open the same EPUB. Alex stops at chapter 6 on a phone and continues on a tablet. Sam still sees chapter 2. Alex adds a note and files the book under Research. Sam sees neither change. Sam can hide the book without removing Alex’s copy. After Alex revokes Sam’s lost tablet, its queued edits cannot reach the library. Sam’s other authorized device still works. Revocation cannot erase files already downloaded to a device.

Use the [Cloud Library v4 contract](specs/doxa-remote-v4.md) for scope and recovery rules. Test ordinary invitations with one scan, full Owner enrollment with both scans, access changes on a connected phone and recovery from interrupted publication. Compare cold catalog reads and annotation uploads with a realistic personal library. Rehearse a handoff back to personal SFTP on a disposable library.

**Shelf check.** File a cloud-only book on two shelves. Remove its download and reconnect to the same library and profile. Both memberships should survive. Permanently delete it and add the same bytes again. The new book must start without old shelf links, notes or positions.

## 1.0.1 · Cloud Library cleanup

The [retirement plan](specs/doxa-remote-v3-retirement.md) is implemented through R5 and K11.
The helper and app use the profile protocol. Personal SFTP and withdrawn Owner access remain available.
Before release, verify the signed upgrade and packaged command surface. No server data conversion is needed.

## 1.1 candidates

| Priority | Candidate | When it earns a place |
| --- | --- | --- |
| 1 | **A per-book transfer and reading-data status** in the existing details sheet | A reader can tell which device last saved a position, which edits are waiting, and what to do next after an offline conflict. Keep routine reading free of extra progress bars. |
| 2 | **Resumable catalog rebuilds** for large libraries | Measured rebuilds on real servers still keep readers waiting. Keep the last usable listing, reconnect to a bounded job and prove interruption recovery before enabling it. |
| 3 | **Opt-in audiobook storage** | Start with a single recording and a clear size estimate. Require verified resume after interruption and a separate, default-off choice. Defer multipart transfers until every part can be published and recovered as one recording. |

Leave new storage providers, a standalone server and experimental renderer changes on separate tracks.

**DRAW · Contents drawer polish.** The EPUB side panel feels visually heavy on a phone. Compare it with Quick Settings on a real book with long chapter titles. Check tab height, heading weight, padding and how easily the current chapter stands out before deciding what to change. Preserve readable touch targets and access to bookmarks, notes and images.

**Open reader decision.** Should portrait phones always show one page? For now Auto shows one page in portrait and two in landscape. A manual Two pages choice still works in portrait. Continuous scrolling is a separate reading mode.

### RUBY · Japanese Read Aloud proposal

For Japanese passages, prefer the publisher’s reading by default, even in a book marked as another language. Offer **Base text only** and **Read both** with a short pause. Show this control directly in Read Aloud when the app locale is Japanese and under Advanced otherwise. The menu location does not change the reading policy. Keep the display setting independent. Respect explicit pronunciation overrides. Never infer a book-wide replacement from one occurrence.

Speak the reading once and highlight the corresponding base text. Keep search, selection, bookmarks and resume positions on the original text. Test single characters, whole words, adjacent readings, hidden or empty readings, fallback parentheses and a restart inside a word. Check both Android speech and downloaded voices. Ask Japanese readers who use speech to try a passage with names and a passage where the annotation adds a second meaning.

[MyBook V in the Japanese accessible reading comparison](https://www.naiiv.net/zensijokyo/wp-content/uploads/2022/05/densi-shoseki-1014.pdf#page=64) prioritizes ruby. [Japan DAISY](https://www.japandaisy.org/151) explains why reading both by default can impede comprehension and why some readers still need both.

### PageLab · between 1.0 and 1.1

Build a small benchmark around Doxa’s production parser and paginator so we can try layout changes without rebuilding the whole app. Start with the Chapter V footnote in *War and Peace*. Foreground and background parsing must produce the same page break at 1.1× text size.

- Run focused Kotlin tests for parsing, styling and split decisions. Use Android for exact font measurements and page breaks.
- Replay a full book and time parsing, layout and cache writes separately. Measure time to a readable viewport independently of time to the final count. Keep the previous spine item and the current reading location first.
- Compare text coverage, page boundaries and overflow before accepting a speedup. Confirm it in a [signed reader benchmark](guides/reader-performance.md).

The Pixel 8 Pro reference at `7f25d63f` was **9.848 seconds** for cold pagination of 2,210 pages at the original font size (median of three runs, excluding import). Warm reopen took 162 ms.

## Provider isolation

Keep any future Google Drive integration in an optional module. That module owns sign-in, tokens, SDK calls, retries and background jobs. Map provider records to local library data at the boundary. Opening a local book or browsing a shelf must work offline without initializing any provider.

## Reader boundaries

Keep Android screens, gestures, rendering, storage and system services in Android modules. Keep navigation rules, reading positions and annotation decisions in portable Kotlin. Pass values into concrete functions and test the results without constructing a screen. Use interfaces for interchangeable services. Check optimized bytecode and measure hot paths on a device before making performance claims.

The desktop and iOS targets were retired after `5a5a3011`. A future port can reuse the core and build its own interface.

## Deferred Kotlin refactoring

Once Cloud Library is working reliably, revisit these temporary [CI line limits](../gradle/root.gradle.kts).
The initial limits came from `6b1d1526`. Keep the 1,500-line default for new files.
Move one responsibility at a time, cover it with tests and lower the limit after each extraction.
Consider the largest reader screens and `MainViewModel` first.

| File | Previous | Temporary | Candidate for extraction |
| --- | ---: | ---: | --- |
| `SharedMobileAudiobooksUi.kt` | 2,841 | 2,977 | Sleep timer dialog |
| `HtmlParser.kt` | 1,881 | 1,977 | Image layout |
| `Paginator.kt` | 2,399 | 2,440 | Table cell measurements |
| `AudiobooksUi.kt` | 1,865 | 1,875 | Audiobook list models and filtering |
| `TtsPlaybackManager.kt` | 3,272 | 3,281 | Retry and completion rules |
| `CssParser.kt` | 2,195 | 2,203 | CSS tokenization |
| `ReaderExtrasModels.kt` | 1,698 | 1,704 | Auto-scroll settings |
| `MainViewModel.kt` | 10,608 | 5,180 | Library preferences, appearance and content search extracted. Trace external-file prompts next. |
| `PdfVerticalReader.kt` | 3,798 | 3,770 | Page visibility calculations |

### MVMD · MainViewModel extraction order

1. **MVMD-01** Open, restore, recovery and tab switches share the Android full-content opener. Metadata scans stay separate. Keep regression tests for late completion, retry and close.
2. **MVMD-02** Library landing preferences are separate from shelf projection. Preserve manual shelf membership for cloud-only books.
3. **MVMD-03 and MVMD-04** Appearance preferences and content search now live outside the view model. Metadata edits capture original values on IO. Trace the external-file save prompt from request to response before changing close behavior. Leave split-pane navigation until those boundaries hold.
