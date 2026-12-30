# Cloud Library experiments and retired formats

> **Historical record.** For current setup and recovery, use the [Android guide](../../guides/cloud-library.md) and [v3 storage contract](doxa-remote.md). The original demo, benchmarks, upgrade instructions and multi-provider designs below describe earlier work. V3 rejects v1 and v2 libraries. Do not use these procedures on a current library.

The Android module is `:cloud-library`. The original rename preserved the layout at the time. Stage 3d subsequently retired those formats.

[Watch the 2 min 7 s Pixel demo](../demos/cloud-library.mp4) · [English captions](../demos/cloud-library.vtt) · [Screenshot gallery](../demos/cloud-library/README.md)

## Delivery

1. Android targets. **doxa-oss** stays the default. **doxa-libre** has its own application ID and excludes the OSS sources. Both use the free feature policy. The shared legacy cloud adapter is inert. Both debug manifests, resource sets, generated edition IDs and the architecture gate passed.
2. SFTP for both online editions. Test against a disposable loopback server.
   * Phases 2.5.1 and 2.5.2 ship persistent connections, pipelining and the portable catalog. Phase 2.5.3 adds optional tar downloads and evaluates indexed packs.
3. Develop managed and unmanaged libraries independently. Plan Calibre Content server (M1) and [Doxa Server](doxa-server.md) (M2) for Libre and OSS. Only SFTP is available today.
4. Keep future Google Drive support, authentication and dependencies in the OSS source set.

### Who owns the catalog?

Cloud Library shares browsing, local book identity, the transfer queue and reading state. Each connection has one catalog owner. Ownership determines who can repair the catalog. Permissions and integrity guarantees are separate questions.

| Track | Catalog owner | Milestones |
| --- | --- | --- |
| Managed cloud | A library service publishes the books and formats available to this account. Doxa requests supported operations through its API. | M1 — Calibre Content server · M2 — [Doxa Server](doxa-server.md) |
| Unmanaged cloud | Doxa maintains its catalog, files and recovery records on remote storage. | Phase 2.6 — separate storage operations from catalog management and check SFTP integrity |

Neither milestone depends on the other. Classify the connection by the interface in use. A share containing a Calibre library does not grant Doxa permission to edit Calibre’s files or database. Never run Doxa object maintenance against a managed library.

#### Experiment — Git and git-annex over SSH

Pixel 8 Pro Test session #1789 passed with a temporary Android JSch 2.28.9 client over USB reverse forwarding and a loopback OpenSSH server in Arch WSL. Git and git-annex 10.20261215 ran exclusively on the server. A restricted SSH command ran a short Python helper per request. This is a feasibility result for a Doxa-owned repository, outside the Android provider UI. A plain SFTP account cannot execute the helper.

1. The phone uploaded Gutenberg PG11 (189,251 bytes) with fixture metadata and SHA-256. The helper serialized requests with a file lock, verified the payload, annexed it using SHA256E, read back the bytes and committed the pointer and catalog JSON together.
2. The client removed its staged input and reconnected. Reading the committed catalog returned the ID, title, author, size, digest and annex key. The downloaded file on the phone matched the input SHA-256 (`8920c32185106b53e7a87c101b7908193ce1ad00048ee77e0aa60f2fa2dbf4ae`).
3. The helper checked the requested digest and current key, committed removal of the record and pointer, then explicitly forced a drop of the sole disposable object. A third connection found no record and could no longer retrieve the EPUB. The annex contained zero object files. Git history retained the 277-byte metadata record and 201-byte symbolic link. Its largest blob was 277 bytes.

The test used one fixed ID, one repository and one client. A successful Git commit alone cannot establish content availability. For production, handle interrupted publication and pending drops, reconcile retries against the committed revision, and check references across all books and replicas. Never generalize the forced last-copy drop to ordinary removal. Explain retained history before permanent deletion. Still untested are concurrent writers, missing annex content, replica policies and large catalog discovery.

#### Managed providers and guarantees

Record what each provider can prove for the specific server version, library, account, book and format. Recheck permissions when acting. Treat unknown guarantees as unavailable. A read-only account can still have strong download verification.

| Evidence | What Doxa may conclude |
| --- | --- |
| Write accepted or job queued | The request reached the service. Keep the transfer pending. |
| Catalog read-back identifies the record and format | The account can discover that format. This alone cannot establish file availability. |
| Successful validated download | This revision was readable. Record the digest of the bytes received. |
| Matching original digest for the retrievable revision | The service can supply the original bytes. Revalidate before evicting an original. |
| Delete acknowledged | Reconcile the scope and effect the API actually promises. Removal from a catalog, moving to trash and irreversible storage deletion are distinct outcomes. |

Allow a verified downloaded revision to be removed when it can be retrieved again. Preserve a locally imported original if the service only proves availability of a transformed copy. Never use an upload acknowledgement, a matching title or a visible catalog record alone to enable automatic eviction. If a request times out after submission, reconcile before retrying to avoid duplicate imports. A missing record under a restricted account is insufficient evidence of deletion.

#### M1 — Calibre Content server

Start with the built-in Content server. Select a library, list books and available formats, fetch one format, then reopen offline. Bind one Doxa book to the destination, library and server book identity. Track formats and their revisions under that binding. Test read-only and writable accounts separately.

##### Android format selection

Show one row per book. Keep the full server format inventory even when only one file is saved locally. Count only existing formats the Android reader supports through [FileCapabilities](../../../modules/shared/src/commonMain/kotlin/shared/FileCapabilities.kt). Never request Calibre conversion. Retrieve the stored bytes through raw export where available. Treat an exposed backup such as `ORIGINAL_EPUB` as an explicit recovery choice outside automatic selection.

| Available choices for a new download | Single tap |
| --- | --- |
| One supported format, including MOBI or DOCX | Fetch it immediately. |
| Multiple supported formats including EPUB | Fetch EPUB immediately. |
| Multiple supported formats without EPUB | Show **Choose format** before starting any transfer. |
| No supported format | Explain which formats are available. Leave the queue unchanged. |

Tapping the row downloads and opens. Tapping the down arrow only downloads. Preserve that intent through the picker. Long-press the down arrow to choose an alternate directly, even when EPUB exists. Long-press the row for the existing [single-book sheet](../design/library-compact-rows.md#single-book-actions) with **Choose format**. Keep this action available after download so the passive checkmark needs no gesture. List format, known size and saved status. Cancel changes nothing. A normal tap on an available book resumes its active local format, even if EPUB becomes available later.

By default keep one app-managed download per book on this device. When switching, name the outgoing and incoming formats and confirm replacement. Stage and verify the new file before switching. Retire only a closed, replaceable download under the existing removal rules. If the old copy is protected, explain why and leave it intact. Never remove a user original or change the server. Failure or cancellation preserves the previous active copy. Retain positions, bookmarks and annotations separately by format across switches.

With multiple downloads enabled, choosing another format retains existing downloads. Allow opening any saved format offline. Resume the last opened format on row tap. Download alone does not change that preference. Keep a single library row and show per-format availability and removal inside the picker.

* Verify [book and format discovery](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/ajax.py) and [file delivery](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/content.py) against supported versions. Calibre can write metadata into served formats.
* For permitted [add and delete operations](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/cdb.py), handle duplicates explicitly and reconcile a returned book ID with the server catalog. Import plugins can transform files. Test a changed file, lost response and revoked access.
* Persist a returned Calibre book ID immediately against the existing local Doxa book ID, scoped to the destination and library. Record the requested format and original digest separately. Keep this association across restart, pending verification and byte differences. Refresh by ID to discover the actual formats and revisions. Store any observed remote digest separately. Never replace the original digest or create a second local book solely because the bytes differ. A duplicate response without a book ID needs reconciliation before binding.
* Test a restart between receiving the ID and verifying the format. Confirm a transformed EPUB remains linked to one local book, retains its annotations and original file, and resumes verification without another upload.
* Distinguish deleting a whole book from removing one format. Test a record with EPUB and PDF together. Never silently widen a one-format operation to the whole record. Follow [visibility and deletion permissions](#visibility-and-deletion-permissions).
* A future OPDS catalog can expose discovery and acquisition without granting administrative capabilities.

##### M1 experiment — Calibre 9.21.0 on Windows

An authenticated loopback Content server accepted the committed Leviathan R7 (Git blob `df415564`, 11,481,567 bytes) and Gutenberg Alice (PG11, 189,251 bytes) through `POST /cdb/add-book/1/n/{filename}/Library`. We compared full files byte for byte and compared uncompressed ZIP members by SHA-256. We restarted the server between stages. Each raw export matched the current file on disk for both writable and read-only accounts.

| Stage | Ordinary EPUB download vs upload | Raw EPUB export vs upload |
| --- | --- | --- |
| Fresh import | Both differed | Both identical |
| Edit title and author with `calibredb set_metadata` | Both differed | Both identical |
| Embed the changes with `calibredb embed_metadata` | Both differed | Both differed |

On the first `GET /get/EPUB/{id}/Library`, Leviathan differed in `book.opf` and `cover.png`, Alice in `OEBPS/content.opf`. All chapter files matched. This test did not exercise Doxa's annotation anchors.

Before embedding we explicitly called `save_original_format(id, 'EPUB')` for Leviathan alone. The catalog then exposed `original_epub` alongside `epub`. Both ordinary download and raw export of `ORIGINAL_EPUB` recovered the exact upload. Embedding alone created no backup for Alice.

For exact retrieval, probe the versioned [export command](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/db/cli/cmd_export.py) via `POST /cdb/cmd/export/0?library_id=Library` with JSON body `["fmt", id, "EPUB", null]` (numeric book ID) and `Accept: application/x-msgpack`. Hash the decoded binary `result`. Treat this internal interface as version-dependent. Handle an unavailable command or missing format without claiming an exact copy.

Before offering removal of the last local original as recoverable, verify the remote bytes against the saved upload SHA-256. Verify again on retrieval since the server can replace a format. If only `ORIGINAL_EPUB` matches, offer it explicitly as a separate recovery choice. Keep the current edition distinct from the backup.

#### M2 — Doxa Server

Add **Doxa Server** to the planned managed provider picker in both editions. Connect with a library URL and token. Read the index to establish library identity, permissions and upload limits. Any compatible provider can implement the [server specification](doxa-server.md) and [OpenAPI contract](doxa-server.openapi.yaml). Evaluate a Calibre companion before committing to a separate Linux service. Keep the M1 integration independent.

For manual and automatic uploads, persist the target and book UUID before sending the original. The service stores verified bytes and commits a downloadable index entry with a durable metadata job. A successful upload receipt starts **Checking cloud library**. Keep the gray up arrow inside an indeterminate primary ring and keep the book Local. Immediately pull and apply the updated index, including every page. Only show the primary checkmark and move to Downloaded when the [read-back conditions](doxa-server.md#upload-and-read-back) hold. A title or cover can arrive later. On interruption resume verification using the same ID. Keep the original readable and protected.

#### Phase 2.6 — Unmanaged storage integrity (planned)

Separate listing, reading, staging, publishing and removal from the SFTP implementation. Reuse the catalog and integrity rules for potential WebDAV, SMB, NFS and OSS Drive adapters only where their storage guarantees support them. Require safe publication and writer coordination for destructive maintenance.

Verify staged bytes, publish the object, publish its journal change and reconcile the published record and final object before showing the checkmark. Compare a complete inventory of managed hash paths against live and retained references. A filename alone cannot prove byte integrity. Report missing objects and persist first sightings of unreferenced objects remotely. Recheck after a grace period under coordination with writers. Skip active transfers and never reap on incomplete listings, catalog errors or competing revisions. Start with a report-only scan.

### SFTP transport

Run `:cloud-library:test` for a temporary SFTP server bound to 127.0.0.1 on a random port. The tests use an isolated root, ephemeral credentials and a temporary host key. The loopback checks passed, including refusal before authentication, partial upload cleanup, duplicate upload, reconnect, catalog listing and rejection of same-size corrupted data with the existing destination preserved.

The selected absolute folder must exist. This prototype created [v2] libraries(#252-remote-catalog). The original v1 format uses `doxa-v1/<sha256>/` beneath the selected folder. Each immutable directory holds `book.json` and `content`. Stage and verify content before publishing the directory by rename. Ignore incomplete directories. Never treat unrelated files as managed books.

### Android SFTP checkpoint

With no saved connection, the cloud opens **Connect cloud provider** with **SFTP**. A saved connection opens its settings, including reconnect after session expiry. When multi-cloud support lands, replace the direct settings shortcut with a switcher listing saved libraries first and **Add new** last. That final action reopens the provider picker.

Tap the cloud in any library section or open **More → Library settings → Cloud Library** or tap a local book’s upload arrow. Enter a host, port, username and absolute server directory path. The default is `/` in the SFTP account’s namespace. Connecting reads the catalog. The first upload to an empty directory creates `doxa-v2/library.json`, with `catalog/` and `objects/` alongside that descriptor. Check the displayed SHA-256 server key fingerprint against an independent copy before using a password or selecting an SSH private key with an optional passphrase. The app stores the verified server identity, catalog and file bindings locally. Credentials last for the current session. Key authentication never falls back to a password. A key change blocks authentication. Use **Forget server** to remove the binding and cached catalog while keeping local books.

Connecting or pulling to refresh lists managed books. A title or author search includes those entries before download. Use the Storage filter to select Local only, Cloud only or Downloaded. Tap a remote row to download and open it, or use its arrow to download without opening. Manual uploads work independently of the opt-in setting for future local books. After a restart, reconnect to refresh the catalog and pick up eligible new files. The remote service needs permission to create and rename directories for uploads. It does not need a Doxa-specific daemon.

This checkpoint covers single-server book transfers, title and author data, and a local catalog. The remote content key is the file digest. Existing local IDs retain their reading data through a local binding. Cross-device reading state and annotations, pinning, arbitrary server folder import, conflict resolution and mirrors remain future work.

In a connected v2 library, long-press a verified, closed, app-managed book to **Remove download**. Check the local digest and read back the cloud object before detaching the device file. Keep the Room row and its reading data. A subsequent download restores the file on that row. Expand the selection sheet and confirm **Permanently delete** to remove the current cloud object, any managed device file and local book data. Linked folder originals, legacy catalogs and mixed untracked selections cannot use cloud deletion. Selections are preflighted together and committed per book. A failure can leave earlier books completed. Agent δ remains a simulation.

Pixel 8 Pro Test verified an isolated upload, device removal, byte-identical redownload with a retained custom title and permanent deletion (#1743). The three-book UI flow checked the server fingerprint (#1746, #1749), uploaded all three books (#1750), verified both sets of hashes before and after eviction and redownload (#1751), then confirmed zero device and remote book objects after deletion (#1752).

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

[Reproduction instructions](https://github.com/fpqc/doxa/blob/c4c3a8f4729dc40e9350aa97ed6242bf0c46ed7e/cloud-library/benchmark/README.md). Pixel 8 Pro Test, Libre Debug, USB reverse tunnel to Windows, 50 ms delay each way. The host echo median was 102.75 ms before USB overhead. The ordered sample contained 500 EPUBs totaling 122,735,993 bytes from 17,785 Gutenberg files. Manifest SHA-256 was `5959d28d8e5747de14ece98b0acdb1b01ea30ce729dc5a6cad61bc356d7268ee`. Each accepted run verified all 500 hashes, local bindings and file count. Times are seconds.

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

#### Implemented behavior

The experimental provider created v2 on first upload. The immutable `library.json` pins schema 2, a library UUID and the digest of a base snapshot. Android persists the library identity along with the server pin. A different library at the same path requires an explicit rebind. Each book has a stable UUID, an original Android row key and a current revision. Replacing an EPUB changes its content digest without reassigning the row or marking stale bytes as verified. Local URIs, availability, passwords and permissions stay off the server. Cross-device annotation and reading-state synchronization and the cover store remain separate work.

Each object is staged, read back, SHA-256 verified and renamed before publication. Each immutable change has a filename derived from the SHA-256 of its serialized library UUID, book UUID, predecessor revision and new metadata. A null book records a tombstone. Identical retries have the same name. Readers reconstruct each predecessor chain independently of directory order and reject missing ancestors or competing successors. A conflict blocks refresh and preserves the last local catalog until the conflicting history is reconciled. The transport supports revision replacement and tombstones. Permanent removal checks the current revision, publishes a tombstone and unlinks the current object. It leaves journal history and older revisions in place. Avoid concurrent writers during removal. SFTP cannot atomically commit the journal and unlink a file.

A cold reader selects the valid snapshot covering the most transactions, checks the digest and library identity, and applies missing journal entries. A damaged snapshot can fall back to an earlier one or the duplicate base plus journal replay. The in-memory snapshot survives idle SSH disconnects. Refresh checks the descriptor and lists transaction names, then reads only missing changes. It skips rewriting unchanged preferences. A process restart reloads a snapshot on reconnect. Remote object existence and integrity are checked at transfer time. Catalog discovery does not audit stored content.

Every 128 applied transactions a writer publishes a compressed checkpoint named `<count>-<digest>.json.zst` with the exact covered transaction IDs. Concurrent checkpoints are independent. No writer overwrites a shared latest pointer. The base, journal, snapshots and prior objects are retained. This avoids unsafe garbage collection while offline clients or other writers may still reference them. The listing cost grows with journal history. No automated pruning is enabled. Snapshots have a 32 MiB decoded limit.

#### Upgrading v1

**Retired v1 → v2 procedure only.** Connect and choose **Upgrade remote catalog** under SFTP settings. Pause other writers. Allow space for a second copy on the server and the largest book on the phone. Migration verifies each file, rechecks the source catalog and publishes the staged v2 directory by rename. The original v1 library remains intact. Older clients keep writing to v1, so stop using them after migration. On failure, reconnect to check which version is active. A disconnected migration can leave an unpublished `.doxa-init-*` directory. Before rollback, pause writers and back up both trees. Move v2 aside, forget the server and reconnect to v1. Preserve any v2-only changes for reconciliation.

#### Pixel measurements

Libre Debug on the Pixel 8 Pro Test profile with the [same USB benchmark](https://github.com/fpqc/doxa/blob/c4c3a8f4729dc40e9350aa97ed6242bf0c46ed7e/cloud-library/benchmark/README.md#indexed-catalog-measurements). The proxy added 50 ms each way and measured 102.90 ms median host RTT. Each run used one SSH login. Times in seconds include connection and catalog persistence for cold discovery. Refresh uses the existing connection. Both 500-book runs used the previous ordered manifest and independently rehashed all 122,735,993 downloaded bytes.

| Run | Entries | Snapshot bytes | Cold | Unchanged refresh | Downloads | Combined cold and downloads |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| #1653 | 500 | 40,039 | 5.315 | — | 136.940 | 142.255 |
| #1657 | 500 | 40,039 | 5.069 | — | 142.289 | 147.358 |
| #1655 | 17,785 | 2,108,850 | 10.075 | 2.055 | — | — |
| #1656 | 20,000 | 2,322,583 | 9.662 | 1.831 | — | — |

Compared with the two accepted 2.5.1 runs, cold discovery averaged 13.70× faster, downloads 1.31× and the combined workload 1.75×. Both discovery-only runs verified exact ID sets and zero downloaded files or book rows. The full corpus used every local EPUB digest and size. The scale fixture added 2,215 Gutenberg titles with placeholder digests and sizes. Each large fixture was measured once. All fixtures used complete base snapshots with empty journals. Libraries with long journals incur additional listing and replay costs. Run #1654 was discarded because the harness treated an empty directory as a download. The corrected harness checks actual files and database rows.

Both debug editions, their ARM native libraries, the architecture check and nine focused tests passed. Loopback coverage includes two writers, stale revisions, tombstones, migration failure and recovery, damaged checkpoints and replay from backup. The Android upgrade dialog was not device-tested.

### 2.5.3 Small objects and optional bulk streaming

#### Opt-in archive transport

For a connected v2 library, turn on **Use tar for bulk downloads** under Library settings → Cloud Library. SFTP remains the default for both editions. Only selections containing two or more remote downloads use tar. Uploads, single downloads and legacy libraries retain their existing paths. SSH exec requires a trusted account with shell access, the same absolute directory as SFTP and a compatible tar. A probe creates an empty USTAR archive to the null device and checks the library descriptor against the pinned SFTP destination. Unsupported exec or tar falls back to ordinary SFTP. A library identity mismatch aborts the request.

Doxa sends a fixed shell command. The absolute directory and the ordered list of digest-derived object paths travel over stdin. No book titles enter the command. The phone streams one file at a time through bounded buffers. It checks the header checksum, regular-file type, path, order, size, padding, end markers and exit status. It verifies each SHA-256 before publishing the staged book. Earlier verified books remain usable after a later failure. On premature EOF or loss of connection during a book, reconnect with the pinned key and use SFTP for unfinished items. A verification conflict is an error. No archive is stored on either end.

#### Pixel 8 Pro Test results

[Reproduction protocol](https://github.com/fpqc/doxa/blob/c4c3a8f4729dc40e9350aa97ed6242bf0c46ed7e/cloud-library/benchmark/README.md#ssh-bulk-transfer-comparison). Same ordered 500 Gutenberg EPUBs, 122,735,993 bytes, one login and all hashes verified for each accepted run. Timings in seconds include real controller work, in-memory Room and disk-backed preferences. Each row is a single run. The test server translates an allowlisted command to GNU tar 1.35 directly. No SCP client was involved.

| Queue | Method | Added RTT | Proxy cap | Catalog | Transfer |
| --- | --- | ---: | ---: | ---: | ---: |
| #1659 | Per-file SFTP control | 100 ms | None | 6.075 | 140.428 |
| #1676 | Tar over SSH | 100 ms | None | 5.151 | 54.379 |
| #1675 | Tar over SSH | Direct | None | 1.972 | 53.766 |
| #1666 | Tar over SSH | 100 ms | 5 MB/s | 5.429 | 53.398 |
| #1673 | Tar over SSH | 100 ms | 2 MB/s | 4.974 | 74.258 |
| #1671 | Tar + gzip | 100 ms | 2 MB/s | 5.463 | 72.347 |
| #1672 | Indexed SFTP pack | 100 ms | 2 MB/s | 4.990 | 75.066 |

The uncapped transfer improved 2.58×, or 2.46× including discovery. The control used the previous build and the same sample. The proxy echo medians were 102.78 and 102.92 ms. The proxy read buffer was reduced from 64 to 16 KiB during diagnosis. Smaller RTT differences between single runs may be noise. Gzip reduced 123,115,520 tar bytes to 117,383,551 (4.66%). The measured saving of 1.91 seconds at 2 MB/s is too small to justify another setting. Gzip and indexed packs are benchmark-only.

Earlier stream attempts encountered a rejected hash, closed streams and SSH remote-window timeouts. The cause of intermittent disconnects remains unresolved. Attempts #1660–1665 and #1667–1670 were discarded. #1674 finished SFTP in 341.725 s at 2 MB/s after reconnecting and switching to serial recovery. Exclude it from the clean comparison. #1677 switched from packed reads to SFTP and correctly failed the benchmark's mode check. No clean uncapped pack result or WSL-to-phone result was obtained. Both debug editions built, ARM native libraries were present, the architecture check and eleven focused tests passed. The switch was exercised through the controller, not UI automation.

#### Storage and transport controls

In #1679, a direct tar transfer took 52.737 s. The 500 catalog saves occupied 24.666 s (including 10.912 s in preference commits), and library lookups and inserts took 16.357 s. These calls were sequential in the tar path and accounted for 77.8% of elapsed time. Thermal status peaked at zero during one-second sampling. A separate check reported 19 GiB free. These observations support batching local persistence as the next experiment. They do not identify the cause of a network stall.

Windows reported USB High Speed with SuperSpeed capability. #1681 and #1682 sent 122,735,993 deterministic bytes from RAM directly through the USB tunnel with no simulated delay or bandwidth cap. The standalone phone sink hashed the bytes without creating books. TCP took 4.792 s for payload (4.801 s overall) and bare JSch took 4.358 s (4.656 s overall). Both digests matched. The tests establish headroom on this cable. They are single samples, not a comparison of encryption costs.

#### Batched download persistence

Doxa commits up to 32 verified downloads per Room insert and catalog save. Opening a book flushes immediately. The coordinator drains the final partial batch even on a transfer error or cancellation. A concurrent local import keeps its row and reading state. Only newly inserted IDs receive verification marks. Room and preferences remain separate commits. Process death before a flush can leave unregistered files, and interruption between commits can leave unverified rows.

Pixel 8 Pro Test, Libre Debug, same 500 Gutenberg books (122,735,993 bytes), uncapped tar over SSH, 50 ms added in each direction. Room ran in memory and files and preferences used app-private internal storage.

| Run | Catalog discovery | Transfer | Total | Catalog saves |
| --- | ---: | ---: | ---: | ---: |
| #1676 per book | 5.151 s | 54.379 s | 59.530 s | 500 |
| #1685 batched | 5.049 s | 28.541 s | 33.590 s | 16 |

The repeat measured 103.28 ms median proxy RTT, one login, 500 verified hashes and thermal status zero. Transfer was 1.91× faster in this pair of runs. Catalog saves took 1.777 s including 0.266 s in preference commits. Room calls took 1.165 s. The test also verified a conflicting insert preserved the original title while a new row succeeded outside the timed interval. Exclude #1684 because SSH timed out waiting for window space after 81,735,680 tar bytes and recovered over ordinary SFTP. The intermittent stall remains unresolved.

#### SSH stalls and receive window

Repeat the same uncapped, batched 500-book fixture with 50 ms delay each way over USB reverse forwarding. JSch 2.28.9 advertises 1 MiB by default and sends more credit below half the window. Doxa now advertises 4 MiB for SSH tar channels before connecting. This leaves about 2 MiB of credit while an update travels. The bounded packet queue stays at 64 entries. The benchmark uses dedicated platform threads for the TCP relay.

| Pixel Test run | Host and relay | Window | Discovery (s) | Transfer (s) | Logins |
| --- | --- | ---: | ---: | ---: | ---: |
| #1687 | Windows virtual threads | 1 MiB | 5.277 | 28.623 | 1 |
| #1688 | Windows virtual threads | 4 MiB | — | Stalled, discarded | 3 |
| #1689 | Windows dedicated threads | 4 MiB | 5.392 | 12.076 | 1 |
| #1690 | Windows dedicated threads | 4 MiB | 5.018 | 12.068 | 1 |
| #1691 | Windows dedicated threads | 4 MiB | 4.995 | 12.114 | 1 |
| #1692 | Windows dedicated threads | 4 MiB | 5.016 | 11.905 | 1 |
| #1693 | WSL ext4 dedicated threads | 4 MiB | 5.450 | 11.801 | 1 |

In #1688 the Windows relay received 4,379,652 bytes and finished writing 2,640,716 toward ADB. Its downstream queue stayed full at 128 packets while the reverse direction still moved. The Android SSH reader waited in socketRead and the tar consumer waited on an empty queue. The SFTP fallback also stopped forwarding with 27 packets pending. We stopped the server after the fallback stalled. This localizes the observed blockage to the downstream relay and tunnel. It does not distinguish a JVM wakeup issue from ADB backpressure or prove that all earlier stalls had that cause.

With dedicated threads, four consecutive Windows runs verified 122,735,993 bytes and 500 hashes each with no fallback or reconnect. Median transfer was 12.072 s (10.17 MB/s), 2.37× faster than #1687 with both changes. Proxy median RTT was 102.81 ms. WSL measured 100.98 ms and used a local standard I/O bridge to Windows, so its timing is a cross-check only. No wireless transport was tested.

The loopback suite also exposed two recovery races. A socket reset can precede the JSch disconnected flag. A journal listing can return a missing-file error while another writer renames a temporary entry. Reuse bounded download recovery for socket resets and retry that listing once from scratch after confirming the directory still exists. The suite passed three consecutive forced reruns.

#### Matched transfer controls after batching

Same Pixel and 500 files, one uncapped Windows server, dedicated relay threads, 102.37 ms median proxy RTT. Each row passed all hashes with one login and 16 saves. Transfer includes the controller and local persistence. Each configuration ran once.

| Run | Transport | SSH window per channel | Added RTT | Discovery (s) | Transfer (s) |
| --- | --- | ---: | ---: | ---: | ---: |
| #1695 | SFTP | 2 MiB | 100 ms | 5.232 | 124.031 |
| #1696 | Tar | 4 MiB | 100 ms | 5.156 | 12.463 |
| #1697 | SFTP | 16 MiB | 100 ms | 4.928 | 123.481 |
| #1698 | Tar | 16 MiB | 100 ms | 4.982 | 10.410 |
| #1699 | SFTP | 2 MiB | Direct | 1.034 | 19.839 |

Switching on tar at the shipping window sizes cut transfer time by 90% (9.95× speedup). SFTP changed by less than 0.5% with a larger window. Direct SFTP bypassed the delay relay and retained the USB tunnel. Its much lower time points to per-file round trips. The 16 MiB build was experimental. The default windows remain unchanged pending repeated tests and memory measurements.

#### Large single-file control

One 194,156,700-byte EPUB, uncapped Windows server, 102.22 ms median proxy RTT. Every run used a fresh login, the same 2 MiB channel window, a single channel and an Android in-memory SHA-256 sink. All digests matched. Total includes SSH setup. These controls exclude catalog, Room and local file writes. The SCP control invokes OpenSSH in original SCP source mode and is benchmark-only.

| Run | Method | Payload (s) | Total (s) | Payload MB/s |
| --- | --- | ---: | ---: | ---: |
| #1700 | SCP | 20.497 | 21.941 | 9.47 |
| #1701 | SFTP, 64 outstanding reads | 24.538 | 26.220 | 7.91 |
| #1702 | SFTP, 4 outstanding reads | 171.740 | 173.371 | 1.13 |

Changing only the SFTP read queue increased payload throughput sevenfold to 84% of SCP. A single large file still needs many SFTP reads. Test a deeper queue for large downloads with a session-wide memory budget before changing the six-worker path. Small-file metadata requests remain a separate cost.

#### Single file with a 16 MiB SSH receive window

Same 194,156,700-byte EPUB and Pixel Test setup, 50 ms added each way, measured median proxy RTT 102.70 ms. Each mode used a single 16 MiB channel, one login and the same SHA-256 sink. Bare SSH streamed the staged file through a fixed exec command. All three digests matched.

| Run | Method | Payload (s) | Total (s) | Payload MB/s |
| --- | --- | ---: | ---: | ---: |
| #1704 | Bare SSH | 6.456 | 7.661 | 30.07 |
| #1705 | SCP | 6.911 | 8.443 | 28.09 |
| #1706 | SFTP, 256 outstanding reads | 6.791 | 8.845 | 28.59 |

SFTP reached 95% of bare SSH payload throughput and completed within 0.41 s of SCP including setup. Treat the small differences as inconclusive with one run each. Relative to #1702 the combined changes increased throughput 25.3×. The experiment does not isolate the two settings, measure multi-channel memory pressure or establish a benefit for many small files. Production defaults remain unchanged.

#### Tap to readable

Measure a remote-only library row through the first visible reader page on an uncached file. Keep the catalog on screen for both measurements. Cold means the authenticated SSH session expired and the saved connection details remain usable. Warm means the existing session is still alive. The test includes the verified file, on-disk library state and actual paginated reader launch. See the [Pixel procedure](https://github.com/fpqc/doxa/blob/c4c3a8f4729dc40e9350aa97ed6242bf0c46ed7e/cloud-library/benchmark/README.md#tap-to-readable-on-pixel-8-pro).

Pixel 8 Pro, Libre Debug, Windows SSHD over USB with 50 ms added each way (106 ms median echo RTT). The primary channel now negotiates a 16 MiB receive window and reserves input space for 256 outstanding reads at connect time. Only individual downloads use the deeper queue. The primary input buffer stays allocated while connected. Bulk reads retain depth four and secondary channels keep their original windows.

Each cell shows seconds from tap before and after tuning. One run per condition, with fresh app data and a verified file digest each time. A visible cover counts as the first page. Frame sampling takes about 50–70 ms, so the smallest book shows no clear change. Transfer rates varied between sessions, so cold minus warm includes more than login time.

| EPUB | SSH | Pixel queue IDs | Verified save (s) | First page (s) |
| --- | --- | --- | ---: | ---: |
| Gutenberg 53217 (250 kB) | Warm | 1715 → 1731 | 1.643 → 1.671 | 3.517 → 3.580 |
| Gutenberg 53217 (250 kB) | Cold | 1717 → 1733 | 4.902 → 4.844 | 6.848 → 6.802 |
| Gutenberg 48105 (2.02 MB) | Warm | 1719 → 1734 | 3.213 → 2.151 | 6.108 → 5.003 |
| Gutenberg 48105 (2.02 MB) | Cold | 1721 → 1736 | 5.947 → 5.114 | 8.825 → 8.050 |
| Re:Zero Ex05 (20 MB) | Warm | 1723 → 1737 | 21.375 → 3.092 | 23.500 → 5.262 |
| Re:Zero Ex05 (20 MB) | Cold | 1725 → 1738 | 25.881 → 5.278 | 27.894 → 7.383 |
| Re:Zero Arc 7 (194 MB) | Warm | 1727 → 1739 | 188.076 → 8.268 | 192.213 → 12.039 |
| Re:Zero Arc 7 (194 MB) | Cold | 1729 → 1740 | 213.733 → 11.125 | 217.372 → 14.889 |

**Follow-up for explicit downloads.** Evaluate starting low-priority pagination after a verified EPUB download that does not immediately open the reader. Reuse valid layout-specific caches and let a foreground open take priority. Invalidate stale results when the file, styles, fonts or viewport change. Measure the time from a 90% jump to the correct readable destination immediately after open, then repeat after idle preparation. Record the exact page count and pending pagination queue separately. A visible first page alone does not establish random access readiness.

#### Indexed storage experiment

The read-only experiment stores one raw immutable blob and a 24,000-byte index. Each record is a 32-byte content digest, big-endian 64-bit offset and 64-bit length. The SHA-256 of the index names both files. Validate offsets against the blob size and coalesce adjacent requested entries. Verify each book against the catalog before publication. The experiment assumes a single pack and does not replace loose objects or implement writer coordination or reclamation.

Warm host reads of all books (median of five, no hashing) took 194.0 ms loose versus 94.1 ms packed on NTFS, and 45.2 ms loose versus 72.1 ms packed on WSL ext4. Treat those as exploratory measurements. The systems used different storage paths, caches and environments, and a build was in progress. Reading every tenth book needed 11.66 MB in 50 ranges. Merging gaps up to 1 MiB within 4 MiB spans reduced this to 42 reads but fetched 18.02 MB. Keep adjacent-only coalescing for now. Evaluate smaller immutable segments on actual cover and annotation workloads before enabling any automatic pack writer.

## Target design

The [library redesign](../design/library-compact-rows.md) describes the interaction model. The following sections include planned behavior beyond the current checkpoint.

**Refresh the catalog automatically. Download book files on demand by default.** A reader can browse, search by title or author, organize shelves and see progress before downloading a book. Opening a remote title for the first time fetches the file and resumes at the saved location. Subsequent opens use the readable device copy, including in airplane mode.

### Transfer actions

Use the same controls in Small rows, Large rows, Grid and Shelves. Tapping an arrow transfers the file without opening the book, changing reading progress or selecting the row. The checkmark is the only passive symbol. Keep the selection mark on the cover.

Use the active Material theme’s **primary** color for the checkmark when the local copy matches the verified remote revision. Apply the [provider evidence rules](#managed-providers-and-guarantees) before treating an imported original as replaceable. Use the same neutral gray for local-only upload and remote-only download arrows. Both actions remain enabled. During transfer, keep the arrow gray inside a primary-colored progress ring.

| Trailing control | When shown | Behavior |
| --- | --- | --- |
| Up arrow | Untracked local file, with or without a remote library attached | **Upload to cloud** uploads the book or opens destination setup. Tap the row to read locally. |
| Down arrow | Online book without a usable device copy | **Download** saves the file. Tap the row instead to download and open. |
| Arrow inside a progress ring | Upload or download in progress | Keep the arrow pointing in the transfer direction. Tap for progress details. Repeated requests join the same transfer. |
| Checkmark | The readable local file matches the verified remote revision | Announce “Downloaded.” Give the checkmark no separate tap target. Tap the row to open. |
| Warning | Missing file, failed transfer, lost access or unresolved sync conflict | Tap to see what happened and choose Locate, Retry, Reconnect or Review conflict. |

Fill the ring clockwise by bytes transferred. Use an indeterminate ring until the total is known. Announce the title, direction and transfer percentage separately from reading progress. Keep the arrow visible through verification. If one copy changes, offer the arrow for the required update. If both change, offer conflict review. Keep a readable copy usable during updates and after a failed refresh. Losing connectivity alone leaves the last verified state intact. The checkmark describes the book file independently of reading progress and annotation sync.

#### Upload to cloud

For [Doxa Server](#m2--doxa-server), a completed transfer begins index verification. The receipt alone never changes the arrow to a checkmark.

* With a writable destination already selected, tap the up arrow to start the upload. If multiple destinations exist without a default, choose one. The same action in the selection sheet applies only to untracked local books.
* Without an attached remote, keep the same up arrow. Open **Library settings → Cloud Library** to connect a writable library, then return to the chosen titles and ask the reader to confirm **Upload to cloud**. Cancel leaves the files local. If the only destination is read-only, offer another destination.
* Reuse the upload queue even when **Automatically upload new books** is off. A manual upload leaves that setting unchanged. Save any returned remote identity immediately. Keep verification separate from the association. Show the checkmark and move to Downloaded only when the local file matches a verified remote revision. Track a transformed copy without offering a duplicate upload or silently discarding the local original. Sync later changes under the chosen source policy.
* When offline, queue uploads to an already chosen destination. Explain the connection requirement for downloads. On failure, keep the original intact and offer Retry. A missing or disconnected source for an already tracked book requires reconnection before creating any new remote copy.

### Library settings → Cloud Library

Configure sources and their storage policy here. Apply storage choices per device. Allow individual books in an on-demand source to be kept offline. Preserve explicitly configured mirrors and offline folders when upgrading.

Under **Advanced**, offer **Keep multiple formats per book** on Android, off by default. Explain “Keep more than one format of the same book on this device.” This controls [local storage](#android-format-selection) independently of which formats the reader can pick. Turning it off retains existing copies. Ask which to keep before a subsequent replacement. Never silently prune files.

| Mode | File behavior |
| --- | --- |
| **On demand** (default for new remote libraries) | Fetch on open or explicit download. Retain a reusable copy in Doxa’s cache. Under storage pressure, evict only replaceable copies that are closed and have no pending local changes. |
| **Keep offline** | Fetch the selected book or folder immediately, refresh changed files on sync and exclude them from automatic eviction. Show pending downloads until verified. |
| **Mirror** | Maintain a complete local folder and reconcile file changes in both directions. Require an explicit folder binding and write access for two-way changes. |

Only an explicit [permanent deletion](../design/library-compact-rows.md#permanently-delete) may delete the remote book. Never infer deletion from cache eviction, a failed scan, lost permissions or a disconnected server.

#### Automatically upload new books

Under **Library settings → Cloud Library**, offer **Automatically upload new books**. Default it to off. Show the helper text “Upload local files to the selected remote folder when you add them to your library.” Require a writable destination before enabling it and show the selected account and folder under the switch.

* Apply the setting to future local additions on this device. Leave existing books alone. Skip remote downloads, restored catalog entries and files already managed by a mirror.
* Keep the original readable while uploading. Queue offline additions across restarts and retry interrupted uploads without duplicating books or overwriting an unrelated file. Keep each queued upload bound to the destination chosen at import.
* Verify the remote copy before switching from Local to Downloaded. Preserve the original book ID, reading state and local file. A successful upload never makes a user-owned original eligible for cache eviction.
* If the reader disables automatic uploads, stop pending automatic transfers and keep the originals. Leave confirmed remote copies intact. Explain failures and offer Retry or a different destination.

### Deleting across destinations

Allow one default writable destination for new uploads. Changing it affects future additions only. Never use it to decide where to delete. Preserve each copy’s source identity even when identical content shares a Library row. Never replicate a deletion to another server merely because the bytes match.

Use the [simple warning](../design/library-compact-rows.md#zero-or-one-remote-destination) for a selection spanning at most one remote destination. Use the [copy picker](../design/library-compact-rows.md#multiple-remote-destinations) when two or more destinations are involved, including a batch of different books on different servers. Count known offline and read-only locations too.

Recheck permissions and revisions before acting. If the scope changed, return to review. For each book, finish all requested remote deletions before deleting its local file or reading data. Record successful removals by source and item so a stale catalog cannot restore them or delete surviving copies. If one request fails, keep the local file and reading data, report each outcome and retry only unresolved operations. Never convert a failure into a hide action.

Verify that adding five unrelated servers leaves the one-server confirmation unchanged. Then select a title on two servers, a mixed batch, and a title with a locked Calibre copy. Cancel each dialog and verify no changes. Simulate a second-server failure after the first succeeds. Confirm the local copy survives and retry targets only the failed operation.

### Visibility and deletion permissions

[Hide from library](../design/library-compact-rows.md#hide-from-library) is a per-device preference by default, available without write access. Store it separately from file availability, reading status, shelf membership and deletion records. For a Calibre connection, key it by stable account, server, library and book identity. Prefer the record UUID when available. A title edit, format change, refresh, restart or reconnect must leave it hidden. Another library’s copy stays visible. Hiding and unhiding make no server requests. Preserve the preference across incomplete scans.

Treat deletion as a separate capability from uploading or editing metadata. Calibre’s [Content server deletion handler](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/cdb.py#L120-L140) requires database write access and rejects users with per-library restrictions. Never probe permission with a delete request. If access is denied after confirmation, retain the local copy and reading data, update the displayed permission and show the same explanation. Check all selected items before any destructive operation. In the multi-destination picker, a locked copy remains visible and cannot be selected.

Only an explicit **Hide and remove from device** choice in the [Access Denied dialog](../design/library-compact-rows.md#permanently-delete) authorizes local removal. Hide the listed denied titles on this device and recheck each download against the **Remove downloads** rules. Remove only closed, replaceable downloads with a verified remote copy and no pending edits. Keep originals, mirrors and protected copies. Report any downloads retained. Preserve reading data and shelf memberships. Never send a remote delete or schedule an automatic download on refresh. **Undo** restores visibility and offers to download removed files again.

Test with two accounts on one library. Hide a downloaded book on the read-only account, refresh, restart offline, reconnect and unhide. Verify the other account still sees it and both copies retain their reading data. Check mixed selections, a permission revoked while the confirmation is open, and an offline server. Verify that denial alone and Cancel leave every file untouched. Choose the alternative and verify that only eligible downloads disappear, the titles stay hidden after refresh, and no remote deletion is queued.

### Data and provider behavior

* Keep a stable Doxa book ID across devices, renames and downloads. Bind it to a source ID, remote item identifier or mapped path, and remote revision. For SFTP, retain a mapping in the catalog so a rename can preserve identity. Flag ambiguous matches for review.
* Sync titles, authors, cover references, shelf membership, tags, reading positions, bookmarks and highlights independently of book transfers. Queue offline edits durably. Merge independent changes on reconnect, preserve explicit deletions and surface competing edits when they cannot be resolved safely. A file refresh must preserve newer reading state.
* Keep local URI, verified revision, storage policy, transfer progress and failures on the device. Verify a staged download against the requested revision and available size or hash before replacing a good copy. Keep interrupted transfers retryable. Never open a partial file.
* Use one provider interface for listing changes, fetching a revision and publishing supported changes. Delegate catalog ownership and verification to the appropriate track. Expose read-only sources explicitly and keep unsupported writes local. The reader receives a local document and book ID.

### Existing code and migration

Episteme’s `BookMetadata.toRecentFileItem()` already permits metadata without a local URI. `MainViewModel.downloadBook()` can download on open, but full sync also retries missing content automatically. Gate those paths by storage policy so an intentional eviction survives the next sync. Track remote origin separately from `isAvailable` and `isDeleted`. A missing local file alone cannot establish a remote source.

The existing `CloudFolderMaterializationMode` values describe whole roots. Reuse the manifest from `CLOUD_ONLY` for browsing and add per-book fetching and cache state. Preserve `KEEP_OFFLINE` and `LOCAL_MIRROR` behavior. Keep cached files outside the mirrored folder scan. The Android OSS Drive repository is a stub, so this design does not assume working Drive access.

### Cloud Library checks

1. On a fresh device, sync a mixed library. Confirm that catalog refresh alone fetches no on-demand book files. Verify the text-only filter options and the mockup counts of eight total, three Local, three Online and two Downloaded.
2. Open one remote title twice during transfer. Verify one download, one open, the correct saved position and an offline checkmark. Reopen in airplane mode.
3. Remove the download, restart and sync twice. Verify the arrow returns, the file stays absent locally and a second device retains the book and reading state.
4. Interrupt an update, lose access to a folder and reconnect. Verify the last good copy remains readable and no remote deletion occurs. Check that offline edits survive.
5. Exercise offline retention, mirror conflicts and a read-only source. Verify that only replaceable cached books are evicted and each error offers a usable recovery action.
6. Import with automatic uploads off, then on while offline. Restart, reconnect and verify exactly one upload for the second book. Confirm the Local and Downloaded results change only after verification.
7. With disposable books, test single and mixed selections. Cancel permanent deletion and verify both copies and annotations survive. Confirm it and verify that files, bookmarks and annotations disappear across devices. Check a blocked deletion, an interrupted batch and retry.
8. Tap the up arrow without a remote, cancel setup and verify no upload. Connect a writable destination and retry with automatic uploads off. Verify the up arrow remains inside the ring until verification. Repeat with a mixed selection and check that only eligible books upload once.
9. Tap the down arrow and verify the download ring surrounds a down arrow. Confirm the book stays closed, its reading position stays unchanged and the synced checkmark appears only after verification.
10. For M2, hold the index response after a successful upload. Confirm the up arrow stays visible and no duplicate upload occurs after restart. Release a complete matching index with metadata still queued. Verify the primary checkmark appears exactly once. Repeat with the [failure cases](doxa-server.md#conformance-checks-before-rollout).
11. For M1, test DOCX alone, EPUB plus PDF, MOBI plus PDF and unsupported-only records. Exercise row tap, arrow tap, alternate selection and cancellation. Check that no conversion request occurs. Interrupt a replacement and verify offline reopen of the old copy. Enable multiple formats, save both, switch offline and confirm separate positions. Disable the option and verify neither copy disappears.
