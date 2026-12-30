# doxa-server and the Cloud Library protocol

Draft v1 · [Managed provider M2](library-synchronization.md#m2--doxa-server) · [OpenAPI contract](doxa-server.openapi.yaml)

A reader taps Upload once. The server keeps the exact original and publishes a downloadable record. **Doxa shows the checkmark only after a fresh index read confirms that record and the local bytes still match.** Metadata extraction can finish later. This proposal covers one original per book and one library per base URL. It ships no server or Android provider yet.

## What Calibre already solves

Start with the existing M1 adapter for a Calibre library. Use the [Calibre experiment](library-synchronization.md#m1-experiment--calibre-9210-on-windows) as the baseline.

| Need | Calibre Content server | Doxa decision |
| --- | --- | --- |
| Add and identify books | [Add-book](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/cdb.py) runs import plugins, echoes a job ID and handles duplicates. | Keep Calibre's duplicate flow. A job ID alone cannot prove retry safety or original preservation. |
| Browse, extract metadata, serve covers | [Catalog](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/ajax.py) and [content](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/content.py) already do this. | Reuse those capabilities for Calibre. Add no custom search, taxonomy, editing, conversion or cover API in v1. |
| Recover a file | [Raw export](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/db/cli/cmd_export.py) returned the current stored format exactly in our test. Embedding changed that format. | A server promising immutable originals must retain them independently of editable formats. |
| Remove books | [Delete-books](https://github.com/kovidgoyal/calibre/blob/master/src/calibre/srv/cdb.py) operates on server book IDs. | Respect provider scope and permissions. Require a revision-aware tombstone for Doxa reconciliation. |

Use the same Android queue, identity bindings, catalog persistence and transfer UI for both providers. Before building a standalone daemon, test whether a Calibre companion can supply durable retry identity, immutable bytes and a consistent change feed. A companion may implement this contract alongside Calibre using supported APIs and its own storage. Never edit Calibre's database directly. Keep ordinary Calibre connections usable without installing a companion. Only advertise guarantees the implementation can maintain through external edits and deletions.

## Wire contract

Any implementation can serve the four operations below. Linux and SQLite are reference implementation choices. Use authenticated HTTPS with a bearer token, scoped to a library and principal. Serve UTF-8 JSON except for file bodies. Keep tokens out of URLs and logs. A client first reads the index to learn the stable library UUID, permissions and upload limit. A different UUID at the same URL requires explicit reconnection. Partition local state by provider, library and account.

| Operation | Behavior |
| --- | --- |
| `GET /v1/index` | Full snapshot. Supply `since` for changes or an opaque `cursor` for a subsequent page. Includes capabilities even when empty. |
| `PUT /v1/books/{id}` | Stream raw original with byte length, lowercase hex SHA-256 and format. Return a receipt after durable publication. |
| `GET /v1/books/{id}` | Stream the exact original. Verify length and SHA-256 against the selected index entry before exposing a download. |
| `DELETE /v1/books/{id}` | Require the selected digest and delete permission. Publish a tombstone and return its revision. |

### Upload and read-back

1. Persist a new random UUID and the local book binding, target, format, length and SHA-256 **before** sending bytes. Reuse this UUID for retries. Two books can share a digest. Use an immutable input or detect local changes before completion.
2. Tap the gray up arrow. Fill the primary ring by bytes sent. The server verifies the received bytes and commits a minimal live record plus its indexing job. A first PUT returns 201. Repeating the same ID, format, length and digest returns 200 with the original receipt. Serialize concurrent creates. Different content at that ID returns 409. A deleted ID returns 410 and can never resurrect a book.
3. Save the receipt and immediately request an authenticated index refresh from the last **fully applied** revision. While waiting, keep the up arrow inside an indeterminate ring and announce “Checking cloud library”. No second upload, manual refresh or full EPUB download is required.
4. Apply the entire snapshot or delta before evaluating the row. Require the same account and library, a watermark at least as new as the receipt, a live entry with the exact UUID, format, digest and length, plus `available=true` and download permission. Recheck the current local file against that digest. Only then atomically mark it verified, move it to Downloaded and display the primary checkmark. A provider may assert availability only for a readable, verified original.
5. If the response was lost, refresh first. A matching live entry for the persisted UUID proves publication even without a receipt. If absent and there was no receipt, retry the same PUT. After a receipt, retry reads with bounded backoff. A stale page, missing row, interrupted refresh or offline restart leaves verification pending. On timeout offer **Retry verification**. A mismatch, deletion or revoked access stops automatic retries and preserves the local copy. Never treat a pending upload as eligible for eviction.

For example, a phone at revision 41 receives this receipt.

```json
{"libraryId":"a930322b-ace9-453e-85ba-657e8be17602","id":"6a4ebed0-dc9c-4476-ad5f-9454d5b59018","revision":42}
```

The checkmark waits for `GET /v1/index?since=41`. This complete response qualifies if the local file still matches.

```json
{
  "libraryId":"a930322b-ace9-453e-85ba-657e8be17602",
  "revision":42,
  "permissions":["upload","download","delete"],
  "maxUploadBytes":1073741824,
  "entries":[{
    "id":"6a4ebed0-dc9c-4476-ad5f-9454d5b59018",
    "revision":42,
    "format":"epub",
    "size":189251,
    "sha256":"8920c32185106b53e7a87c101b7908193ce1ad00048ee77e0aa60f2fa2dbf4ae",
    "available":true,
    "metadata":"queued"
  }],
  "next":null
}
```

### Index consistency and deletion

Assign strictly increasing library revisions to visible commits. A full snapshot contains all visible live records. A delta contains the last state per changed ID in `(since, revision]`, including tombstones. Metadata, availability and removals advance the revision. A later tombstone wins over an earlier upload. Use a consistent snapshot across pages and bind cursors to its watermark, account and permissions. Return `next=null` on completion. Never silently truncate. Return 410 for expired history, invalidated permissions scope or an expired cursor. Discard partial pages and resnapshot. Never roll a client back to an older watermark. Use `Cache-Control: no-store` for authenticated index reads.

Deleting checks the supplied SHA-256 against the current record. Return 412 on mismatch. Commit the tombstone and revoke new downloads before acknowledging. Repeating the same authorized delete returns the same receipt. Keep a retired-ID fence even after compacting the change log. Doxa confirms the tombstone through the feed, or reconciles an expired feed against a full snapshot plus the delete receipt under unchanged permissions. Preserve the local copy on ambiguous results. Physical collection is separate. Disclose retention and backups before offering permanent deletion. Never remove a blob referenced by another record or active writer.

## Linux reference service

* Accept a systemd socket with `Accept=no` and run as an unprivileged service account. Terminate HTTPS at the service or a trusted reverse proxy with a private local socket. Keep a writable data directory separate from executables. Exit on idle only after requests and runnable jobs finish. A systemd timer must also wake the worker to recover interrupted jobs and run maintenance without a new client connection.
* Stream into private staging on the object filesystem. Enforce authorization, quota and byte limits before and during transfer. Reject incomplete or mismatched bodies. Flush the verified file, publish without overwriting under its digest, and sync the containing directory. Verify existing objects before reuse. Serialize publication and collection per digest.
* In one durable SQLite transaction record the stable ID, blob reference, receipt, initial index change and queued job. A crash before commit can leave an unreferenced blob. Reconcile it after a grace period and a locked reference recheck. A crash after commit is recoverable by UUID. Audit missing or corrupt blobs, publish unavailable state and block retrieval until verified repair.
* Lease jobs durably and reclaim expired leases. Parse a read-only copy with bounded CPU, memory, archive expansion and no network access. Commit title and authors or a failed metadata state as a new revision only if the same live record still exists. A failed parser leaves verified originals downloadable. Never let a late worker undo deletion.

## Conformance checks before rollout

* Run the example on a second client starting with an empty library. Verify the byte-identical download and stable local reading identity. Pause the parser, then fail it. Neither event should prevent matching a published original.
* Interrupt before file publication, before database commit and after commit before response. Retry concurrently. Expect one record and one initial job. Reap only unreferenced staging or objects.
* Delay the matching row to page two, interrupt the refresh and restart Android. Assert no premature checkmark. Repeat with a stale snapshot, wrong library, changed local file, digest mismatch, missing blob and revoked download permission.
* Delete during indexing and during pagination. Expire a cursor, repeat the delete and replay the old PUT. Verify no resurrection. Two IDs sharing bytes must survive deletion of either one independently.
* Run these checks against any Calibre companion and standalone implementation before enabling the M2 guarantees.
