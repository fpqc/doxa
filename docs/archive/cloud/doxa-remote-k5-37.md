# Cloud 3.7 · Schema 4 against the v3 baseline

**Historical baseline.** See the [follow-up measurements](doxa-remote-k5-pre-freeze.md) for the record snapshot, bounded scan and notes changes before schema acceptance.

This checkpoint compares the [cloud module](../../../modules/cloud-library) and the [Cloud Librarian](../../../tools/doxa-remote) before the [4.0 decision](doxa-remote-v4.md#from-v3-to-v4). At measurement time the Android app used v3. All stores, device identities, credentials and book contents were disposable. No phone, production library or WAN was involved.

## Shell

The old Kotlin gate path requested another helper process for every cursor, which rebuilt the sorted inventory for each page. Both clients now use one bounded record stream. The forced launcher and grant remain in effect. The client checks the request identity, revision on every frame, cursor order, size and count limits, the final frame, EOF and a second clean revision. The [process regression](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/GateTest.kt) checks a multi-page inventory in three commands and rejects a wrong token or a truncated final frame before handing rows to the caller.

The [paired control](../../../tools/doxa-remote/k5_gate.py) uses the same optimized x86_64 musl binary for both protocols on WSL ext4. Cold means no previous projection. OS page caches were uncontrolled. Each scan includes two stat processes, local process startup, framing and comparison with every expected record. Schema 4 uses the active Owner grant. Figures are medians of three runs with alternating order, except the single publication per store. Times are milliseconds. Each pair reads **v3 / v4**.

| Starting books | Cold | Scan frames | Framed scan bytes | Token only | Publish one | Full scan after addition |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 20.1 / 22.4 | 2 / 2 | 63,180 / 65,180 | 1.1 / 1.2 | 38.1 / 38.1 | 23.8 / 22.9 |
| 1,000 | 133.8 / 146.5 | 11 / 11 | 632,466 / 652,466 | 1.9 / 2.3 | 54.5 / 59.1 | 120.5 / 162.1 |
| 5,000 | 520.4 / 482.2 | 53 / 55 | 3,171,134 / 3,271,642 | 0.7 / 1.0 | 56.8 / 35.3 | 488.0 / 539.8 |
| 20,000 | 2,573.7 / 2,367.3 | 213 / 220 | 12,721,774 / 13,123,552 | 1.5 / 1.0 | 51.1 / 51.2 | 2,596.2 / 2,661.9 |

The extra `hasMetadata` flag costs 20 bytes per book plus any extra frame overhead. The [retained v3 control](doxa-remote-flat-k5.md#packaged-streaming-helper) matches all four v3 frame counts and byte totals. The timing differences change sign. There is no consistent speed advantage in this sample.

At a modeled 100 ms per sequential command, add 300 ms for stat, stream and stat regardless of frame count. The two-stage upload and commit also cost three commands, excluding client discovery. A single stat costs 100 ms and only checks the bundle revision. It cannot detect independent metadata changes. This model omits SSH setup, bandwidth and flow control. The probe measures a tiny synthetic upload and the shared inventory, excluding cover downloads, reading data and UI latency.

## SFTP

[The loopback test](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/K5SftpTest.kt) runs JSch against a pinned Apache SSHD server on WSL ext4. Seed identical immutable records and short payloads on both sides, without a shared catalog, receipts, covers or tombstones. Start with 33 books to cross a batch boundary. Alternate schema order by size. The timer starts after connection and ends when the projected inventory returns. Check every record digest, visible title, generation, revision and diagnostic outside that interval. An edited refresh follows one confirmed title change outside the timer. It advances the v3 token and leaves the v4 bundle revision unchanged.

The [trace](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/MeasuredSftp.kt) counts both SFTP channels, length prefixes and file DATA payloads. It excludes SSH and TCP overhead. The [measurement table](doxa-remote-k5-37.csv) includes every comparison size, sent and received bytes, record opens, directory listings, READDIR including EOF and the 100 ms sensitivity model. For N short records read by the batch channel, replace 6N requests with five sequential waves per group of up to 32. Charge one wave for each remaining request. Multiply waves by 100 ms. This is a model, independent of measured loopback time and without a bandwidth limit. The SSHD fixture is much slower than the earlier OpenSSH control. Compare schemas within each fixture.

**Session refresh.** V4 originally repeated a full scan even for an unchanged catalog. [The owner SFTP provider](../../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/SftpProvider.kt) now holds the last complete record inventory for that session only. A warm refresh verifies the binding and revision, enumerates the shared metadata filenames, then reads relevant metadata before the final revision check. It never reuses visibility or skips a changed metadata body on the basis of a clean token. A new connection, explicit rebuild, changed token or unmatched sidecar requires another scan. A dirty or regressed token blocks reuse. A warm hit cannot establish file integrity after an out-of-band restore. Rebuild and verify separately.

| Books | Cold v3 / v4 (s) | v4 unchanged requests before → after | v4 unchanged (ms) before → after | One title edit v3 / v4 (ms) |
|---:|---:|---:|---:|---:|
| 100 | 1.21 / 1.24 | 722 → 52 | 1,268 → 107 | 409 / 379 |
| 1,000 | 8.64 / 8.80 | 6,299 → 52 | 8,983 → 119 | 582 / 410 |
| 5,000 | 42.20 / 41.87 | 31,107 → 52 | 42,749 → 127 | 1,548 / 720 |
| 20,000 | 166.99 / 166.99 | 124,066 → 52 | 168,508 → 131 | 4,760 / 1,850 |

Single observations. Cold and title-edit pairs use the second run. Unchanged v3 returned the device projection after one stat. All four unchanged v4 cases read zero records and 406 file bytes, with no metadata overrides in the fixture. This bounds network work for this case only. Rebuilding in-memory views still scales with book count. With one edit, each schema opened one record. In v4 the live-generation check still lists object names, receiving 5,956,527 total SFTP bytes at 20,000 books. More overrides need separate measurements.

In the 100 ms model the unchanged v4 case costs 5.2 seconds versus 0.1 seconds for v3. At 1,000 books, cold v4 costs 46.0 modeled seconds and one edit costs 14.5. Preserve the [personal SFTP operating guidance](doxa-remote.md#sftp-only-operating-range). Before freezing, consider batching repeated store validation and measuring a shared-only cache that cannot contain personal state. Never relax the authority checks to hit a time target.

## Owner access as other profiles grow

[The isolation test](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerSftpScaleTest.kt) opens a fresh pinned SFTP session for each cold rebuild. Each store has three 32,768-byte books and one shared title override. The owner and every other profile have three positions, a note, visibility and a shelf with one membership. Repeat with 0, 1 and 101 additional profiles. Repeat 101 with a truncated foreign shelf and a foreign books directory the server refuses to resolve. A positive control verifies the denial.

| Connection | Requests | OPENDIR / READDIR | Sent bytes | Received bytes | File bytes read |
|---|---:|---:|---:|---:|---:|
| Personal | 730 | 30 / 60 | 30,229 | 71,989 | 13,535 |
| Owner after withdrawal | 1,094 | 51 / 102 | 42,454 | 107,897 | 29,255 |

Within each mode all four runs matched exactly on ordered request types, observed paths, frame sizes, shared projection and owner data. No listing of the profiles parent, foreign access or personal book reads during the shared scan. The withdrawal fixture used the real gate and translated the same temporary root to SSHD’s virtual `/books`. The additional handoff checks cost work even with zero other readers. Independence from other profiles does not imply that restoring owner data is cheap.

## Reading and annotation workloads

[Reading tests](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/K5ReadingTest.kt) rotate 5,000 movements on one book across devices. The slots must agree exactly, including the latest position, and an unchanged exit produces no edit. Bytes below are serialized file bodies. In v3 the changing device replaces its slot. In v4 the file holds the profile’s latest slot for each device.

| Devices | v3 written | v4 written | v3 retained | v4 retained |
|---:|---:|---:|---:|---:|
| 1 | 1,662,783 | 3,541,676 | 333 | 709 |
| 2 | 1,661,676 | 5,206,911 | 666 | 1,043 |
| 8 | 1,658,026 | 15,168,777 | 2,656 | 3,039 |

In the two-device mixed session the phone saves a highlight and progress. The tablet adds a bookmark, moves and hides the book. A no-movement save adds zero writes. V3 stores 3,115 bytes. V4 sends 4,834 bytes in five replacements and retains 3,252 bytes. Adding one shelf with a membership costs another 826 bytes. Both clients converge and the common reading projection matches v3.

The [history comparison](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/K5HistoryTest.kt) replays the same 5,000 small highlight creations for a single book. The full projections, including every item, must match. V3 counts all batch and seal bodies. V4 retains one notes envelope per profile and generation. Neither count includes transaction evidence, filesystem allocation or transfers in the other direction.

| Devices | Push batch | v3 files | v3 body bytes | v4 writes | v4 final bytes | v4 cumulative upload, modeled |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 1 | 5,009 | 8,233,189 | 5,000 | 2,593,155 | 6,480,579,276 |
| 1 | 64 | 88 | 5,850,405 | 79 | 2,593,153 | 104,802,270 |
| 2 | 1 | 5,008 | 7,884,478 | 5,000 | 2,590,938 | 6,472,520,142 |
| 2 | 64 | 88 | 5,535,612 | 80 | 2,590,936 | 107,262,292 |
| 8 | 1 | 5,008 | 7,673,136 | 5,000 | 2,583,628 | 6,457,569,945 |
| 8 | 64 | 88 | 5,518,936 | 80 | 2,583,626 | 106,826,659 |

The second run took 676–1,149 ms to decode and replay v3 history and 1,019–1,419 ms to decode, validate and project v4 history. These are local JVM observations. They include neither network transfers nor app rendering. The v3 byte totals for one device match the [earlier annotation controls](checkpoints/STAGE-3C.md).

**Why the large number?** A save in [ProfileSync](../../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileSync.kt) queues a local edit. A sync reads the remote file, combines pending edits and replaces the entire notes file only if changed. In the single-edit stress case a highlight added first travels 5,000 times and a highlight added last travels once. Count the actual canonical bytes of each fact, separators and envelope for each revision, including the changing revision width. Validate the calculation against encoded checkpoints and the final file. This counts only replacement bodies. The benchmark did not upload 6.48 GB. It excludes previous-value reads, validation downloads, SSH overhead, retries and contention.

With all 5,000 queued before a single sync, the upload would be about 2.59 MB. With edits spread across books, each book has its own much shorter history. Progress, shelves, visibility and ink have separate files. Keep exit and explicit refresh batching. A per-highlight remote flush would be costly on heavily annotated books.

As an independent check, [the gate process test](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/GateTest.kt) counts each actual `replace` command body sent through the production Kotlin client to a fresh helper process. For 64 highlights and 64 syncs the total was 1,093,736 bytes with 33,311 bytes retained. One sync sent 33,310 bytes for all 64 highlights. The one-byte final difference is the revision number. Every transmitted length matched the model. No transport compression or SSH framing is involved.

## Reproducing the comparison

Build the frozen `x86_64-unknown-linux-musl` release of `tools/doxa-remote` from this tree. The paired helper run used SHA-256 `c5e499b53de8367e59a16fd2658207dbf662f6b03f5906650541813332d5e7ed`. Run on Linux with disposable local storage. On the shared host use the [WSL build guide](../../BUILDING-WSL.md) and pass both variables through WSLENV to the monitored cloud test task.

1. Run `python3 -B -u tools/doxa-remote/k5_gate.py /absolute/path/to/doxa-remote --repeats 3`.
2. Set `DOXA_GATE_BINARY` to that absolute executable path and `DOXA_K5_37=1`. Run `:cloud-library:test` on JDK 21. Capture the K5 and owner lines from JUnit XML in `modules/cloud-library/build/test-results/test/`. Check for skipped tests. Without the flag the small cases run. Without the helper the cross-language fixtures skip.
3. Compare the `baseline` SFTP rows from `6cd2516b` with `refresh` from `35d1a64b`. Column `us` is microseconds, `tx` and `rx` include SFTP framing, `payload` is received DATA bytes and `virtualMs` is the model. The 33-book warm-up is excluded.

The [earlier shared catalog C experiment](checkpoints/STAGE-3C-CATALOG.md) measured 23 high-level operations for a v3 cache hit across all sizes. Those memory-host calls do not correspond to individual SFTP packets. A v3 snapshot includes private visibility and cannot serve schema 4. This checkpoint compares full reconstruction and session refresh, without enabling a shared snapshot or changing any file format. The Android integration and sign-off remain separate.
