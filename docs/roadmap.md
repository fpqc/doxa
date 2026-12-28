# Doxa roadmap

**Confirmed for 1.1 · [Cloud Library v4](specs/doxa-remote-v4.md).** Share a collection without sharing a reading position. An owner can keep using a personal library. A second reader can open the same book and see a different page, different notes and different shelves.

The 1.1 sequence below is a recommendation. The protocol document tracks design decisions. The [Android guide](cloud-library.md) describes what works today.

## Before 1.0

Release a dependable single-reader app on Android 15 and later. Local reading must work without an account, network connection or server. Keep v3 as the storage contract for this release.

| Order | Remaining release check | Evidence to keep |
| --- | --- | --- |
| 1 | Finish the reader and library polish pass on optimized Libre. Check rapid overview jumps, pagination under the slider, bookmark targets, large text, RTL, transfers, reconnects and switching libraries. | Reproduce reported failures on real books and repeat the gestures after fixes. Check that each jump ends on a complete, readable page. |
| 2 | Close the [v3 sign-in gap](specs/doxa-remote-v4.md#key-provisioning). Current setup can save an imported key for ordinary use. The release policy requires a generated restricted device key and separate authorization for full access. | Demonstrate setup, silent routine reconnect, cancellation of privileged actions, key loss and re-enrollment. Never promote an existing test import automatically. |
| 3 | Rehearse an in-place update and backup restore. Check books, positions, speech resume after process death, bookmarks, notes, shelves and preferences. Verify pending edits survive a disconnect. | Compare the restored library with a known fixture. Account for the [backup exclusions](../PRIVACY.md#credentials-and-backups-on-android). Confirm the original files still hash identically. |
| 4 | Freeze dependencies and repeat the [performance comparison](../benchmarks.md) on the signed optimized candidate. Include one large single-file book and a book with hundreds of small files. | Record cold import, pagination completion, warm reopen, peak memory and repeated overview swipes against the same reference. Repeat the held-scrub memory comparison with matched gestures. |
| 5 | Finish [F-Droid preparation](#f-droid-preparation) and freeze the candidate. | Retain the exact source revisions, signing choice, APK and helper digests, build log and test record. |
| 6 | **Last before submission**, run [I7 on a Raspberry Pi 4](specs/doxa-remote.md#one-time-acceptance-before-100) once on each OS width. | Record target detection, install, hash, stage, commit, byte-identical read and kill-during-commit recovery on 64-bit and 32-bit systems. Use disposable libraries. |

### F-Droid preparation

- Use **Libre**, package `io.github.fpqc.doxa.libre`. Check the package, minimum SDK, version and changelog against the built manifest. Replace inherited listing images with current Libre screens using books cleared for redistribution.
- Rehearse an unsigned Libre build from a clean source checkout using the [manual build check](../.github/workflows/android-libre-fdroid-check.yml). This check has no publishing step. Pin the matching Compose Content revision and build the Office bridge and all three helper binaries from source. Check native licenses, scanner findings, bundled digests and the actual ARM payload.
- Validate the build recipe in the F-Droid environment. Resolve signing and update compatibility before choosing a distribution path. If reproducible signing is required, compare independent builds of the whole APK. Matching helper binaries alone only establish helper reproducibility.
- Review the [submission guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/), [inclusion policy](https://f-droid.org/en/docs/Inclusion_Policy/) and [reproducible build requirements](https://f-droid.org/en/docs/Reproducible_Builds/). Finish the Pi check above and obtain explicit approval before submission.

## 1.1 · Cloud Library v4

**The release test.** Alex and Sam open the same EPUB. Alex stops at chapter 6 on a phone and continues on a tablet. Sam still sees chapter 2. Alex adds a note and files the book under Research. Sam sees neither change. Sam can hide the book without removing Alex’s copy. After Alex revokes Sam’s lost tablet, its queued edits cannot reach the library. Sam’s other authorized device still works. Revocation cannot erase files already downloaded to a device.

### Recommended order

1. **Upgrade one personal library safely.** Make the [v3 upgrade](specs/doxa-remote-v4.md#upgrade-from-v3) explicit. Verify a backup, exclude writers, stage a separate store and compare original hashes, generations, deleted books, metadata and reading history before cutover. If an old client can still write, stop. Interrupt each step and prove that only one store can accept writes. Keep opening v3 without an automatic conversion.
2. **Make a second device useful before adding a second reader.** Link another device to the same profile without copying an SSH private key. Give each device a recognizable name and independent revocation. Test a lost phone, an expired invitation, two offline edits to the same note and a reinstall. Show which library, profile and device an action affects.
3. **Separate reading data and add personal shelves.** Keep one shared catalog. Scope progress, notes, highlights, PDF ink, bookmarks, hidden books and shelves to a profile. A position update should leave ink and notes untouched. Test two readers of the same book and a deleted book added again. Prove a busy second profile adds no work to an owner-only SFTP rebuild.
4. **Open sharing in small steps.** Start with Guest browsing and downloads, with reading data kept on that device. Then enable Friend access with a private profile, followed by Manager access for maintaining the collection. Test access to known private paths, lost connections and revoked grants before enabling each role. Explain that the server administrator can still inspect unencrypted files.
5. **Rehearse recovery before release.** Remove the helper in a test library with pending writes. Restricted devices must pause and preserve their queues. Only the owner can explicitly take over through SFTP after exclusive handoff. Restore the helper, reconcile and check every device. A failed connection must never silently increase access.

See [roles](specs/doxa-remote-v4.md#roles-and-storage), [personal files](specs/doxa-remote-v4.md#personal-files), [enrollment](specs/doxa-remote-v4.md#one-time-enrollment) and [access tests](specs/doxa-remote-v4.md#access-acceptance-tests) for the proposed rules.

### Decisions still open

- When someone adds a previously deleted book again, should Doxa offer to restore surviving shelf memberships? Old notes and positions must stay retired.
- Can a Friend approve a second device for the same profile, or must the library administrator approve every device? What limits apply?

### Recommended extras if there is room

| Priority | Candidate | When it earns a place |
| --- | --- | --- |
| 1 | **A per-book transfer and reading-data status** in the existing details sheet | A reader can tell which device last saved a position, which edits are waiting, and what to do next after an offline conflict. Keep routine reading free of extra progress bars. |
| 2 | **Resumable catalog rebuilds** for large libraries | Measured rebuilds on real servers still keep readers waiting. Keep the last usable listing, reconnect to a bounded job and prove interruption recovery before enabling it. |
| 3 | **[Opt-in audiobook storage](specs/doxa-remote-v4.md#optional-audiobooks)** | Start with a single recording and a clear size estimate. Require verified resume after interruption and a separate, default-off choice. Defer multipart transfers until every part can be published and recovered as one recording. |

If scope tightens, cut these candidates first. Keep the work on private profiles, recovery and ordinary reading performance together. Leave new storage providers, a standalone server and experimental renderer changes on separate tracks.
