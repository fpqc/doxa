# Doxa Cloud Library v4

**Planned after the [Cloud Library interaction model](../library-compact-rows.md#cloud-library).** This proposal covers store schema 4 and its client and helper capabilities. The [v3 contract](doxa-remote.md#store-v3) remains in force until explicit upgrade. Keep v3 session credentials and manual restricted-key setup unchanged. Track each item separately.

## Upgrade from v3

- [ ] **Preflight and exclude writers.** Support upgrading a healthy v3 library without reimporting books. Require explicit owner approval, a verified backup, sufficient staging space and a consistent inventory. Drain pending writes on enrolled devices. Reconcile incomplete operations and verify the library UUID, schema and clean revision. Fence all writers, including older helpers and direct SFTP sessions, throughout conversion and cutover. A helper lock alone cannot do this. If exclusive access cannot be established, stop before changing the store. Never upgrade on open, rebuild or fallback.

- [ ] **Stage and verify v4 separately.** Keep the v3 source intact. Bind resumable checkpoints to its verified inventory and library UUID. Preserve original bytes and hashes, live generations, deletion fences, metadata overrides, covers and reading history. Establish the initial owner profile and confirm which v3 device histories belong to it. Stop for review on ambiguous ownership. Merge positions and event streams into one sidecar per profile and live book generation, preserving edit identities, conflicts and deletions. Never revive a deleted generation. Rebuild the catalog from authoritative shared records. Compare membership, hashes, metadata and reading state with v3 before activation.

- [ ] **Activate one writable store.** Require an interruption-safe cutover that retires the old writable endpoint before enabling v4. Keep the rollback copy outside the active root and inaccessible to library clients. Reject mixed layouts, stale grants and incompatible clients. Revalidate existing local bindings by library UUID and generation, preserving local books and unsent edits. Never replay unverified queued work. Keep sharing disabled until the owner verifies the upgrade and the helper advertises the required capabilities.

- [ ] **Exercise recovery.** Interrupt staging, verification and cutover. Resume only against the same verified source or restore the original before accepting writes. After v4 writes, require reconciliation before restoring an older copy. Test both transports, old-client reconnects, a re-added book, divergent offline edits and multiple devices. Verify no split writers, history loss or duplicate imports. Future schema changes must specify source versions, validation, recovery and an upgrade path. No v1 or v2 importer is planned.

## Roles and storage

- [ ] **Separate library roles from reading profiles.** A profile selects personal reading data. The server determines authority from the authenticated grant. Sharing a profile never upgrades a restricted key.

  | Role | Library access | Administration |
  | --- | --- | --- |
  | Owner | All library operations | Holds shell authority. Only an owner can terminate the library, administer the helper or change SSH grants. |
  | Manager | All helper operations for the assigned library, including upload, metadata edits, book deletion, verification, repair and catalog rebuild | A writable forced command bound to the library root. No unrestricted SSH key, interactive shell, arbitrary commands, forwarding or direct SFTP. |
  | Friend | Browse and download, sync progress, annotations, highlights and bookmarks in a personal sidecar | No other server changes. |
  | Guest | Browse and download through the guest policy below | No administration. Personal reading data stays local. |

  Offer **Manager** as a separate owner-issued grant. Issue a fresh restricted key without copying the owner credential or inheriting the owner profile. Apply profile isolation to manager requests, including low-level file and event operations. The shell owner can read any unencrypted sidecars on the server regardless of profile. Explain this trust boundary before syncing personal data.

  Treat **Terminate library** as a distinct, explicitly confirmed owner action outside the library helper commands. Deleting individual books, even the last book, leaves the library intact. Disconnecting a device or uninstalling the helper also leaves it intact. Test manager parity with owner library operations, including removal of the last book. Verify the server rejects attempts to terminate or replace the library, change grants, obtain a shell or bypass the assigned root with a manager key.

## Owner-only SFTP fallback

- [ ] **Restrict multi-user SFTP fallback to the full owner.** This rule takes precedence over general mode switching and rebuild instructions once sharing is enabled. Require a verified owner SSH credential with SFTP rights and explicit confirmation. A shared owner profile alone grants no fallback rights. Provision Manager, Friend and Guest with helper-only forced commands that reject the SFTP subsystem on the server. If the helper becomes unavailable, pause those connections and retain pending changes under their original grants. Never retry with saved owner credentials or replay their queues as owner. Preserve existing single-user SFTP support.

  Treat the helper as the sole write authority while sharing is active. Never enable SFTP writes alongside it, even for the full owner. A timeout, failed capability probe, unavailable path or missing executable is not proof of exclusive access. Fail closed and keep changes pending.

  **Owner shutdown and fallback.** Bind every outside grant to a common server-controlled entry point. Removing it must deny new outside access across all helper versions. Normal upgrades must not bypass that gate. Before enabling owner SFTP writes, withdraw all entry points, stop new helper work, drain or fence in-flight writers, and verify exclusive owner access and a clean revision. Require an explicit owner handoff. Reconcile interrupted operations before resuming ordinary writes. A plain unlink cannot stop running processes or revoke unrelated shell or SFTP credentials. Do not silently restore prior grants on reinstall. Preserve the profile, device key and pending work when a connection pauses.

  Test that a live helper blocks owner fallback, including a stale SFTP session. Simulate a network partition, an older helper path, an in-flight write during withdrawal, and a stale device after reactivation. Confirm no overlap of write authority, no outside access after withdrawal and no automatic fallback or grant revival. A client-only mode selector cannot enforce these guarantees.

  Keep shared records, lifecycle evidence and catalog inputs separate from personal data. Place the profile directory above book and generation directories so the client can address the bound owner subtree directly. Rebuild the shared catalog from shared inputs alone. Restore personal state separately from only the current owner profile. Never list the profile parent, enumerate readers under each book, or filter a global scan after retrieval. Apply the same scope to repair, retries and recovery after interrupted publication. Preserve other profiles untouched and never publish personal data in the shared catalog.

  Keep personal updates independent of the shared catalog revision so another reader saving progress cannot restart a rebuild. Target work proportional to shared records and owner data, independent of other profiles. With a fixed library and owner history, repeat cold rebuilds with zero, one and many other populated profiles. Trace SFTP requests and bytes, assert no access to other profiles and no growth in listing or scan work. Verify identical shared results and owner history even with corrupt or inaccessible foreign sidecars. Test helper loss and reconnect for every role, including direct SFTP refusal for restricted keys.

## Personal reading data

- [ ] **Protect personal reading data before issuing invitations.** Initially guests browse the shared catalog and download books. Keep their progress, bookmarks and annotations on their device. Explain this in **Join library**. Never queue these changes for cloud upload. Keep guest caches and pending work separate from owner sessions even for the same library UUID and SSH account.

  Existing read-only access still permits reads. Require a guest capability enforced by the helper that exposes only shared book content and public catalog data. Exclude personal sidecars and derived reading data from every response, including raw reads, directory listings, scans, hashes, events, status and catalog projections. Refuse sharing on older helpers. Test with an owner and two guests, including direct requests for known private paths and switching roles offline.

- [ ] **One personal sidecar per profile and book.** For each live book generation, store progress, annotations, highlights and bookmarks together in one file shared across the devices of that profile. Keep per-device sequences, edit identities and deletion records inside the file. This planned layout supersedes separate position files and event segments for profile sync. Specify versioning and migration of existing owner data before enabling it. Never attach prior history to a re-added book automatically.

  **Friend** grants the shared reads of Guest plus read and update access to only the personal sidecars of the authenticated reader. Keep all other server state read-only. Require explicit helper support. Derive the stable profile from the authenticated server grant, validate the library, live book generation and personal data schema, and refuse arbitrary paths or generic writes. Only an owner can bind a replacement key to an existing profile. Explain in **Join library** what syncs and that the shell owner can inspect it.

  Atomically replace the file only if its revision still matches. On conflict, fetch the current file, merge in Kotlin using the existing reading-data rules and retry. A position update must preserve concurrent annotations, highlights, bookmarks and deletions.

  Test two friends and a guest on the same book. Sync all four data types across two authorized devices, including concurrent offline edits and retries after a lost reply. Verify only one personal file changes. Reject cross-profile reads and writes, stale generations, pending uploads after downgrade and attempts to change books, shared metadata, catalog or grants.

## Android enrollment and QR sharing

- [ ] **Remember a key on Android.** During initial setup the owner verifies the host and chooses **Load SSH key file** or **Paste SSH key**, supplying a passphrase if needed. Offer **Remember on this device** for either transport. Protect the imported credential with a non-exportable [Android Keystore](https://developer.android.com/privacy-and-security/keystore) key, hardware-backed where available. Persist only the encrypted credential and required binding metadata. Never save the passphrase. Keep the original key for recovery outside Doxa.

  Allow silent use or an optional biometric or device credential prompt once per app session. Unlock the credential in memory, clear it on session lock and pause protected background work while locked. Test reconnect without per-transfer prompts, explicit forget, key invalidation and reimport. Forgetting removes local access and does not revoke a server key.

- [ ] **Share owner profile by QR.** A full owner can enroll a trusted shared device into the same profile. Keep this separate from a read-only invitation. Bind the profile to a stable identity within the library. Multiple authorized keys can represent one profile. Enforce that binding on the server. A profile ID supplied by a client or QR alone never grants access. Define the binding and map existing owner sidecars before enabling this flow.

  1. Choose **Share owner profile** and confirm the profile, library and permissions after fresh authentication. Explain that anyone using this profile on the receiving device can see and change its synced data. Only a device with owner authority can enroll further devices. A restricted key sharing the profile cannot terminate the library or administer SSH.
  2. Offer a new device key bound to the existing profile for independent revocation, or **Copy my existing SSH key**. Use the authorized setup connection for new grants. Copy only exportable SSH credentials. Warn that an administrative key can confer shell access and that revoking a copied key affects every copy. Never export a device Keystore key.
  3. Scan inside Doxa and confirm **Join shared profile** with the profile name, pinned server, library and effective permissions prefilled. Apply the QR safeguards below. Verify the authorized profile before syncing. Protect the credential locally with the receiving device-specific Keystore key. Keep device settings and caches local.
  4. Both devices see and update the same progress, bookmarks and annotations through the existing merge rules. Test both key choices, offline edits and reconnect, key replacement without losing history, and independent revocation for distinct keys. Reject guest attempts to claim the profile. Cancelling must clean up unused new grants without revoking a pre-existing key.

- [ ] **Share library with the full helper.** Only an owner with SSH administration rights can issue or revoke SSH grants. Use the original setup SSH connection after explicit confirmation and verification of permission to manage the active authorized keys file. Never change SSH configuration through SFTP-only mode or a restricted helper key. Preserve unrelated entries and stop on conflicting edits.

  1. The owner chooses **Share library**, names the reader and chooses **Guest** (read-only) or **Friend** (personal reading data sync). Generate a fresh keypair on the owner device. Install the public key with a restricted forced command bound to the verified library root and selected role. Verify the restrictions before displaying the QR code.
  2. The reader scans once. Open **Join library** with the library name, server, role, sync scope and credential already filled in. Include the account, port, host fingerprint, library UUID and root in the invitation. Verify the pinned server and binding before accepting the library. The reader taps **Join library** without handling keys or passwords.
  3. For direct private-key transfer, scan inside Doxa. Treat the QR as a copyable credential valid until revoked. Discard the temporary owner-side private key when sharing ends. Never log invitation contents. For system-camera launch, reserve `doxa://` for a non-secret reference with separately authenticated, single-use redemption. Never put a private key or bearer token in a [custom-scheme link](https://developer.android.com/privacy-and-security/risks/unsafe-use-of-deeplinks).
  4. **Manage access** lists grants by name and fingerprint. Revoke only the selected entry. A replacement phone needs a new invitation through Doxa. A copied private key can still authenticate elsewhere, so require device-bound enrollment before promising enforced non-transferability.

  Test cancellation and cleanup of unused grants, changed pins, wrong libraries, denied shell and SFTP access, and revocation on reconnect without disturbing another guest. Explain that revocation cannot recall downloaded books or terminate existing SSH sessions by itself.
