# Cloud Library v4 — Proposed amendments

[Cloud Library v4](doxa-remote-v4.md) is frozen as of Doxa 1.0.0. This document records proposals for later releases. It does not change the frozen contract or describe shipped behavior.

## Proposal 1 — Permanent deletion across the initiating profile

**Low priority, after the refactor.** This proposal applies only to a new, explicitly confirmed **Permanently delete** action by an Owner or Manager using Cloud Librarian. Hide, remove download, revoke access and disconnect keep their existing meanings.

### Confirmation and scope

> **Permanently delete this book?**
>
> This will remove the book from the shared library and delete your copies, including original files, bookmarks, notes, highlights, drawings and reading progress, from all your devices. Offline devices will delete their copies when they next sync.
>
> Other readers keep their copies and personal data. This cannot be undone.
>
> **Cancel** · **Permanently delete**

Show the book title, library and acting profile. For a batch, show the reviewed titles and count and bind approval to each exact generation. Cancel leaves all copies intact. A change of profile, library, generation or reviewed deletion scope requires new approval.

The library retires the confirmed generation when the helper publishes its tombstone. The initiating device applies the local deletion after verifying retirement. Other devices of that same profile apply it on the next successful authenticated refresh, even without opening the book. A disconnected or revoked device cannot receive the instruction until it reconnects with valid access. Never report that every device has finished based on the server response alone.

### Evidence required from Cloud Librarian

The proposed approach extends the existing helper. The current [grant journal](../../tools/doxa-remote/src/store/gate.rs) records the authenticated profile in `issuer.json`. Operation status is bound to the original grant and access revision. The [inventory](../../tools/doxa-remote/src/store.rs) exposes no profile attribution, and the [tombstone](../../tools/doxa-remote/src/store/lifecycle.rs) contains a client-supplied `deviceId`. None of the current client-visible results proves that a different device of this profile authorized deletion everywhere.

- Negotiate support before showing the new confirmation. Bind an explicit profile-wide deletion flag to the canonical confirmed scope. Persist that decision with the immutable operation intent under the library lock before publishing the tombstone. Derive the profile solely from the authenticated issuing grant. Keep the shared tombstone format unchanged.
- Provide a paged, read-only result for the caller's own confirmed retirements on refresh. Bind each result to the authenticated library and root, book hash, retired generation, operation and tombstone digest. Validate the journal, scope, issuer and actual retirement together. Include committed retirements with physical cleanup pending. Exclude uncommitted intents and aborts. Do not expose other issuers, accept a requested profile, or loosen existing status and finalization checks.
- Preserve the evidence across grant changes, interrupted responses, repeated deletion and re-add cycles. Support a still-authorized device on the same profile after rotation or a role change, without granting write authority. Do not depend on the issuing device returning online. Do not limit results to the latest tombstone or recent operations.
- Older confirmations never authorize deletion on another device. An older helper cannot support the new promise. Missing, inconsistent or unavailable proof leaves local files and edits intact. Defer affected work and report uncertainty rather than inferring consent from a missing row, matching bytes, a device ID or a timestamp. Personal SFTP and withdrawn fallback cannot originate this operation.

### Local reconciliation

1. Process pending retirements before uploads, automatic imports or reading-data delivery for the affected book. Persist a retryable record per profile, library and generation before dropping its local mapping. Recheck identity after reconnect and before each destructive step. Replaying a receipt must be harmless.
2. Delete all Doxa-associated copies of that generation on the initiating profile's devices, including independently imported originals and managed downloads. Verify the local association and current file identity before removal. Never search storage for unrelated duplicates. A reused path, changed file, shared original with another reader's binding, or ambiguous ownership requires review. Never delete a replacement generation, even with identical bytes.
3. Remove the initiating profile's corresponding local reading data, unsent edits, pending transfers and shelf memberships. Prevent stale queues and restored checkpoints from republishing the retired generation. A re-add starts fresh for this profile. Retained server history stays inaccessible to the replacement generation. This change makes no promise of physical erasure from server archives or backups.
4. If storage permission, provider approval or file availability prevents removal, show the affected item and offer the required local action or retry. Keep the pending deletion separate from upload eligibility. Do not claim success or retry against a different file.
5. Preserve every other reader's local books, originals, annotations, position and unsent edits, including those of other Owners, Managers, Friends and Guests. Stop syncing to the retired generation. Existing live-generation shelf and re-add rules still apply. Reconnecting another reader's history to a replacement is a separate decision.

### Acceptance tests

- Repeat with an Owner and a Manager. Confirm on phone A while tablet B is offline with edits. B refreshes without opening the book, applies the deletion before queued work and cannot resurrect the old copy. Verify both imported originals and managed downloads.
- A different reader with the same bytes keeps the file and personal data. Switch profiles on B before refresh. A Guest's local annotations survive. Test shared files, changed paths, denied permission, retry and a crash halfway through local removal.
- Re-add identical bytes before B reconnects, then retire and re-add again. Verify every applicable old receipt, preserve the latest generation and start it without the initiator's old history. Repeat after key rotation and after the issuing device is lost.
- Cover cancellation, old helpers and confirmations, missing or conflicting evidence, aborted operations, lost replies, cleanup pending, duplicate pages and access changes. Verify that no other profile can cause a local deletion by supplying a profile or device identifier.
