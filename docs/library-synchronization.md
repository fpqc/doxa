# Library synchronization

## Delivery

1. Android targets. **doxa-oss** stays the default. **doxa-libre** has its own application ID and excludes the OSS sources. Both use the free feature policy. The shared legacy cloud adapter is inert. Both debug manifests, resource sets, generated edition IDs and the architecture gate passed.
2. SFTP for both online editions. Test against a disposable loopback server.
   * Phase 2.5 covers persistent connections, pipelining and the portable catalog.
3. Add Google Drive to OSS only. Keep its provider, authentication and dependencies in the OSS source set.

### SFTP transport

Run `:library-sync:test` for a temporary SFTP server bound to 127.0.0.1 on a random port. The tests use an isolated root, ephemeral credentials and a temporary host key. The loopback checks passed, including refusal before authentication, partial upload cleanup, duplicate upload, reconnect, catalog listing and rejection of same-size corrupted data with the existing destination preserved.

The selected absolute folder must exist. Doxa creates `doxa-v1/<sha256>/` beneath it on the first upload. Each immutable directory holds `book.json` and `content`. Stage and verify content before publishing the directory by rename. Ignore incomplete directories. Never treat unrelated files as managed books.

### Android SFTP checkpoint

Open **More → Library settings → Synchronization** or tap a local book’s upload arrow. Enter a host, port, username and absolute path. Check the displayed SHA-256 server key fingerprint against an independent copy before entering the password. The app stores the verified server identity, catalog and file bindings locally. The password lasts for the current session. A key change blocks authentication. Use **Forget server** to remove the binding and cached catalog while keeping local books.

Connecting or pulling to refresh lists managed books. A title or author search includes those entries before download. Use the Storage filter to select Local, Online or Online-downloaded. Tap a remote row to download and open it, or use its arrow to download without opening. Manual uploads work independently of the opt-in setting for future local books. After a restart, reconnect to refresh the catalog and pick up eligible new files. The remote service needs permission to create and rename directories for uploads. It does not need a Doxa-specific daemon.

This checkpoint covers single-server book transfers, title and author data, and a local catalog. The remote content key is the file digest. Existing local IDs retain their reading data through a local binding. Revisions, cross-device reading state and annotations, pinning or evicting downloads, arbitrary server folder import, conflict resolution, mirrors and remote deletion remain future work. The selection sheet blocks permanent deletion of remote and mixed selections. Agent δ remains a simulation.

**Validation.** Both Android debug builds and the architecture gate passed. Each edition passed 99 Android unit tests, including the SFTP catalog, Library filters and view model tests. The final run drained background jobs before test teardown and kept the simulated clock fixed until the transient banner was observed. Package inspection found the client and both ARM native libraries in each APK, no server code, and no Drive SDK. Only OSS contains the old authentication placeholder. Pixel 8 Pro Test runs #1638 and #1639 verified the Libre installation, matching checksum and setup dialog alongside production. Pixel Test #1643 exercised real SFTP over a temporary USB reverse mapping. Libre Debug uploaded a 2,078,320-byte EPUB to a Windows loopback server. A second client with separate preferences, storage and an empty Room database discovered the title and downloaded it without opening it. The source, server and downloaded bytes matched (SHA-256 `2e015fe0dcd5143b22c0499c04b26af8f8e58c743aa0503995de19b02d909c34`). This tested the Android controller and persistence path, independently of the setup UI.

The opt-in `LibrarySftpDeviceTest` skips ordinary test runs. Build `:app:assembleLibreDebugAndroidTest` and run it through the shared Pixel Test queue against a disposable server with an empty virtual root, username `reader` and a one-use password. Supply instrumentation arguments `sftpPort`, `sftpFingerprint` (independently verified SHA-256 host key) and `sftpDigest` (EPUB SHA-256 hex). Stage `usb-sftp.epub` and `usb-sftp.password` in Libre Debug’s private cache. Clean up the two inputs, server and tunnel in the test harness. The test owns and removes its separate client directories and preference files.

## Phase 2.5 — Bulk transfers and a portable remote catalog

Run this phase before the OSS Drive integration. Keep the v1 layout readable throughout transport changes. The remote library must be recoverable without any of the devices that created it.

### 2.5.1 Persistent connections and pipelining

* Reuse one authenticated SSH transport across catalog reads and a batch of transfers. Pin the host key before authentication. Bound idle lifetime, close on disconnect or account change, and never reuse a connection for another destination. Handle a lost session without assuming that an interrupted upload was published.
* Give each active reader its own SFTP channel. Bound both concurrent channels and outstanding read requests per channel. Overlap metadata reads and independent book downloads. Fall back to fewer channels on restricted servers. Keep publishing serialized to avoid races over shared paths.
* Preserve byte progress, per-file SHA-256 verification and atomic publication. A failed file must never replace a good one. Keep independently verified successes, remove incomplete downloads and allow retry. Never let concurrent completions overwrite each other’s catalog bindings.
* Compare the same 500 Gutenberg EPUBs before and after via USB with 50 ms injected each way. Timestamp queued bytes on arrival so the proxy delays packets without serializing them. Report cold catalog time separately from transfer time, include setup and verification costs in their respective stages, and verify every saved file against an independent ordered manifest. Count SSH authentications. This is a latency experiment, not a measurement of mobile bandwidth, loss or release rendering performance. Aim to approach the cost of one equivalent-sized file and measure the remaining overhead.

#### Android checkpoint and benchmark

Both online editions reuse a pinned SSH session until 60 seconds of inactivity, a failure, Forget server or view model teardown. The password stays in memory while the server is configured in that view model. After idle expiry the next request authenticates again. Catalog reads and download-only batches use up to six SFTP channels with up to four outstanding read requests each. Each worker owns its channel. Uploads and mixed batches run serially. Verified completions merge into the latest local catalog under a lock.

If the server refuses additional channels, retain the working channels or reconnect with a single channel if the session dropped. On a disconnected download stream, allow active commits to finish, reconnect once with the same key pin and retry unfinished downloads serially. Never automatically replay uploads or retry a digest mismatch. There is no durable resume queue yet.

[Reproduction instructions](../library-sync/benchmark/README.md). Pixel 8 Pro Test, Libre Debug, USB reverse tunnel to Windows, 50 ms delay each way. The host echo median was 102.75 ms before USB overhead. The ordered sample contained 500 EPUBs totaling 122,735,993 bytes from 17,785 Gutenberg files. Manifest SHA-256 was `5959d28d8e5747de14ece98b0acdb1b01ea30ce729dc5a6cad61bc356d7268ee`. Each accepted run verified all 500 hashes, local bindings and file count. Times are seconds.

| Pixel run | Cold catalog | Downloads | Combined | SSH logins |
| --- | ---: | ---: | ---: | ---: |
| #1645 baseline | 411.351 | 1697.341 | 2108.692 | 501 |
| #1650 bounded reads | 70.877 | 183.079 | 253.956 | 1 |
| #1651 repeat | 71.420 | 181.697 | 253.117 | 1 |

Against the single baseline, the mean of the two final runs was 5.78× faster for catalog reads, 9.31× for downloads and 8.32× combined. Builds overlapped part of the baseline on the host. These controller measurements use in-memory Room and disk-backed preferences. The independent second hash pass is outside the timings. No mobile bandwidth limit or packet loss was simulated.

An earlier 32-request window had intermittent closed streams on this setup. Discarded #1646, #1647 and #1649 failed, and #1648 passed on that intermediate build. The precise cause remains unknown. Both final runs completed without retry. Loopback tests separately forced a disconnect and checked single-channel restrictions, corruption and cleanup. Both Android debug builds, seven focused tests across the module and editions, and the architecture gate passed.

### 2.5.2 Remote catalog

Use a content-addressed object store, immutable catalog snapshots and a change journal. Keep Room as a local projection. Do not operate a live SQLite database over SFTP or require a Git executable on the server.

```text
doxa-v2/
  library.json
  catalog/snapshots/<digest>.json.zst
  catalog/changes/<transaction-id>.json
  objects/<prefix>/<remaining-digest>
  covers/<digest>.webp
  reading-data/
```

Give the library and each logical book stable UUIDs. A changed EPUB gets a new content digest without losing its identity, annotations or reading position. Keep local URIs, permissions and offline availability device-specific. Store schema and library identity plus revision references in the remote catalog. On first use fetch the current snapshot and outstanding transactions. On refresh check revisions and fetch only missing changes. Avoid scanning every object or reading one sidecar per book when nothing changed.

Publish verified objects before immutable transactions. Use unique transaction IDs, retry idempotently, and record explicit deletions. A single overwriteable head must never hide another writer’s commit. Specify and test concurrent publication, conflict handling, safe compaction and snapshot recovery before enabling writes. Retain sufficient metadata to reconstruct the catalog entirely from the server. Reclaim unreachable objects only after a grace period and checks for outstanding writers, retained revisions and offline clients. Migrate v1 non-destructively with an explicit recovery path.

### 2.5.3 Small objects and optional bulk streaming

Evaluate immutable packs plus offset/length indexes for covers, annotations and other small objects. Coalesce nearby reads and compare overfetch against saved round trips. Compress catalog and text metadata with Zstandard. Leave already compressed EPUBs, comics and images uncompressed by default.

Consider optional SSH exec tar streaming only if the measurements justify it. SFTP alone does not provide server-side archiving. Keep the ordinary SFTP path usable on shell-restricted hosts. Require explicit capability checks and user opt-in. Stream only requested content IDs, never interpolate arbitrary names into shell commands, reject unexpected paths, links, sizes or members and verify each file before publishing it. Avoid temporary archives at either end. Benchmark plain tar against compressed tar on representative content before enabling gzip.

## Target design

The [library redesign](library-compact-rows.md) describes the interaction model. The following sections include planned behavior beyond the current checkpoint.

**Sync the catalog automatically. Download book files on demand by default.** A reader can browse, search by title or author, organize shelves and see progress before downloading a book. Opening a remote title for the first time fetches the file and resumes at the saved location. Subsequent opens use the readable device copy, including in airplane mode.

### Transfer actions

Use the same controls in Small rows, Large rows, Grid and Shelves. Tapping an arrow transfers the file without opening the book, changing reading progress or selecting the row. The checkmark is the only passive symbol. Keep the selection mark on the cover.

Use the active Material theme’s **primary** color for the checkmark when both file copies are verified in sync. Use the same neutral gray for local-only upload and remote-only download arrows. Both actions remain enabled. During transfer, keep the arrow gray inside a primary-colored progress ring.

| Trailing control | When shown | Behavior |
| --- | --- | --- |
| Up arrow | Untracked local file, with or without a remote library attached | **Sync to remote** uploads the book or opens destination setup. Tap the row to read locally. |
| Down arrow | Online book without a usable device copy | **Download to this device** saves the file. Tap the row instead to download and open. |
| Arrow inside a progress ring | Upload or download in progress | Keep the arrow pointing in the transfer direction. Tap for progress details. Repeated requests join the same transfer. |
| Checkmark | The readable local file matches the verified remote revision | Announce “File synced and available offline.” Give the checkmark no separate tap target. Tap the row to open. |
| Warning | Missing file, failed transfer, lost access or unresolved sync conflict | Tap to see what happened and choose Locate, Retry, Reconnect or Review conflict. |

Fill the ring clockwise by bytes transferred. Use an indeterminate ring until the total is known. Announce the title, direction and transfer percentage separately from reading progress. Keep the arrow visible through verification. If one copy changes, offer the arrow for the required update. If both change, offer conflict review. Keep a readable copy usable during updates and after a failed refresh. Losing connectivity alone leaves the last verified state intact. The checkmark describes the book file independently of reading progress and annotation sync.

#### Sync to remote

* With a writable destination already selected, tap the up arrow to start the upload. If multiple destinations exist without a default, choose one. The same action in the selection sheet applies only to untracked local books.
* Without an attached remote, keep the same up arrow. Open **Library settings → Synchronization** to connect a writable library, then return to the chosen titles and ask the reader to confirm **Sync to remote**. Cancel leaves the files local. If the only destination is read-only, offer another destination.
* Reuse the upload queue even when **Always sync new local books** is off. A manual upload leaves that setting unchanged. Keep the book in Local until the remote copy is verified, then bind its existing book ID to the remote entry, show the checkmark and move it to Online-downloaded. Sync later changes under the chosen source policy.
* When offline, queue uploads to an already chosen destination. Explain the connection requirement for downloads. On failure, keep the original intact and offer Retry. A missing or disconnected source for an already tracked book requires reconnection before creating any new remote copy.

### Library settings → Synchronization

Configure sources and their storage policy here. Apply storage choices per device. Allow individual books in an on-demand source to be kept offline. Preserve explicitly configured mirrors and offline folders when upgrading.

| Mode | File behavior |
| --- | --- |
| **On demand** (default for new remote libraries) | Fetch on open or explicit download. Retain a reusable copy in Doxa’s cache. Under storage pressure, evict only replaceable copies that are closed and have no pending local changes. |
| **Keep offline** | Fetch the selected book or folder immediately, refresh changed files on sync and exclude them from automatic eviction. Show pending downloads until verified. |
| **Mirror** | Maintain a complete local folder and reconcile file changes in both directions. Require an explicit folder binding and write access for two-way changes. |

Only an explicit [permanent deletion](library-compact-rows.md#permanently-delete) may delete the remote book. Never infer deletion from cache eviction, a failed scan, lost permissions or a disconnected server.

#### Always sync new local books

Under **Library settings → Synchronization**, offer **Always sync new local books**. Default it to off. Show the helper text “Upload local files to the selected remote folder when you add them to your library.” Require a writable destination before enabling it and show the selected account and folder under the switch.

* Apply the setting to future local additions on this device. Leave existing books alone. Skip remote downloads, restored catalog entries and files already managed by a mirror.
* Keep the original readable while uploading. Queue offline additions across restarts and retry interrupted uploads without duplicating books or overwriting an unrelated file. Keep each queued upload bound to the destination chosen at import.
* Verify the remote copy before switching from Local to Online-downloaded. Preserve the original book ID, reading state and local file. A successful upload never makes a user-owned original eligible for cache eviction.
* If the reader disables automatic uploads, stop pending automatic transfers and keep the originals. Leave confirmed remote copies intact. Explain failures and offer Retry or a different destination.

### Deleting across destinations

Allow one default writable destination for new uploads. Changing it affects future additions only. Never use it to decide where to delete. Preserve each copy’s source identity even when identical content shares a Library row. Never replicate a deletion to another server merely because the bytes match.

Use the [simple warning](library-compact-rows.md#zero-or-one-remote-destination) for a selection spanning at most one remote destination. Use the [copy picker](library-compact-rows.md#multiple-remote-destinations) when two or more destinations are involved, including a batch of different books on different servers. Count known offline and read-only locations too.

Recheck permissions and revisions before acting. If the scope changed, return to review. For each book, finish all requested remote deletions before deleting its local file or reading data. Record successful removals by source and item so a stale catalog cannot restore them or delete surviving copies. If one request fails, keep the local file and reading data, report each outcome and retry only unresolved operations. Never convert a failure into a hide action.

Verify that adding five unrelated servers leaves the one-server confirmation unchanged. Then select a title on two servers, a mixed batch, and a title with a locked Calibre copy. Cancel each dialog and verify no changes. Simulate a second-server failure after the first succeeds. Confirm the local copy survives and retry targets only the failed operation.

### Visibility and deletion permissions

[Hide from library](library-compact-rows.md#hide-from-library) is a per-device preference by default, available without write access. Store it separately from file availability, reading status, shelf membership and deletion records. For a Calibre connection, key it by stable account, server, library and book identity. Prefer the record UUID when available. A title edit, format change, refresh, restart or reconnect must leave it hidden. Another library’s copy stays visible. Hiding and unhiding make no server requests. Preserve the preference across incomplete scans.

Treat deletion as a separate capability from uploading or editing metadata. Calibre’s [Content server deletion handler](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/cdb.py#L120-L140) requires database write access and rejects users with per-library restrictions. Never probe permission with a delete request. If access is denied after confirmation, retain the local copy and reading data, update the displayed permission and show the same explanation. Check all selected items before any destructive operation. In the multi-destination picker, a locked copy remains visible and cannot be selected.

Only an explicit **Hide and remove from device** choice in the [Access Denied dialog](library-compact-rows.md#permanently-delete) authorizes local removal. Hide the listed denied titles on this device and recheck each download against the **Remove downloads** rules. Remove only closed, replaceable downloads with a verified remote copy and no pending edits. Keep originals, mirrors and protected copies. Report any downloads retained. Preserve reading data and shelf memberships. Never send a remote delete or schedule an automatic download on refresh. **Undo** restores visibility and offers to download removed files again.

Test with two accounts on one library. Hide a downloaded book on the read-only account, refresh, restart offline, reconnect and unhide. Verify the other account still sees it and both copies retain their reading data. Check mixed selections, a permission revoked while the confirmation is open, and an offline server. Verify that denial alone and Cancel leave every file untouched. Choose the alternative and verify that only eligible downloads disappear, the titles stay hidden after refresh, and no remote deletion is queued.

### Data and provider behavior

* Keep a stable Doxa book ID across devices, renames and downloads. Bind it to a source ID, remote item identifier or mapped path, and remote revision. For SFTP, retain a mapping in the catalog so a rename can preserve identity. Flag ambiguous matches for review.
* Sync titles, authors, cover references, shelf membership, tags, reading positions, bookmarks and highlights independently of book transfers. Queue offline edits durably. Merge independent changes on reconnect, preserve explicit deletions and surface competing edits when they cannot be resolved safely. A file refresh must preserve newer reading state.
* Keep local URI, verified revision, storage policy, transfer progress and failures on the device. Verify a staged download against the requested revision and available size or hash before replacing a good copy. Keep interrupted transfers retryable. Never open a partial file.
* Use one provider interface for listing changes, fetching a revision and publishing supported changes. SFTP is the planned first provider. A future Drive adapter should use the same library behavior. Expose read-only sources explicitly and keep unsupported writes local. The reader receives a local document and book ID.

### Existing code and migration

Episteme’s `BookMetadata.toRecentFileItem()` already permits metadata without a local URI. `MainViewModel.downloadBook()` can download on open, but full sync also retries missing content automatically. Gate those paths by storage policy so an intentional eviction survives the next sync. Track remote origin separately from `isAvailable` and `isDeleted`. A missing local file alone cannot establish a remote source.

The existing `CloudFolderMaterializationMode` values describe whole roots. Reuse the manifest from `CLOUD_ONLY` for browsing and add per-book fetching and cache state. Preserve `KEEP_OFFLINE` and `LOCAL_MIRROR` behavior. Keep cached files outside the mirrored folder scan. The Android OSS Drive repository is a stub, so this design does not assume working Drive access.

### Synchronization checks

1. On a fresh device, sync a mixed library. Confirm that catalog refresh alone fetches no on-demand book files. Verify the text-only filter options and the mockup counts of eight total, three Local, three Online and two Online-downloaded.
2. Open one remote title twice during transfer. Verify one download, one open, the correct saved position and an offline checkmark. Reopen in airplane mode.
3. Remove the download, restart and sync twice. Verify the arrow returns, the file stays absent locally and a second device retains the book and reading state.
4. Interrupt an update, lose access to a folder and reconnect. Verify the last good copy remains readable and no remote deletion occurs. Check that offline edits survive.
5. Exercise offline retention, mirror conflicts and a read-only source. Verify that only replaceable cached books are evicted and each error offers a usable recovery action.
6. Import with automatic uploads off, then on while offline. Restart, reconnect and verify exactly one upload for the second book. Confirm the Local and Online-downloaded results change only after verification.
7. With disposable books, test single and mixed selections. Cancel permanent deletion and verify both copies and annotations survive. Confirm it and verify that files, bookmarks and annotations disappear across devices. Check a blocked deletion, an interrupted batch and retry.
8. Tap the up arrow without a remote, cancel setup and verify no upload. Connect a writable destination and retry with automatic uploads off. Verify the up arrow remains inside the ring until verification. Repeat with a mixed selection and check that only eligible books upload once.
9. Tap the down arrow and verify the download ring surrounds a down arrow. Confirm the book stays closed, its reading position stays unchanged and the synced checkmark appears only after verification.
