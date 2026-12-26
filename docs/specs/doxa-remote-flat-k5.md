# K5 review • Flat discovery and recoverable publication

**Historical proposal at Doxa 0e47298f.** Stage 4 supplied the baseline for the original proposal. The adopted changes are listed separately below. All numbers below use disposable Linux fixtures in Ubuntu-Calibre on Y. No phone, user library or WAN was used.

## Adopted K5 implementation

The review selected the flat generation directory, grouped lifecycle lookup, bounded SFTP batching and recent-operation repair. The historical alternatives and timings below still refer to 0e47298f. The shipping contract is in [Store v3](doxa-remote.md). No split publication, secondary change log, concurrent SFTP writers or asynchronous service.

The production SFTP provider was exercised on loopback OpenSSH with freshly populated, single-generation synthetic fixtures, no shared cache, no RTT injection and an empty device projection. The test opened one new pinned SSH session per size and checked the resulting book counts and absence of diagnostics. These are single local observations under build load, separate from the latency model.

| Books | Kotlin SFTP full reconstruction |
|---:|---:|
| 100 | 269 ms |
| 1,000 | 814 ms |
| 5,000 | 4,567 ms |
| 20,000 | 9,409 ms |

The implementation batches parent checks separately before opening children. Ordinary SFTP reads and immutable renames use the v3 subsystem. The publication proof still examines the full operation history in bounded batches. Only opportunistic refresh can stop after a shortlist. The Rust helper holds a shared lock for one scan and streams token-bound frames. Its release control is `tools/doxa-remote/k5_native.py`. Keep K5 candidate measurements distinct from real link or Pixel timing.

### Packaged streaming helper

One new x86_64 release process per scan, with local stat checks before and after, canonical frame decoding and equality against every expected record. No latency or bandwidth simulation. These measurements include two stat processes. They are separate from the scratch single-pass model below.

| Books | Frames | Response bytes including framing | Elapsed ms |
|---:|---:|---:|---:|
| 100 | 2 | 63,180 | 16.6 |
| 1,000 | 11 | 632,466 | 97.3 |
| 5,000 | 53 | 3,171,134 | 452.9 |
| 20,000 | 213 | 12,721,774 | 2,126.5 |

Run from tools/doxa-remote after packaging with `python3 -B -u k5_native.py ../../app/build/generated/doxaRemote/assets/doxa-remote/x86_64-unknown-linux-musl`. This fixture deliberately uses a fresh private directory and synthetic objects only. The test does not attach a user library.

## Original recommendation

1. Keep the clean local hit and C shared catalog first. Repair a small, provable gap before paying for a complete B or A reconstruction. Start with the operation ID already known to the uploading handler. For another device, try the existing operation directory listing, most recently changed entries first. Require complete revision coverage. No new permanent index is needed to test this.
2. For the SFTP fallback, trial **one flat directory of complete generations**. List `objects/` once, then pipeline reads at fixed paths. This keeps the existing atomic rename and damaged-record proof. Fully separate namespaces buy little at 100–1,000 books with this control. Revisit them for larger stores or servers with low request limits. A flat namespace still needs a point-lookup strategy.
3. Fix Shell paging separately. Repeat full scans per cursor page dominate the current helper. A bounded single-pass stream with a final clean-token check merits its own review. This experiment adds no background process.
4. Preserve the existing schema until adoption. Never mix layouts in a root, auto-detect a layout from partial files or silently migrate a library. If adopted before release, bind capability and layout explicitly in the library identity handshake and reject incompatible clients. Do not change the library UUID, canonical encoding, hashes or generation identity.

## What the client can skip

SFTP READDIR supplies pages of names and attributes. On this OpenSSH server we received length, type and whole-second mtime. Use structured attributes, never parse the display string. Handle missing attributes, duplicate names, EOF, errors and change during enumeration. No server sort or prefix query is assumed. Rank locally after the full listing, with unknowns eligible for fallback. Sorting costs no extra per-entry STAT when attributes are present.

A new sidecar segment changed its immediate tail directory. The original record, records directory and higher sidecar ancestors kept their old timestamps. An SFTP rename of an older staged record preserved its file mtime. Conversely, creating a receipt updated the immediate operation directory, whose attributes are visible in the parent listing. **Sort operations, not original records, to find recent commits.** These are fixture observations, not portable timestamp guarantees.

| Operations | Listing pages | List + ten intent/receipt pairs at 100 ms | Position of new receipt | Position in forced tie |
|---:|---:|---:|---:|---:|
| 100 | 2 | 0.90 s | 1 | 100 |
| 1,000 | 11 | 1.81 s | 1 | 1,000 |
| 5,000 | 51 | 5.85 s | 1 | 5,000 |
| 20,000 | 201 | 20.98 s | 1 | 20,000 |

One intentionally recent publication and one adverse tie per size. These measure discovery only, not success probabilities. At 1,000 operations the shortlist took 18 waves and 179,146 received bytes. The adversarial tie placed the needed receipt last, so even half would miss it. A separate test with a hypothetical direct reference keyed by the next even revision took 18 waves for metadata and 19 for upload, including fetching the changed artifact and checking the token twice. This is a routing lower bound, not a complete repair or an adopted index. It omits full lifecycle checks, event merge and publishing C.

**Proposed stopping rule**

- Require a previously validated projection of the same library, trusted uninterrupted revision lineage, and a stable even token. If the original handler has the operation ID, address its intent and receipt directly. Otherwise inspect the newest few operation directories, widen as needed and stop only on proof. Neither the number of files nor time ordering proves coverage.
- For a clean gap from r to r + 2k require exactly one proven transition for each expected counter r, r + 2, …, r + 2k − 2. Validate binding, canonical scope digest, revision, operation kind, receipt and after-state. Rely on the existing serialized-writer invariant only on a trusted chain. Duplicates, pre-dirty aborts, retries and catalog writes cannot be counted as transitions. A receipt alone does not prove a counter increment. If a kind lacks sufficient evidence, use normal fallback. Never apply this shortcut to an odd token or use it for writer exclusion.
- Reread affected generations, predecessors and fences. For edits fetch contiguous event ranges and validate predecessors, then project effective fields, explicit clears and visibility using Kotlin. For additions require complete published membership. For deletions verify the chain and fence old history. Validate all changed keys and the unchanged final token before an atomic local swap. If C alone failed, preserve local success and offer normal C publication. A dirty upload needs transaction recovery first. A pre-intent stage is a leftover, with no implied membership.
- For a known or suspected restore, rollback, inconsistent inventory, conflicting intent or ambiguous gap bypass the shortcut. A restored branch can have the same file lengths, times and revision as the old branch. Re-enumerate and validate record and event digests, lifecycle and content presence. Reuse validated parsed data only after matching evidence. A same-length change put last in the list ranked last at all four sizes with preserved times, first with a changed hint. Neither reduced full reconstruction reads. An unexplained immutable-record digest change requires corroboration or quarantine. The benchmark compares two internally generated snapshots, never authorizes rewriting an existing record. Full content verification is separate.
- If history becomes large, evaluate a small direct revision-to-operation reference derived from the already durable journal, validated against the original evidence. Missing references fall back. No new authority, second transaction protocol, timestamp lock breaking or automatic cleanup.

## Enumeration results

Estimated seconds to a complete **cold** projection at 100 ms per dependent wave, C absent. Both tree variants batch record reads. Only the second also batches independent child directory listings. Bundle uses one generated directory per generation, fixed child names and batched LSTAT. Flat uses typed files. Cold means empty projection, with OS caches uncontrolled.

| Books | Tree, serial listing | Tree, 32-way listing | Bundle | Flat | Flat lists / pages / waves |
|---:|---:|---:|---:|---:|---:|
| 100 | 83.33 | 6.33 | 3.51 | 4.01 | 6 / 8 / 40 |
| 1,000 | 814.10 | 38.22 | 15.68 | 14.30 | 6 / 26 / 142 |
| 5,000 | 4,063.66 | 180.52 | 70.00 | 60.12 | 6 / 106 / 597 |
| 20,000 | 16,248.16 | 713.69 | 273.40 | 231.71 | 6 / 406 / 2,301 |

At 1,000 books the serial tree listed 2,004 directories. Flat received 1,120,850 bytes and sent 231,202. Bundle received 894,145 and sent 560,715. Both read 454,780 bytes of records. At 20,000 books flat took 60,426 requests, including 60,000 for batched OPEN, READ and CLOSE. Large directories completed on ext4 with OpenSSH. Latency and record volume remain substantial. No conclusion about limits on other servers. Directory batching requires enough handles and flow control, and the probe assumes short entries and one-page child directories.

**Changed clean token with a cache miss** in seconds, forced fallback. Each cell gives tree / flat. The additional controls above were cold-only.

| Books | One addition | One deletion | Restore with preserved times |
|---:|---:|---:|---:|
| 100 | 84.10 / 4.02 | 84.00 / 4.31 | 84.04 / 4.31 |
| 1,000 | 814.90 / 14.29 | 815.09 / 14.57 | 815.20 / 14.56 |
| 5,000 | 4,064.98 / 59.99 | 4,063.79 / 60.29 | 4,063.25 / 60.43 |
| 20,000 | 16,247.31 / 231.83 | 16,248.30 / 231.62 | 16,245.57 / 231.99 |

The first trustworthy cold view waits for the final token check. A prior projection can be displayed immediately as stale while refreshing. Zero in the CSV is a model for an already open view, not measured Android rendering. An unchanged trusted view needs one stat (~100 ms modeled) in all cases. The old [23-operation C hit](../../tools/doxa-remote/STAGE-3C-CATALOG.md) counts provider operations, not network waves. None of the long fallback times describe ordinary C hits.

**Shell control.** Local milliseconds including process execution and decoding. The packaged x86_64 musl helper runs the actual paginated scan with a new command per page. A temporary release crate reuses Doxa’s disk, lock, canonical encoding and record validation code to scan the constrained fixtures once per command. It emits rows on stdout. No production binary is replaced.

| Books | Packaged tree ms / pages | Single-pass tree ms | Single-pass flat ms | Single-pass payload bytes | Tree / flat modeled seconds |
|---:|---:|---:|---:|---:|---:|
| 100 | 67.2 / 2 | 8.39 | 6.41 | 62,780 | 0.308 / 0.306 |
| 1,000 | 1,353.4 / 11 | 59.74 | 51.90 | 629,780 | 0.360 / 0.352 |
| 5,000 | 29,547.9 / 53 | 328.70 | 243.84 | 3,157,780 | 0.629 / 0.544 |
| 20,000 | 502,826.2 / 213 | 1,230.17 | 1,006.20 | 12,667,780 | 1.530 / 1.306 |

Single-pass model charges one initial stat, one stream and one final stat. It excludes bandwidth, SSH setup and flow control. The prototype omits general conflict discovery and production pagination. The gap cannot be attributed to layout alone. At 1,000 books single-pass tree / flat additions took 60 / 48 ms, deletion 60 / 43 and restore 58 / 42 locally. See shell.csv for every size including a sensitivity model charging one wave per 60 KB page.

## Candidate contract and recovery

Keep library.json, lock, revision, per-operation staging and journals, sidecars and the two catalog slots. Use lowercase SHA-256, canonical generation UUID and validated operation IDs. Require generated ASCII components, bounded paths, exact suffixes, regular files and directory handles with no symlink traversal. Do not derive paths from original names, formats or titles. Use record MIME data for decoding.

| Role | Recommended bundle trial | Fully flat trial |
|---|---|---|
| Published generation | `objects/<hash>.<generation>/{record.json,content,cover?}` | `records/<hash>.<generation>.json`, `content/<hash>.<generation>`, optional `covers/<hash>.<generation>` |
| Lifecycle | `lifecycle/<hash>.<generation>.<digest>.json` | Same |
| Private stage | `staging/<op>/{content,cover?,record.json}` | Same |
| Evidence | `operations/<op>/{intent.json,receipt.json}` and existing verification markers | Same, plus archived empty stage after moves |

The v3 diagram currently includes a generation directory under lifecycle. Rust and Kotlin use `lifecycle/<hash>/<digest>.json` with generation inside the event. The measured tree follows the code. Keep existing point lookup for lifecycle until direct fence checks and the cost of flat listing are resolved. A flat list cannot answer “any other generation of this hash?” by glob over SFTP. A complete token-bound local inventory can narrow work when trusted. Otherwise enumerate, or benchmark deterministic prefix buckets. Never infer uniqueness from one expected key. Also test servers that reject long lifecycle names. The bundle benchmark uses the same directory rename as the tree, and its cold fixture has no tombstones.

1. Check binding, operation ID and scope. Create exclusive private staging on the same filesystem. Upload once. Verify the record digest bound by the intent, content length and SHA-256, optional cover length and hash bound through that record, and absence of extra parts. Preserve ordinary SFTP verification and last-original protection.
2. Under the existing helper publication lock, or explicit single-writer SFTP discipline, revalidate against the immutable verification markers, expected clean revision, competing operations, generation, unique predecessor chain and all fences. Persist the unique intent under operations before extending the checked revision to odd. Retain verified data and operation evidence on disconnect. No duplicate mutable intent in staging.
3. Bundle moves the complete directory in one non-replacing rename. The separate-files trial moves verified content, optional cover and finally the authoritative record. No book retransmission during moves. Payloads alone never establish membership. Reject cross-device moves and unsafe rename implementations. A record is only a candidate until transaction, lifecycle and stable revision validation complete.
4. For the fully flat trial archive the emptied stage under its operation using a non-replacing rename. Never archive unknown files as successful work. Keep aborted, uncertain or duplicated artifacts visible as Leftover files. Completed operations stay out of active staging. No automatic unlink, garbage collection or compaction.
5. Persist and verify the complete receipt, including the actual v3 scope digest, record digest, predecessor and binding. Recheck the odd token and advance to its exact clean successor. Shell syncs files and directories before publication, both parents after each move, journal and both counter transitions, checking errors. SFTP has no equivalent lock, multi-file transaction or portable directory sync. Readers reject odd, changed or inconsistent inventories and retain the last good view. Multiple moves never imply multi-file atomicity.
6. Only an authorized writer after exclusive handoff may finalize. Status stays read-only. Recover from the operation ID or identify the unique unresolved intent for that revision. Never rely on an empty staging listing, a file name, age or a lost reply. Revalidate all parts and fences before every decision. The receipt and catalog never override tombstones.

| Observed state after checking evidence | Disposition |
|---|---|
| Stage only, no intent and clean counter | Report leftover. No automatic commit. |
| Exact before-state, intact stage, no publication | Persist aborted receipt for a proven intent. Advance only if already odd. Retain stage for explicit review. |
| Only content moved, or content and cover moved | New proposed rule for separate files only. With exact unique intent, odd revision, fully verified ordered prefix and intact remainder, finish missing moves once. Otherwise block. This extends current finalize-only semantics and requires approval. |
| Final record present, receipt missing | Verify all final artifacts, generation and odd intent, then create proof. Never reconstruct a missing record from a filename. |
| Receipt present, dirty counter | Verify exact proof and after-state, sync and finish once. A clean retry returns the same outcome. |
| Occupied destination | Treat a proven prior move or complete matching transaction as idempotent. A duplicate source and destination even with identical bytes remains ambiguous without further proof. Conflicts never overwrite. |
| Missing or corrupt artifact, retired generation, fork, wrong revision, conflicting intents or unknown writer | Retain evidence, block unsafe work and diagnose. Respect committed retirement before any membership test. Never inherit cleanup permission. |
| Damaged record on an already completed publication | Apply the v3 proof against the new generated path, streamed remote hash and size, intact matching intent and successful receipt, unique predecessor and no retirement. Otherwise withhold membership. Preserve re-extraction as events and explicit recovery as a new generation. |

**Transport constraint.** The current Rust publication uses renameat2. The Kotlin JSch adapter delegates to ChannelSftp.rename. Inspection of the pinned bytecode found that sendRENAME can choose posix-rename@openssh.com. Keep replacement for replaceable caches separate from no-replace publication. The probe forced ordinary SFTP v3 RENAME. This OpenSSH fixture refused existing identical and different file destinations, as did local RENAME_NOREPLACE. This tests file collisions on one server. It cannot certify atomic no-clobber directory semantics or server internals. Require the appropriate server capabilities and single-writer assumption or fail closed.

## Cost and fault coverage

160 isolated cases across local Linux and OpenSSH, with and without covers, tree, bundle and separate files. 58 live outcomes, 24 aborts, 12 stage-only leftovers and 66 blocked. Local faults kill a forked writer with SIGKILL. SFTP stops at the boundary and hands off to an independent session, with no concurrent writes. Both reconstruct state from disk. Checks include retry, archived stage, lost acknowledgment, damaged and deleted records, missing receipt, wrong operation, ambiguity, retired generation, stale revision, conflicting or missing bytes and preserved evidence. This is a scoped publication model using real moves, not the complete shipped Stage 4 suite. No arbitrary mid-packet kills, power-loss test or durability certification.

Covered-book publication after staging, including verification of tiny synthetic parts, one operation and no prior history. The local fixture uses directory fsync and an in-process advisory lock. SFTP figures are sequential request waves with 100 ms added per wave.

| Layout | Local publish ms | SFTP publish | Recover after record, before receipt | Recover after content / cover |
|---|---:|---:|---:|---:|
| Tree | 12.44 | 75 / 7.52 s | 59 / 5.91 s | single directory move |
| Bundle | 17.94 | 75 / 7.52 s | 59 / 5.91 s | single directory move |
| Flat | 12.93 | 82 / 8.22 s | 64 / 6.41 s | 70 / 7.01 s and 69 / 6.91 s |

**Additional history cost** is common to all layouts. SftpProvider and store::unique_intent inspect historical journals to exclude unresolved intents. Listing operations and checking two paths per completed operation in batches of 32 operations took 9, 46, 211 and 829 waves respectively. The serial equivalent is 205, 2,014, 10,054 and 40,204. These exclude verifying any unresolved scope. The local existence check took 2, 20, 99 and 363 ms. This is a separate measured cost component, not a full scaled upload test. Do not substitute a recent shortlist for this safety check. A bounded durable active-operation locator would need a separate proof of exclusivity, crash recovery and pre-dirty abort handling.

## V4 boundary and next gate

The [owner-only projection](doxa-remote-v4.md#owner-only-sftp-fallback) can use the same generated shared keys plus `profiles/<boundOwnerId>/<hash>.<generation>.json`. Address only that subtree. Never list the parent or other profiles. Keep shared inputs independent of private state. Current v3 streams can contain metadata, visibility and personal events together. Preserve v3 semantics and token rules now. V4 needs explicit ownership assignment and separation of shared overrides from private visibility, annotations and positions before independent revisions are possible. No role changes or v4 migration are implied.

Before adoption, run the actual Kotlin and Rust providers through I4, I6, mixed streams and deletion/re-add tests, cross-mode recovery, non-replacing directory moves, high-latency packet traces, interrupted seals, long records, old history, cover-heavy books and constrained servers. Measure whole repair through the final local swap. This trial scopes enumeration to synthetic single-generation records, one retirement, no personal streams and tiny content. It checks metadata equality and retirement against the fixture oracle. It does not prove complete end-to-end parity or a real-device speedup.

## Historical fixture and units

The experimental scripts are preserved in the local K5 review archive against 0e47298f. To repeat that comparison from tools/doxa-remote at that baseline, run python3 -B -u on k5_flat.py first, then k5_bundle.py, k5_shell.py, k5_publication.py, k5_history.py, k5_mtime.py and k5_shortlist.py. The Rust control uses k5_native.py with the packaged x86_64-unknown-linux-musl generated asset path and checks its manifest. k5_shell.py builds a disposable frozen crate with k5_scan.rs. No live library arguments. Outputs under build/k5 are layout.csv, bundle.csv, shell.csv, publication.csv, history.csv, mtime.csv and shortlist.csv. The packaged control prints pages, encoded result bytes and elapsed milliseconds.

All runs are single samples. Local loopback timings may overlap other fixtures. Simulated time adds 100 ms per dependent request wave to elapsed time. Parallel reads group up to 32 short records. A paced 100-book flat run actually slept per wave and took 4.012 s against 4.014 s modeled. This checks the accounting only. CSV tx/rx count SFTP framing and bodies excluding SSH overhead. Shell payload counts encoded rows. Local zero network fields denote in-process work. layout.csv shell-pass is the Python equal-algorithm control with synthetic reply pages. shell.csv is the Rust one-pass run. Packet counts are distinct from helper pages, directory entries and Kotlin provider calls.
