# Cloud Library v4 — Final

This is the storage and access contract for Doxa 1.0, starting from [Doxa 1.0.0-rc1](https://github.com/fpqc/doxa/tree/f061ada7d99792b6a89892cf78525ee6a48dea1f). **Final** identifies the implemented design. Release validation is tracked [separately](../roadmap.md#cloud-library-checkpoints). For setup, start with the [Android guide](../guides/cloud-library.md).

| Identifier | Value | Meaning |
| --- | --- | --- |
| Library schema | `4` | Library header, profiles and shared metadata envelopes |
| Layout and encoding | `bundle1`, `1` | One immutable directory per published generation and canonical JSON |
| Access model | `users-v1` | A user holds a role. A device holds a grant. |
| SSH protocol | `1.0` | Request and response framing |
| Embedded records | `3` where specified below | Retained record and event encodings within a schema 4 library |

These versions are independent. A schema 3 **library** cannot be opened as a schema 4 library. A schema 3 **record** inside a valid v4 bundle is expected. Code under `cloudlibrary/v3` supplies shared primitives still used in v4. Never infer the store version from a package name or an individual record.

## Library identity and access

Doxa binds the connection to the SSH endpoint, pinned host key, account, absolute folder and library ID. The owner profile ID identifies the same reading history across transports. A profile ID, device ID, grant ID and library ID are distinct. An owner is the person with control of the SSH account. **Owner is not a fourth assignable role.**

| Capability | Guest | Friend | Manager | Full Owner device |
| --- | --- | --- | --- | --- |
| Browse, download and keep local copies | Yes | Yes | Yes | Yes |
| Read and update personal data on the server | Local only | Own profile | Own profile | Owner profile |
| Invite another device to the same profile | No | Yes | Yes | Yes |
| Upload, edit shared metadata and permanently delete | No | No | Yes | Yes |
| Create users, change roles, manage grants or transfer control between modes | No | No | No | Yes, with the Owner login |

A full Owner device has two independent keys. The restricted reading key has Manager rights on the owner profile. A library-only device on that profile has no unrestricted login. Administrative commands use the Owner key. An SSH account with unrestricted access can read the underlying files of every profile. Profile separation governs the restricted service and does not encrypt data from the host.

The gate binds the root, profile, grant and public-key fingerprint. Each request checks current authority, grant status, user status, role and access revision. Changing a role affects every device linked to the user. Refresh updates capabilities. An old queue cannot silently acquire a new writer identity or replay under changed authority. Revoking a grant leaves other grants intact. Revoking a user blocks that user's grants. Neither erases downloaded files or revokes a separate SSH login.

[Grant checks](../../tools/doxa-remote/src/store/gate.rs) · [User records](../../tools/doxa-remote/src/store/gate/users.rs) · [Android access binding](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileStore.kt)

## Enrollment

1. **First Owner.** Pin the server, authenticate once with a setup credential and authorize the phone’s hardware-backed Owner key. Confirm a fresh login with that key. A password or imported private key is temporary in this flow. Deauthorizing a setup public key on the server is a separate choice. It leaves the source file and unrelated logins alone.
2. **Reading access.** Doxa installs the approved helper, establishes the owner profile and verifies a restricted reading key separately. Restricted entries belong in Doxa’s managed section. Full SSH keys stay outside it. Keep an independent way to recover the shell account.
3. **Another reader or library-only device.** One scan supplies connection details, the host pin and a one-time credential. The invitation binds the destination user. The phone creates its own reading key, submits the public key and checks the resulting grant on a fresh connection. A submitted claim can consume the invitation even if the response is lost. Recover the exact claim if possible, otherwise issue a fresh invitation. Never infer success from a scanned QR.
4. **Another full Owner.** The first QR is a public challenge. The joining phone signs a response with its new Owner key and displays a return QR. The existing Owner scans it and approves full SSH access. The new phone verifies its login and provisions its own reading key. No permanent private key moves between phones.

The invitation lifetime is ten minutes. Expiry and cancellation prevent a new claim. Validity is checked on use. Physical key-file cleanup is separate from the authority to enroll. Hardware-backed Android Keystore is required for Owner and reading keys. The Owner key also requires a secure screen lock. Personal SFTP can use an existing file and does not edit SSH authorization files.

[Owner message trace](../reference/owner-enrollment-audit.md) · [Reader message trace](../reference/reader-enrollment-audit.md) · [Enrollment implementation](../../tools/doxa-remote/src/store/gate/enroll.rs)

### Recent invitations

**Invite device** and **Invite person** always open a new form. **Invitations** shows recent one-scan receipts on demand. The helper uses the existing library lock, receipt checks and enrollment maintenance, including expiry and exact temporary-line cleanup. Listing never issues a credential or retries an approved publication. Full Owner challenges stay on the phones. Direct assignment, manual recovery and full SSH authorization have no one-scan ticket to list.

| Command with empty `args` | Caller and scope |
|---|---|
| `invitations` | Active non-Guest reading grant with `expectedAccessRevision`. Only the exact issuing grant’s same-profile tickets. |
| `reader invitations` | Owner administration with `expectedRootId`. All Owner-sponsored invitations for other people in this library, shared across full Owner phones. The issuer is `admin`. |

Both require gated access. An invitation credential cannot list history. Return `libraryId`, `rootId`, `issuerId` and `entries`. Sort by descending `createdAtMillis`, then descending `invitationId`, and return at most 50 rows per scope. The bound limits the response only. Preserve older receipts. Each row carries `invitationId`, `profileId`, `createdAtMillis`, `expiresAtMillis`, the original `role` and `state`. Include `displayName` only for Owner-sponsored tickets and `grantId` only for confirmed tickets. Never return QR payloads, public key blobs or fingerprints in this list.

Show `issued`, `pending` and `approved` as pending. Only `confirmed` means accepted. A later revocation does not erase acceptance. Match the profile and grant against the current roster before opening device details. Show `expired`, `cancelled` and `disputed` separately. Check and cancel operations still use the exact invitation ID and original authority. An approved publication can be checked for completion but cannot be cancelled.

Retain the local recovery ID across a lost response. Absence from a bounded list proves nothing. Check the saved receipt before replacing its ID. A different recipient’s outstanding ticket may remain active if the server can list it. The limits of one active same-profile invitation per issuing grant and one Owner-sponsored invitation per recipient profile still apply. If listing is unavailable, keep individual recovery available and never substitute an empty history.

## Transport states

The authoritative `library.json` contains `schema`, `layout`, `encoding`, `libraryId`, `ownerProfileId`, `createdAtMillis` and `access`. Gated and withdrawn stores also bind `accessModel`, `gateId` and `rootId`. A handoff can add `authorityId` and `lastHandoffId`. Validate the exact header and binding before exposing files or writing anything.

| Stored access | Allowed path | Transition |
| --- | --- | --- |
| `personal` | Owner using ordinary SFTP, one writing device at a time | Finish pending work, install the approved helper and activate sharing on the same root and profile. |
| `gated` | Restricted SSH commands for everyday work. Owner SSH for administration. | Review the current roster and clean revision, stop other writers and authorize withdrawal. |
| `fallback` | Restricted grants are suspended. Owner fallback requires the matching withdrawal evidence and removal of the verified gate. | Reinstall the helper, recheck the withdrawal receipt, staging, roster and current clean revision, then explicitly reactivate. |

A lost connection, missing executable or failed capability check never authorizes fallback. Withdrawal and uninstall are distinct. Removing the executable leaves the library intact. A changed root, old receipt or unreviewed change stops the handoff. The owner can keep reading the same personal history without scanning another profile.

[Header validation](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerLibrary.kt) · [Handoff transitions](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerHandoff.kt) · [Fallback checks](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerFallback.kt)

## Storage and membership

All paths below are relative to the bound root. Derive paths only from validated identifiers. Original filenames and book titles are data.

| Location | Meaning |
| --- | --- |
| `library.json`, `lock`, `revision` | Identity, advisory publication lock and shared inventory token |
| `objects/<sha256>.<generationId>/` | Immutable `content`, `record.json` and optional `cover` |
| `lifecycle/<sha256>/<digest>.json` | Digest-linked retirement evidence |
| `staging/<operationId>/` | Unpublished bundle |
| `operations/<operationId>/` | Verification evidence, intent, receipt and, for gated work, issuer binding |
| `sidecars/<sha256>.<generationId>.json` | Shared metadata overrides |
| `profiles/<profileId>/` | Personal files only |
| `users/`, `grants/`, `links/`, `handoffs/` | User state, device authority, enrollment and handoff evidence as applicable |
| `catalog/` | Disposable personal-mode record snapshots |

The SHA-256 digest identifies the original bytes. The UUIDv7 generation identifies one lifetime of those bytes in this library. Re-uploading an already active file must not create a second membership or merge by title. Adding a retired file again requires a fresh generation linked to the predecessor tombstone. Old notes, positions and shelf references cannot attach themselves to the new generation.

**Add again.** An upload of retired bytes requires a fresh confirmation, including after automatic import. Cancel keeps the local copy. Approval applies to this connection, profile, file digest and deletion only. A retry of the retired operation cannot serve as approval. A fresh upload uses new operation and generation IDs. Keep prior reading history separate, even when recovering a lost commit response.

For a writer, each validated `scan` lifecycle row carries `sha256`, the deletion record’s `digest` and an optional boolean `head`. Cloud Librarian and personal SFTP mark exactly the terminal record in each nonempty chain with `head: true`. This is derived from predecessor links. Order, timestamps and filenames cannot establish the head. An older helper that omits the flag is usable for a single deletion only. A missing or ambiguous head, a conflicting or live membership, or a revision change during the scan stops the operation. Refresh and update the helper if necessary.

Recheck the approved digest before upload. Set `predecessorTombstoneDigest` on the fresh record and its publication scope. The writer still validates the current chain and revision at commit. The scan hint grants no authority and changes no stored file.

The immutable schema 3 record binds the library, generation, digest, length, format, original name, import time, provenance, metadata, extraction status, predecessor and optional cover information. The importing client extracts metadata. The helper verifies bytes without parsing the book. Editing metadata changes overrides. Exporting the original preserves its bytes. No metadata embedding or replay transform runs in this release.

### Publish and recover

1. Stage content, record and optional cover under one operation ID. Check declared lengths, digests, end of stream, record bindings and verification evidence. A staged file has no membership.
2. Before publication revalidate the issuer, live generation, predecessor and expected clean revision. Serialize helper publication under the library lock. Persist the exact intent and mark the inventory dirty before changing membership.
3. Publish the verified bundle with a single directory rename. Persist a receipt and complete the clean revision transition. The helper syncs files and directories at publication boundaries. Plain SFTP provides neither the helper lock nor equivalent directory durability. Only one writing device may operate in SFTP mode.
4. Treat a lost response as an unknown outcome. Reuse the same ID and scope for status. A matching receipt or independently verified committed state can settle an interrupted operation. Finalization must not start new work. Never reuse an operation ID for different bytes. An aborted attempt needs a fresh ID.

The revision is the length of `revision`. Even is clean and odd means interrupted or in progress. Do not accept an inventory across a change, regression or unresolved dirty token. A revision is an invalidation signal, never proof of matching content. A profile or metadata replacement can leave it unchanged.

Delete only the confirmed generation and scope. Publish retirement evidence before removing the approved bytes. A tombstone wins over stray files. Preserve ambiguous evidence, block unsafe writes and report leftovers. There is no scheduled garbage collection. A damaged record requires corroboration from publication history, lifecycle and actual content. A filename alone cannot restore membership. Keep independent originals until remote verification succeeds.

[Publication](../../tools/doxa-remote/src/store.rs) · [Lifecycle](../../tools/doxa-remote/src/store/lifecycle.rs) · [SFTP provider](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/SftpProvider.kt)

## Personal data and shared edits

The gate derives the profile from the authenticated grant. A client never selects a peer’s profile in the request body. Ordinary SFTP addresses only the bound owner profile. In either mode, identity includes the library and, for book data, the digest and generation.

| Logical file | Scope and contents | Maximum encoded size |
| --- | --- | ---: |
| `bookshelves.json` | One per profile. Shelf definitions and generation-specific membership. | 8 MiB |
| `progress.json` | One position per installation, with a precise locator and sequence. | 256 KiB |
| `notes.json` | Bookmarks, highlights, note versions and non-ink annotations. | 8 MiB |
| `ink.json` | Drawing annotations. | 32 MiB |
| `visibility.json` | Personal hide and show events. | 1 MiB |
| `metadata` | Overrides for everyone, stored in the shared sidecar path. | 8 MiB |

Shelves live directly under `profiles/<profileId>/`. The four personal book files live under `profiles/<profileId>/books/<sha256>/<generationId>/`. Envelopes include `schema`, `libraryId`, `kind`, `revision`, `payload` and `payloadDigest`. Personal envelopes include `profileId`. All except shelves include `bookHash` and `generationId`. The digest covers the canonical logical payload. An absent file and a previously observed file that disappeared have different meanings. Never replace the latter with empty local data.

### Synchronization and conflicts

- Save locally before sending. Opening a book pulls updates, leaving it sends pending edits, and manual refresh reconciles both ways. A newer remote position can be offered after local opening. Guest edits stay local. Keep the last verified value and pending events together across interruption.
- Read the current envelope, check identity and revision, merge in the client and conditionally replace using the observed revision and digest. Creation expects revision zero and a null digest. A successful change advances the file revision. On contention, reread and merge within the bounded retry loop. Preserve unresolved edits locally. Never infer acceptance solely from a closed channel.
- Position slots retain the highest sequence for each device. Equal sequences with different bytes conflict. Among current slots, choose the greatest update time and then device ID. A location is meaningful only for its original generation.
- Deduplicate identical events. Reject conflicting identities or incompatible histories. Sequences can span files. A gap in one file alone does not establish loss. Non-text fields use update time, device ID, event ID and digest in that order. An equal-time deletion wins. A strictly newer edit can revive the item.
- A note edit names the versions it supersedes. Concurrent heads remain visible until an explicit resolution supersedes the selected versions. Keep independent highlights distinct even when the locators match. Join note and ink histories before projecting related annotations.
- Project shelf membership only for live generations. A removal wins a tie with an addition. Hiding a book affects visibility for that profile, never global membership.

**Notes storage.** A small head commits the ordered immutable chunks and inline tail. Chunks use `notes-<digest>.json` beside the head. The target seal size is 16 KiB, with a 272 KiB bound per chunk, up to 512 chunks and a 64 KiB head. Validate the reconstructed logical envelope against the 8 MiB limit and its digest. An existing notes file supports upload of additions over the gate. The request binds the transmitted length and SHA-256 as well as the expected complete result length and SHA-256. Publishing a chunk alone changes no visible state. Only notes support that delta operation.

[File encoding](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileFile.kt) · [Reconciliation](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileSync.kt) · [Reading data](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ReadingData.kt) · [Merge order](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/EventHistory.kt) · [Shelves](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/Shelves.kt) · [Chunk format](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/NotesLayout.kt) · [Helper validation](../../tools/doxa-remote/src/store/profile.rs)

## Discovery and verification

- A clean inventory revision scopes the bundle listing. Consume all pages and recheck the revision before accepting a scan. A stable bundle revision does **not** prove that metadata, progress, permissions or shelves are unchanged. Validate the relevant files separately. Never use modification time as evidence of membership or intact bytes.
- Gated discovery uses authorized inventory and file operations. Personal SFTP can use validated record snapshots in `catalog/current` or `catalog/alternate` and cached records. Neither the restricted gate nor the withdrawn fallback uses those personal snapshots. Missing or invalid cache data must be recoverable from authoritative files.
- **Rebuild catalog** recomputes the listing from the records, lifecycle and shared edits. Keep the last useful listing if the scan is incomplete. **Verify library** inspects the underlying bytes. Verify can require downloading every file over SFTP. Neither action authorizes deleting leftovers or restoring retired generations.
- For a damaged record, inspect the publication receipt, generation, predecessor, tombstone chain and bytes. Without sufficient evidence, surface a diagnostic. Explicit recovery as a new book starts a new generation. Never rewrite an immutable record to repair metadata.
- For a gated upload, compare the remote hash and length and confirm membership. For SFTP, a size check alone cannot establish byte identity. Verification reads back the file and hashes it. Show a verified download only for a matching managed local copy. Removing the download leaves the remote membership intact.
- Personal SFTP warns before an upload batch would exceed 1,000 live books. Confirming applies to that attempt. This is a client recommendation, not a schema limit.

[Catalog projection](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ProfileSync.kt) · [Record snapshots](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/SharedCatalog.kt) · [Transfer checks](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/LibraryClient.kt) · [Reader controls](../guides/cloud-library.md)

## Helper protocol

The SSH helper runs on demand. The Android client verifies the bundled executable before an authorized install. Account administration, restricted reading, invitation login and the SSH key utility are separate entry points. Only a reviewed account login can install the helper or change account-level access. The enrollment traces give the exact entry points and request shapes.

The executable accepts version discovery, account administration, the named SSH key transactions and complete device or invitation launchers. The invitation path is limited to enrollment. The [storage dispatcher](../../tools/doxa-remote/src/store.rs) requires a device grant and takes the library root from that grant. An empty launch, a root alone and the retired read-only switch are refused. A schema 3 library cannot be initialized in place. See the [packaged command checks](../../tools/doxa-remote/README.md#release-command-checks).

Protocol 1.0 is additive. Retain commands, field meanings and response semantics for old clients. Ignore unknown feature names. The inspection result advertises `features`. A missing list on known users-v1 builds implies only the original library, profile, recovery and handoff operations. An explicit list controls feature availability. A capability never confers authority. Preserve the same checks on grants, forced commands and roles. SSH key comments are descriptive. The managed block delimiters still define the section.

A full SSH session can coordinate a verified update using withdrawal and reactivation. Retain the reviewed architecture and digest of each compatible predecessor in the client. Avoid running unrecognized binaries or silently downgrading a newer server. Verify staged bytes before withdrawal and installed bytes before activation. A stale executable still fails the running-file check. The administrative `repair` operation binds the original gate identity, root, profile, revision and handoff to the replacement. Restricted commands cannot repair. Recheck users and grants before resuming. See [owner recovery](../guides/ssh-management.md#recover-the-owner-profile).

Each normal command uses a four-byte unsigned big-endian length and a UTF-8 JSON header of 1–65,536 bytes. Requests bind protocol `1.0`, request ID, command and command-specific fields. The SSH forced command supplies the root and authorization context. Mutating grant requests bind the expected access revision. Transactional book commands identify the operation independently of the request ID.

`stage` and profile `replace` carry the declared binary body after the header. A body-bearing reply declares its length. Consume the exact bytes and validate the digest. A streamed inventory has successive framed pages. Reject malformed or duplicate fields, unsupported versions, out-of-range integers, invalid paths, truncated bodies and unexpected trailing data. Canonical JSON orders object keys by UTF-16 code units, preserves array order and uses compact encoding. Numbers are integers with absolute value at most 9,007,199,254,740,991.

A response identifies the protocol and request, with `ok` and either `result` or `code` and `retry`. An unreadable request ID can yield null. `BUSY`, `IO` and `STALE` carry the retry hint. Reconcile the operation first. A hint grants no permission to repeat a destructive action against a changed scope.

[Request dispatch](../../tools/doxa-remote/src/main.rs) · [Wire codec](../../tools/doxa-remote/src/wire.rs) · [Gate client](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/Gate.kt) · [Client and integration tests](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/) · [Release checks](../roadmap.md#cloud-library-checkpoints)
