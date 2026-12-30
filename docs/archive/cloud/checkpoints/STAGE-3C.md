# Doxa Remote Stage 3c review

The Libre Android client uses the v3 provider and one transfer queue. The earlier implementation remains for Stage 3d. No shared remote catalog, heads file, concurrent SFTP writer policy or automatic cleanup has been adopted.

## Client changes

- Attach, reconnect, browse cached records, pull for inventory changes, open a remote row or download without opening it. Transfers are serialized. The app retains the operation identity before commit and checks publication status on retry. Shell verifies with a remote hash. SFTP read-back can wait for Wi-Fi or explicit confirmation. An ordinary eviction checks local and remote bytes again.
- Library details expose verification and local rebuild. The book menu includes hidden state, reading-data refresh, metadata recovery for supported extractors, verification and original export. Read-only connections get a local removal and hide option. Permanent removal checks the current scope, including its digest, after confirmation. Unprovable or ambiguous operations stop.
- Keep reading state by library, digest and generation. Preserve exact pending rows and validated segments together in a local atomic file. Save positions separately. Compare the original local locator again before accepting an incoming position. Note conflicts have version tabs and explicit resolution actions. A cached verification is checked against local bytes on process restart.
- The metadata editor now saves overrides. Android, desktop and iOS callers bypass in-place metadata writers. The removal of those writers remains out of scope. A local edit, cloud event or new metadata extraction does not require a format writer.
- Search additional libraries is opt-in per query. Reuse configured OPDS sources, enforce HTTPS and scope Basic authorization to the configured origin. Report per-source failures inline. Acquisitions become local files. No writes go to these search sources.

## Verification

All 22 cloud-library, 1,902 Libre Debug app and 3,318 shared Android host tests passed with zero skips. The final monitored run took 7m 04s, including 17.053s of incremental app Kotlin compilation and 244.437s of app tests. The shared suite had already passed and was up to date on that run. These timings do not compare equivalent Windows and Linux builds.

The monitored Ubuntu-Calibre builds used one Gradle worker and in-process Kotlin on ext4. The helper checks exercised disposable stores, crash barriers, forced-command OpenSSH and two clean builds for each of x86-64, aarch64 and ARMv7 musl. The app packaging task verifies the pinned outputs. No real library was used.

The Android Room test uses opaque fixture bytes for every Android readable type. It checks local changes, write denial, dropped append acknowledgements, event replay, recovery metadata priority, Restore, exported bytes and the original digest. The two provider modes in that test use an in-memory protocol peer. The separate loopback SSHD integration exercises SFTP. Other tests cover the segment seal boundary, a suspect checkpoint, stale revisions, queue restart, cached rows, hidden state, HTTP authorization and redirects. They do not certify the full UI or every remote failure boundary.

## K5 preliminary evidence

Run `:cloud-library:measureV3` separately from routine tests. This uses no credentials or network. The SFTP path exercises the provider with a memory-backed Host. The Shell path exercises Kotlin inventory against generated command replies with a 60,000-byte page budget. A virtual clock charges 100 ms per Host operation or Shell command, counting directory pages at 128 names. These are sensitivity estimates. No measured wall-clock network latency, SSH packet counts, real helper disk traversal, throughput or Android frame timing can be inferred. The local milliseconds include checks and JVM work, so compare counts first.

| Books | SFTP cold calls | SFTP unchanged calls | Shell inline pages | Shell inline record reads | Modeled inline discovery |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 100 | 2,431 | 1 | 2 | 0 | 0.4 s |
| 1,000 | 24,129 | 1 | 11 | 0 | 1.3 s |
| 5,000 | 120,577 | 1 | 54 | 0 | 5.6 s |
| 20,000 | 482,215 | 1 | 213 | 0 | 21.5 s |

The largest direct Shell fixture needed 20,000 record reads plus listing. For SFTP, unchanged refresh is cheap but changed revisions still cause a substantial full traversal. In this fixture a catalog or reading change only advances the revision to isolate invalidation cost. The result does not include the subsequent sidecar transfer. C measures a hypothetical serialized inventory, including duplicate bytes for two generations. The residual title count is the amount potentially retained by an old snapshot, not a post-deletion filesystem measurement.

For 5,000 synthetic highlights from one device, batching up to 64 rows cut retained envelopes from 5,009 to 88 and bytes from 8,233,189 to 5,850,405. Full replay matched the facts. Five thousand position changes retained one current slot per device, 333 bytes for one device. This excludes staging, receipts and filesystem allocation.

### Fixture output

```text
K5 100 SFTP-A cold calls=2431 listPages=205 reads=101 bytes=45388 ms=43 virtualMs=243100
K5 100 SFTP-A unchanged calls=1 listPages=0 reads=0 bytes=0 ms=0 virtualMs=100
K5 100 SFTP-A catalog calls=2431 listPages=205 reads=101 bytes=45388 ms=25 virtualMs=243100
K5 100 SFTP-A reading calls=2431 listPages=205 reads=101 bytes=45388 ms=22 virtualMs=243100
K5 100 Shell inline=true pages=2 reads=0 bytes=63184 ms=21 virtualColdMs=400
K5 100 Shell inline=false pages=1 reads=100 bytes=77479 ms=40 virtualColdMs=10300
K5 100 C hypothetical whole cache bytes=79124 writeMs=46 roundTripMs=72 retainedAfterTwo=158248 residualTitles=100
K5 1000 SFTP-A cold calls=24129 listPages=2019 reads=1008 bytes=455644 ms=145 virtualMs=2412900
K5 1000 SFTP-A unchanged calls=1 listPages=0 reads=0 bytes=0 ms=2 virtualMs=100
K5 1000 SFTP-A catalog calls=24129 listPages=2019 reads=1008 bytes=455644 ms=97 virtualMs=2412900
K5 1000 SFTP-A reading calls=24129 listPages=2019 reads=1008 bytes=455644 ms=77 virtualMs=2412900
K5 1000 Shell inline=true pages=11 reads=0 bytes=631138 ms=58 virtualColdMs=1300
K5 1000 Shell inline=false pages=8 reads=1000 bytes=774821 ms=143 virtualColdMs=101000
K5 1000 C hypothetical whole cache bytes=791924 writeMs=21 roundTripMs=85 retainedAfterTwo=1583848 residualTitles=1000
K5 5000 SFTP-A cold calls=120577 listPages=10083 reads=5040 bytes=2287100 ms=254 virtualMs=12057700
K5 5000 SFTP-A unchanged calls=1 listPages=0 reads=0 bytes=0 ms=10 virtualMs=100
K5 5000 SFTP-A catalog calls=120577 listPages=10083 reads=5040 bytes=2287100 ms=245 virtualMs=12057700
K5 5000 SFTP-A reading calls=120577 listPages=10083 reads=5040 bytes=2287100 ms=199 virtualMs=12057700
K5 5000 Shell inline=true pages=54 reads=0 bytes=3163739 ms=208 virtualColdMs=5600
K5 5000 Shell inline=false pages=40 reads=5000 bytes=3882245 ms=275 virtualColdMs=504200
K5 5000 C hypothetical whole cache bytes=3967924 writeMs=37 roundTripMs=193 retainedAfterTwo=7935848 residualTitles=5000
K5 20000 SFTP-A cold calls=482215 listPages=40317 reads=20157 bytes=9184736 ms=831 virtualMs=48221500
K5 20000 SFTP-A unchanged calls=1 listPages=0 reads=0 bytes=0 ms=33 virtualMs=100
K5 20000 SFTP-A catalog calls=482215 listPages=40317 reads=20157 bytes=9184736 ms=763 virtualMs=48221500
K5 20000 SFTP-A reading calls=482215 listPages=40317 reads=20157 bytes=9184736 ms=724 virtualMs=48221500
K5 20000 Shell inline=true pages=213 reads=0 bytes=12690858 ms=760 virtualColdMs=21500
K5 20000 Shell inline=false pages=157 reads=20000 bytes=15564842 ms=1134 virtualColdMs=2015900
K5 20000 C hypothetical whole cache bytes=15907924 writeMs=326 roundTripMs=1497 retainedAfterTwo=31815848 residualTitles=20000
K5 positions devices=1 bytes=1662783 retained=333 ms=82
K5 annotations devices=1 batch=1 files=5009 bytes=8233189 eventBytes=3017783 buildMs=1267 replayAndCheckMs=897
K5 annotations devices=1 batch=64 files=88 bytes=5850405 eventBytes=3017783 buildMs=1036 replayAndCheckMs=729
K5 positions devices=2 bytes=1661676 retained=666 ms=85
K5 annotations devices=2 batch=1 files=5008 bytes=7884478 eventBytes=3015566 buildMs=1161 replayAndCheckMs=890
K5 annotations devices=2 batch=64 files=88 bytes=5535612 eventBytes=3015566 buildMs=1004 replayAndCheckMs=687
K5 positions devices=8 bytes=1658026 retained=2656 ms=78
K5 annotations devices=8 batch=1 files=5008 bytes=7673136 eventBytes=3008256 buildMs=1164 replayAndCheckMs=921
K5 annotations devices=8 batch=64 files=88 bytes=5518936 eventBytes=3008256 buildMs=1296 replayAndCheckMs=907
```

## Outstanding acceptance work

Keep K5 open for handler review. Measure actual transports with injected latency, mixed workloads, interruptions, device discovery, the first usable view and the full stale or missing shared-cache comparison before selecting a discovery accelerator. A 100 ms virtual charge alone cannot justify a cache retention policy.

The Pixel flow, live OPDS products, desktop and Apple builds and Stage 4 cross-device restore and destructive tests were not run. The SFTP path assumes one writer. Unproven damage and retirement fail closed. The Android client withholds generations with a missing record. It does not yet reconstruct membership from operation receipts or offer a fresh-generation Add again flow. It does support metadata recovery for a known record with local EPUB, MOBI, FB2 or PDF content. Full key and device recovery, including an unresolved odd token for non-publication operations, remains unproven. Offline edits and retries use local persistence, not a continuously running background service. Test app termination, already-open reader changes, PDF edits and position acceptance on disposable devices before treating the full Play Books checklist as passed.

Stop for review before Stage 3d.
