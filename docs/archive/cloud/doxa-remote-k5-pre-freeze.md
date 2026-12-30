# Before the schema 4 freeze

Follow-up to the [3.7 baseline](doxa-remote-k5-37.md). At measurement time the Android UI used v3. These measurements cover the internal cloud module and the Linux x86-64 helper. They do not measure phone performance.

## Cold SFTP

[Full counters](doxa-remote-k5-pre-freeze.csv) from [K5SftpTest](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/K5SftpTest.kt). Each row below uses one run against a disposable Apache SSHD loopback server in WSL. Alternate v3 and v4 first. Warm up at 33 books. Every generated book has one live generation and a small record. No personal profile history or pending work enters the shared catalog. Check every record digest, title and generation.

The two cold columns both start with a new owner session. Scan starts without a snapshot. Reconnect reads a verified, matching snapshot generated outside the timed interval. The warm column uses the first session again. Edited includes one shared title override on the original connection. All times exclude SSH setup, fixture creation and snapshot publication.

| Books | Scan (s) | Reconnect (s) | Scan → reconnect requests | Reconnect file bytes | Warm (ms) | Edited (ms) |
|---:|---:|---:|---:|---:|---:|---:|
| 100 | 1.32 | 0.21 | 767 → 65 | 56,196 | 98 | 310 |
| 1,000 | 8.46 | 0.23 | 6,183 → 113 | 557,497 | 149 | 370 |
| 5,000 | 40.52 | 0.33 | 30,255 → 317 | 2,793,497 | 111 | 650 |
| 20,000 | 159.62 | 0.73 | 120,523 → 913 | 11,208,498 | 128 | 1,810 |

All snapshot hits opened zero individual records. The snapshot still transfers and decodes the entire record set. Producing it writes a complete snapshot, then reads it back for verification during staging and publication. For bulk additions, defer this work to the last confirmed upload. Checking one existing metadata override can still enumerate object names. A verified snapshot cannot prove that bytes remain intact after an out-of-band change. Verify separately after a restore.

The CSV counts SFTP requests, replies and payloads. `us` measures elapsed microseconds. As in 3.7, `waves` models five dependent steps per 32-record group and charges everything else serially. `virtualMs` assumes 100 ms per step. This is a cost model. Pipelined snapshot reads in particular may overlap. These are not WAN timings.

The [owner isolation fixture](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerSftpScaleTest.kt) suppresses snapshot creation to exercise a real cold rebuild. A three-book personal store took 774 requests including owner history. The same store under withdrawal took 1,173. Within each mode the request trace was unchanged with zero, one and 101 other profiles, including a damaged shelf and an inaccessible foreign book directory. The snapshot path also checks the absence of personal reads.

## Annotation upload bodies

[Replay](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/K5HistoryTest.kt) 5,000 highlight creations on one book. Every writer observes the preceding commit. Multiple devices on SFTP model serialized handoff. Compare complete projected histories with v3 and reconstruct the final head and sealed arrays. Report serialized bytes, excluding reads, SSH headers, retries, filesystem allocation and interrupted staging. The whole-history control uses exact envelope and event lengths. The delta and owner columns use the actual encoders with a fixed-width digest for sizing the head. Retained counts only the final head and referenced chunks.

| Devices | Batch | Whole history | Gate delta | Owner SFTP | Sealed chunks | Retained |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 1 | 6,480,579,276 | 4,451,676 | 70,659,491 | 156 | 2,603,774 |
| 1 | 64 | 104,802,270 | 2,622,004 | 3,046,413 | 156 | 2,603,772 |
| 2 | 1 | 6,472,520,142 | 4,449,459 | 70,622,733 | 156 | 2,601,557 |
| 2 | 64 | 107,262,292 | 2,620,157 | 3,057,105 | 156 | 2,601,555 |
| 8 | 1 | 6,457,569,945 | 4,442,149 | 70,502,664 | 156 | 2,594,247 |
| 8 | 64 | 106,826,659 | 2,612,847 | 3,094,339 | 156 | 2,594,245 |

[GateTest](../../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/GateTest.kt) captures the request bodies from Kotlin into the optimized helper for 64 actual edits. It checks the resulting length and digest, stored head and every chunk against Kotlin.

| Batch | Writes | Whole-history control | Observed gate upload | Retained |
|---:|---:|---:|---:|---:|
| 1 | 64 | 1,093,736 | 56,612 | 33,459 |
| 64 | 1 | 33,310 | 33,310 | 33,458 |

Keep batching edits. With one complete submission there is no prior history to avoid sending. Repeated pushes on SFTP still rewrite the head and its growing reference list. Both modes validate the full logical history. This experiment establishes upload savings only. Expensive reads, full reconstruction without a valid snapshot and independent metadata checks remain reasons to prefer Cloud Librarian for large collections.

## Reproduction

Run the helper checks and build the frozen optimized x86-64 musl binary. Set `DOXA_GATE_BINARY` to the absolute path of that binary and `DOXA_K5_37=1` for `:cloud-library:test`. Use the [WSL build guide](../../BUILDING-WSL.md) on the shared host. All fixtures are disposable.
