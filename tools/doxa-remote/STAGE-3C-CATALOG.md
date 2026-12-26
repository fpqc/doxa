# Shared catalog review checkpoint

This supersedes the discovery recommendation and hypothetical C measurements in [Stage 3c](STAGE-3C.md). See [the amended specification](../../docs/specs/doxa-remote.md#shared-catalog).

## Implemented

- Reuse a current device projection on a clean revision hit. Otherwise read the shared projection first. Rebuild from authoritative files via paged Shell discovery or direct SFTP on a miss. Rebuild catalog bypasses both caches. Verify library remains independent.
- Capture only committed remote records, retirement flags, effective metadata and visibility. Check the library, clean counter, manifest, ordering, schema and checksums. Keep reading streams and cover bytes separate. The Android client requests covers for visible rows.
- Atomically replace current where supported. For SFTP without POSIX replacement keep at most two published slots and change the inactive slot. Older metadata can remain in an inactive slot or interrupted staging files. No historical archive or automatic cleanup. A failed or read-only publication leaves the accepted device projection usable.
- Verify live record identity on transfers and deletion planning. Known single-writer mutations can advance the projection through confirmed revisions. Coalesce publication within an operation. No background worker or timestamp-based shortcut.

## Disposable checks in Ubuntu-Calibre

The monitored helper runner exercised crash and signal tests, forced-command OpenSSH, catalog replacement, replay, stale publication rejection and two reproducible clean builds of each musl target. The Libre packaging task verified the updated pins.

The cloud suite exercised read-only access, corruption, revision regression, interrupted replacement on both server types, slot rotation and acknowledgement loss. The additional Linux task `:cloud-library:checkCatalogInterop` used the packaged x86-64 helper over local stdin/stdout and SFTP over loopback SSHD on the same disposable library. It read the SFTP catalog with the helper, corrupted the published slots, rebuilt through Shell and consumed the replacement through SFTP. This was not an end-to-end Android SSH session.

All 24 cloud tests, 1,902 Libre Debug app tests and 3,318 shared Android host tests passed without skips. The additional interop task reruns one cloud test with the actual helper. The final incremental Gradle run took 6m 33s on ext4 with 76 of 83 tasks up to date. App Kotlin compilation took 20.1s and the app test task took 302.1s.

## K5 discovery sample

`:cloud-library:measureV3` runs actual Kotlin discovery against a memory-backed Host. Calls count high-level operations, with one virtual charge per 128 directory names. C uses a clean snapshot with no sidecars in the scale fixture. Times below are measured local JVM times, excluding network latency. Rebuild includes publication. These rows exclude artwork, book bytes and reader-state transfer.

| Books | A cold calls | C hit calls | Device hit calls | C bytes | C read ms | Rebuild and publish ms |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 2,431 | 23 | 1 | 55,790 | 12 | 32 |
| 1,000 | 24,129 | 23 | 1 | 557,091 | 31 | 73 |
| 5,000 | 120,577 | 23 | 1 | 2,793,091 | 145 | 264 |
| 20,000 | 482,215 | 23 | 1 | 11,208,092 | 1,054 | 1,505 |

A hit includes one directory listing, two file reads and twenty stat calls in this fixture. The earlier virtual 100 ms model charges 2.3 seconds for 23 operations. This is not a wire-time measurement. Deeper roots, a second-slot lookup, slow links and actual packetization change the cost. The projection itself still grows with the number and size of records. A missing cache with no trustworthy baseline still requires the expensive traversal.

## Deferred

After the spec, evaluate targeted repair from validated intents and receipts, with timestamps only for ordering. Evaluate durable asynchronous helper work before 1.0. The full network latency matrix, Pixel acceptance and Stage 4 remain separate. Stop before 3d.
