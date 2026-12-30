# Reader enrollment

**Cloud Library v4** · Android Libre · [Owner enrollment](owner-enrollment-audit.md) · [Setup guide](../guides/ssh-access.md)

**One scan links one phone.** The person issuing the invitation chooses the user. The server checks that user’s current permissions. The receiving phone chooses a device name and supplies its own reading public key.

> **Treat the QR as a temporary credential.** The code contains a one-time private key. Anyone with a copy could claim the invitation before the intended recipient. Keep the QR out of logs, screenshots and support tickets. The two-way Owner exchange uses a different format.

This is a source trace of the single-scan Android flow. Examples use placeholders, never real keys. For clarity, JSON is expanded and repeated roster reads are collapsed.

## Who can invite whom?

| Issuer | Destination | Command |
| --- | --- | --- |
| Owner with account access | New Guest, Friend or Manager | `invite reader` |
| Owner with account access | Existing non-owner user, including a Guest | `invite reader` |
| Friend or Manager | Another device on the same profile | `invite` |
| Guest | Cannot issue invitations | None |

An Owner can also link a reading-only phone to the owner profile using the same-user path. That phone gets no SSH account key. A Manager cannot create another person or give a device a different role.

## From invitation to reading

```mermaid
sequenceDiagram
    participant A as Inviting phone
    participant S as Cloud Librarian
    participant B as Receiving phone
    A->>A: Create one-time key pair
    A->>S: Register invitation and temporary public key
    S-->>A: Issued receipt and expiry
    A->>B: QR with temporary private key and server pin
    B->>S: Pinned SSH login using the temporary key
    B->>B: Create and save reading key
    B->>S: Enroll this device with its public key
    S->>S: Consume invite and publish grant
    S-->>B: Confirmed receipt
    B->>S: Fresh reading login and capabilities
    S-->>B: Current grant and user permissions
```

### What actually runs

The Android client sends **one exec string per request**. All command names in the following sections travel in the JSON header on stdin. The prefix is a four-byte big-endian byte count. The UTF-8 header uses canonical JSON, with a maximum length of 65,536 bytes. The client checks the reply protocol, request ID and result.

| SSH credential | Literal exec string | Who chooses the action? |
| --- | --- | --- |
| Owner key | `./.local/lib/doxa-remote/gate --admin` | Account login, subject to administrative checks |
| Existing reading key | `false` | Forced command for the existing grant |
| Temporary invitation key | `false` | Forced command for this invitation only |
| New reading key | `false` | Forced command for the new grant |

For restricted logins, OpenSSH starts the forced command in the matching public key entry. The client omits the root from the JSON header. The gate obtains it from the forced command. This flow never installs a helper, opens a personal SFTP session or invokes `--key-transaction`.

## 1 · Issue an invitation

The issuing phone saves a UUID for reconciliation and generates a temporary ECDSA P-256 pair. Only the **temporary public blob** is sent to the server. The two entry points use different authority.

### Owner inviting another person

The Owner phone checks the active gate, owner profile, root and clean revision. For an existing user it rereads `users` and requires the selected active user to match. The following example creates a new Friend.

```json
{
  "args": {
    "approved": true,
    "createProfile": true,
    "displayName": "Alice",
    "invitationId": "<invitationId>",
    "profileId": "<newProfileId>",
    "publicKey": "<temporaryPublicBlob>",
    "role": "friend"
  },
  "command": "invite reader",
  "expectedRootId": "<rootId>",
  "libraryId": "<libraryId>",
  "protocol": "1.0",
  "requestId": "<requestId>",
  "root": "<absoluteLibraryRoot>"
}
```

- **New person.** Android generates the proposed profile UUID. The server checks availability and reserves it in the receipt with access revision 1. Showing a QR does not activate the account.
- **Existing person.** Set `createProfile` to false. Send the live profile ID, display name, role and `args.expectedAccessRevision`. The server checks all four. This operation cannot change permissions.
- **Both.** The helper sets `issuerId` to `admin` and enables single-scan approval. The issuer checks those values and the returned identity.

### Friend or Manager adding a personal device

The existing phone signs in with its reading key and checks `capabilities`. The SSH command is `false`. The identity and role come from the existing grant and user record. Here, the revision belongs at the **top level**. The example assumes revision 3.

```json
{
  "args": {
    "approved": true,
    "autoConfirm": true,
    "invitationId": "<invitationId>",
    "publicKey": "<temporaryPublicBlob>"
  },
  "command": "invite",
  "expectedAccessRevision": 3,
  "libraryId": "<libraryId>",
  "protocol": "1.0",
  "requestId": "<requestId>"
}
```

The issuer ID is the signing device’s grant ID. The receiving phone must join the same profile. Guests may redeem an Owner-issued invitation but cannot use this path to issue one.

### Server publication and QR contents

The helper locks the library before the managed key file. It checks eligibility, existing invitations, key uniqueness and the limit of five active devices per user. It records `issued` in `links/<invitationId>.json` before installing this temporary line in the managed block of `~/.ssh/authorized_keys`.

```text
restrict,command="<home>/.local/lib/doxa-remote/gate --root <root> --profile <profileId> --invite <invitationId> --fingerprint <temporaryFingerprint>" ecdsa-sha2-nistp256 <temporaryPublicBlob> doxa-invite-<invitationId>
```

The phone checks the receipt and temporary fingerprint. The QR has three parts.

| Part | Contents |
| --- | --- |
| Length | Four bytes, big-endian, giving the header size |
| Canonical header | Schema 4, `accessModel=users-v1`, `autoConfirm=true`, role, isOwner, accessRevision, libraryId, profileId, rootId, root, account, host, port, hostFingerprint, issuerId, invitationId, expiresAtMillis, temporaryFingerprint |
| Binary payload | One temporary P-256 private key in PEM encoding |

The header is bounded to 2,048 bytes and the key to 512 bytes. Android consumes the ticket buffer when rendering or submitting it. Closing the display does not cancel the server receipt. The server gives an unclaimed invitation ten minutes.

## 2 · Claim the invitation

The recipient checks the frame, temporary key fingerprint and expiry, reviews the destination and chooses a device name. After confirmation the phone authenticates over SSH using the pinned host key and temporary credential.

Only after that login does Android create or resume a hardware-backed reading key. The phone saves its local identity before submission. The same Android hardware policy applies to Guest, Friend and Manager. The helper receives no hardware attestation.

**SSH exec** · `false` under the invitation line

**Stdin** · the new reading public key replaces the temporary public key in the request

```json
{
  "args": {
    "grantId": "<newGrantId>",
    "invitationId": "<invitationId>",
    "label": "Alice’s phone",
    "publicKey": "<readingPublicBlob>"
  },
  "command": "enroll",
  "libraryId": "<libraryId>",
  "protocol": "1.0",
  "requestId": "<requestId>"
}
```

The recipient cannot choose a different user or role here. The gate binds the authenticated temporary identity to the issued receipt and checks the issuer, current access revision, profile, candidate and expiry.

## 3 · Publish and verify

```mermaid
flowchart TD
    A["Issued invitation"] --> B{"Claim outcome"}
    B -->|Expired| X["Expired"]
    B -->|Candidate rejected| D["Disputed"]
    B -->|Accepted| C["Save approved candidate"]
    C --> E["Remove temporary SSH entry"]
    E --> F{"New user?"}
    F -->|Yes| G["Prepare pending user"]
    F -->|No| H["Install forced reading entry"]
    G --> H
    H --> I["Recheck eligibility and publish grant"]
    I --> J["Activate new user if needed"]
    J --> K["Save confirmed receipt"]
    K --> L["Verify with fresh reading login"]
```

The **approved receipt** fixes the candidate before the temporary entry is removed. The new line is a separate managed write. A line alone does not authorize access. The grant and user must also be active.

```text
restrict,command="<home>/.local/lib/doxa-remote/gate --root <root> --profile <profileId> --grant <newGrantId> --fingerprint <readingFingerprint>" ecdsa-sha2-nistp256 <readingPublicBlob> doxa-device-<newGrantId>
```

The app checks that the confirmed receipt matches the invitation, grant, fingerprint and label. It closes the temporary connection. With the reading key it requests `false` again and sends the following frame.

```json
{
  "args": {},
  "command": "capabilities",
  "libraryId": "<libraryId>",
  "protocol": "1.0",
  "requestId": "<freshRequestId>"
}
```

The client checks the gated library and root, profile, grant, fingerprint, active status, live role and access revision. A changed permission requires a fresh check. The QR does not freeze a user’s privileges. No second scan, manual fingerprint comparison or separate `confirm` request is part of this Android flow.

## Interrupted enrollment

| Observation | What to do |
| --- | --- |
| Local validation or key creation failed before submission | No claim was sent. Correct the local problem. The server may still have an unexpired invitation. |
| Candidate rejected during claim validation | The helper records `disputed` and removes the temporary entry. Issue a new invitation. |
| Connection lost after submission | Keep the new reading key. Check the invitation on the issuing phone and try verification on the recipient before creating another invitation. |
| Receipt is `approved` but publication was interrupted | Issuer status review can finish the same approved candidate. It cannot select a different key. |
| Permission changed or issuer revoked | Recheck the actual user and grant. Maintenance cancels ineligible open links. A prior confirmed receipt is historical evidence only. |
| Unclaimed code expired | The next link operation processes expired receipts and removes stale temporary lines. No polling job is required. |

**Recent invitations** uses empty `args` with the same envelope fields as the individual calls below. The Owner command `reader invitations` lists Owner-sponsored tickets across full Owner phones. The restricted command `invitations` lists only tickets issued by the authenticated reading grant. Both return up to 50 [receipt summaries](../specs/doxa-remote-v4.md#recent-invitations). A missing row cannot establish the outcome of a lost reply.

**Issuer status and cancellation** use the original `invitationId` inside `args`. A closed QR screen alone changes nothing on the server.

| Issuer | Status | Cancellation | Additional envelope fields |
| --- | --- | --- | --- |
| Owner acting for another person | `reader invitation` | `cancel reader` | root, expectedRootId |
| Same user’s reading device | `invitation` | `cancel` | expectedAccessRevision |

## Review the implementation

- Android — [reader flow](../../app/src/main/kotlin/ReaderLinks.kt), [scan and submit](../../app/src/main/kotlin/CloudEnrollment.kt), [saved reading key](../../app/src/main/kotlin/ReaderCredentials.kt).
- Wire format — [ticket and claim](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerLinks.kt), [administrative and restricted channels](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/Gate.kt), [framing](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/Transport.kt).
- Rust — [receipts and publication](../../tools/doxa-remote/src/store/gate/enroll.rs), [SSH entries](../../tools/doxa-remote/src/store/gate/managed.rs), [grant dispatch](../../tools/doxa-remote/src/store/gate.rs).
- Tests — [tickets](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerLinksTest.kt), [reader enrollment](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/ReaderEnrollmentTest.kt), [multiple readers](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/GateReadersTest.kt).
