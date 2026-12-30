# Owner enrollment

**Cloud Library v4** · Android Libre · [Reader enrollment](reader-enrollment-audit.md) · [Setup guide](../guides/ssh-access.md)

An Owner phone has **two keys**. The Owner key can run commands as the SSH account. The reading key opens the library through a restricted command. Each login must work independently.

> **Revocation matters.** Revoking the phone’s reading grant leaves the Owner login in place. A working Owner key still controls the SSH account. Use a dedicated account.

This is a source trace. The commands are literal SSH exec strings with runtime values in angle brackets. The exchange omits repeated checks and pagination. It contains no captured credentials.

| Starting point | Who authorizes the Owner login? | Key transaction |
| --- | --- | --- |
| [First phone](#first-phone) | Setup key file or password | `bootstrap` |
| [New phone](#second-phone) | Existing Owner phone | `owner` |
| [Already linked](#linked-phone) | Another Owner phone | `admin` |
| [Manual setup](#manual-setup) | Operator with an independent login | None for the pasted line |

## First phone

```mermaid
flowchart TD
    A["Phone creates its Owner key"] --> B["Sign in with the setup credential"]
    B --> C["Run bootstrap with the new public key"]
    C --> D["Close the setup login"]
    D --> E{"New Owner login passes the command check?"}
    E -->|No| F["Keep the setup login and verify the same key"]
    E -->|Yes| G["Owner login verified"]
    G -.->|Optional for a file| H["Review the original public line"]
    H --> I["Keep it or approve removal"]
    G --> J["Activate and verify the reading key"]
```

### 1. Create and authorize the key

The phone checks the server pin and creates or resumes a P-256 key. A file signs locally. A password goes to SSH authentication. Neither goes into the helper request. The setup login runs the [key utility](#which-executable-runs) with these exact inputs.

**SSH exec**

```text
<tool> --key-transaction bootstrap
```

**Stdin** · two public fields, each ending in LF

```text
<keyId>
<ownerPublicBlob>
```

The helper and the phone complete the [write handshake](#write-handshake). The helper adds the Owner line outside the managed block. This step does not create a library.

### 2. Prove independent access

Close the setup connection. Open a fresh SSH connection with only the new Owner key. Send this literal command with empty stdin.

```sh
printf '%s\n' doxa-full-access-v1
```

The only accepted output is `doxa-full-access-v1\n`. Authenticating with the password again would not prove the new key works.

### 3. Retire the setup credential

Doxa discards its temporary setup login. Password authentication stays enabled. A file remains in its original location. Only a verified file-based setup offers to deauthorize that file’s public entry.

| Action | SSH exec | Stdin lines, in order |
| --- | --- | --- |
| Review | `<tool> --key-transaction inspect-setup` | keyId, Owner blob, setup blob |
| Remove after approval | `<tool> --key-transaction remove-setup` | Same three lines, then reviewed line digest |

Inspection instead closes stdin after the fields and returns `I<lineDigest>\n<base64Comment>\n` on success. The client uses the public counterpart of the authenticated setup key. Rust requires the installed Owner entry and a unique eligible setup line outside the managed block. Removal requires separate approval and an unchanged matching digest. It deauthorizes that public line only.

## Second phone

The two QR codes carry a **public challenge** and a **signed answer**. The first scan creates no SSH account entry. This differs from a [reader invitation](reader-enrollment-audit.md), which contains a temporary private key.

```mermaid
sequenceDiagram
    participant A as Owner phone
    participant B as New phone
    participant S as Server
    A->>B: QR 1 · public challenge
    B->>B: Create Owner key and sign claim
    B->>A: QR 2 · signed public key
    A->>S: Inspect library and roster
    A->>S: Approve Owner login
    S-->>A: Confirm SSH file update
    B->>S: Sign in with new Owner key
    B->>S: Recover reading key on owner profile
    B->>S: Reconnect with reading key
    S-->>B: Confirm active grant
```

**QR 1 · existing phone.** The ten-minute `ownerKeyInvitation` binds the issuer’s public device identity, pinned endpoint, library, root, profile, invitation ID and expiry.

**QR 2 · new phone.** The phone records a checkpoint and signs the canonical `ownerKeyReply` claim containing schema, kind, invitation, key ID, label and public blob. The signing input is `Doxa/owner-key-reply/v4`, a zero byte and the canonical claim. The signature uses SHA256withECDSA.

Both frames start with a four-byte big-endian header length and a canonical header. The first payload is the marker `Doxa/owner-key-invitation/v4`. The second is the signature.

**Approval · existing phone.** Verify the signature, exact challenge, expiry and live approving grant. Authenticate with the existing Owner key. Check `inspect` and `roster` before and during the write handshake. The phone runs the following command. The helper receives approved public fields. The approving phone validates the QR transcript.

```text
<tool> --key-transaction owner
```

**Completion · new phone.** Sign in with the new Owner key and issue `inspect`. Check the active library, clean revision, root and profile. Bind a separate reading key and issue `recover` for the same owner profile. Check the roster, close the privileged session and [verify the reading login](#reading-login). An already verified pairing can skip recovery.

> **Interrupted after approval?** The Owner login can work before the reading key does. Resume verification on the new phone with the same key. A lost response does not establish failure.

### Linked phone

A phone with library access on the owner profile already has a reading key. Its upgrade uses `linkedUpgrade` and a different proof.

1. Sign the administrator request with the **existing reading key**. The domain is `Doxa/administrator-request/v4` followed by a zero byte and the canonical claim.
2. The other Owner phone checks both active grants and runs `<tool> --key-transaction admin`. The identifier is the existing reading grant ID.
3. The recipient verifies a fresh Owner login, the roster and the existing reading login. No new reading grant is needed.

## Reading login

**First activation** uses the following sequence. Repeated identity and roster checks are omitted.

```mermaid
flowchart LR
    A["init or inspect"] --> B["grant"]
    B --> C["activate"]
    C --> D["companion"]
    D --> E["Verify reading login"]
```

After approval Doxa checks or installs the gate over SFTP. It prepares a separate reading key, checks the roster and sends `grant` if needed. After activation it verifies the grant and installs the standalone reading line with `--key-transaction companion`. If requested, `enable links` enables managed invitations before verification. A phone joining an already gated library uses `recover` instead.

**Verification** opens a fresh SSH connection with the reading key and sends the literal command below.

```sh
false
```

OpenSSH runs the forced command in the reading line. A normal shell running `false` cannot return the required handshake. Stdin is a framed `capabilities` request with empty arguments and the library ID. The forced command supplies the root. The phone checks the active grant, fingerprint, profile, root and access.

### Manual setup

The manual first-Owner fallback supplies the account login. Doxa still registers and verifies a separate, forced-command reading key. The Android first-device recovery screen can display a complete generated line for an unverified grant (see [OwnerLinksDialog](../../app/src/main/kotlin/OwnerLinksDialog.kt)). This recovery UI is separate from ordinary enrollment. Never authorize a bare reading key.

---

## Wire reference

### Which executable runs?

A full account login runs `uname -m` to choose a bundled artifact. For key transactions Doxa tries the first path below, then the second. Each is relative to the account home.

```text
./.local/lib/doxa-remote/gate
./.local/lib/doxa-key-setup/<sha256>/doxa-remote
```

Doxa checks file type, ownership, mode 0700, size and SHA-256. An older or unmatched gate is not automatically replaced. If the separate utility is missing, installation requires approval and uses SFTP. The verified utility stays for reuse. An unsupported architecture stops automatic key setup. The first activation already has a verified gate and uses it directly for `companion`.

### Write handshake

Key transactions use **lines**, distinct from the framed JSON library protocol. A public blob is the Base64 SSH public key without prefix or comment. The initial Android block must be under 8,192 bytes. Each field is nonempty ASCII, at most 4,096 bytes before LF.

The following three writes begin with **root path**, **root ID** and **marker**, each on a separate line. The root ID identifies the directory by device and inode. The marker is the lowercase SHA-256 of canonical JSON `[libraryId,absoluteLibraryRoot,rootId]`.

| Mode after `<tool> --key-transaction` | Remaining lines |
| --- | --- |
| `owner` | new keyId, Owner blob |
| `admin` | existing reading grantId, Owner blob |
| `companion` | reading grantId, reading blob, account home, owner profileId |

The helper refuses forced-command invocation. For a library-bound change it takes the shared library lock before the account lock. It checks the fields, paths, home, SSH directory, file and proposed entry.

```text
phone  → helper   fields, each ending in LF
helper → phone    R
phone              recheck approval and key, also library and roster when applicable
phone  → helper   Y then EOF
helper → phone    K then EOF
```

These handshake bytes have no newline. Only after approval does the writer publish a change. For an existing file it compares the snapshot again, syncs and checks a staged file, renames it over the destination, syncs the directory and checks the resulting bytes. An identical entry can succeed without a second insertion. A conflicting entry stops the write. Keep other key writers idle. An unrelated editor may ignore the lock.

| Reply | Meaning |
| --- | --- |
| `B` / `F` | Busy / size limit |
| `M` / `C` | Managed section problem / conflict |
| `U` / `I` | Rejected input or unsafe path / other failure |

### Administrative requests

The client sends **one SSH exec request per command**. The command string is always the following.

```text
./.local/lib/doxa-remote/gate --admin
```

Stdin is a four-byte big-endian length and canonical JSON. The request header is limited to 65,536 bytes. Replies use the same framing and must match the request ID and protocol. The example is expanded for readability.

```json
{
  "args": {},
  "command": "roster",
  "expectedRootId": "<rootId>",
  "libraryId": "<libraryId>",
  "protocol": "1.0",
  "requestId": "<requestId>",
  "root": "<absoluteLibraryRoot>"
}
```

| Command | Arguments | Top-level `expectedRootId` |
| --- | --- | --- |
| `init` | profileId | absent |
| `inspect` | empty | absent |
| `roster` | empty first, then cursor and rosterDigest | required |
| `grant` | grantId, fingerprint, profileId | required |
| `activate` | profileId, expectedRevision, grantId, fingerprint, exclusive=true | required |
| `enable links` | profileId, exclusive=true | required |
| `recover` for an Owner | profileId, grantId, publicKey, fingerprint, label, confirmed=true | required |

### SSH file changes

The generated lines below are single lines in `~/.ssh/authorized_keys`. The first two are alternatives. The third shows the reading credential.

```text
restrict ecdsa-sha2-nistp256 <ownerBlob> doxa-full-<keyId>
restrict ecdsa-sha2-nistp256 <ownerBlob> doxa-admin-<existingGrantId>
restrict,command="<home>/.local/lib/doxa-remote/gate --root <root> --profile <profileId> --grant <grantId> --fingerprint <readingFingerprint>" ecdsa-sha2-nistp256 <readingBlob> doxa-device-<grantId>
```

[OpenSSH’s restrict option](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) limits facilities such as forwarding and PTY allocation. Only the reading line above specifies a forced command. Both Owner forms and the first standalone companion line live outside the managed block. Additional reading keys installed by `recover` use the managed block. Hand installation of a public line skips the corresponding key transaction. It does not substitute for grant activation. Doxa never uploads a replacement `authorized_keys` over plain SFTP.

**Removal is separate.** The account login can run `<tool> --key-transaction remove-owner` with keyId and Owner blob, or `<tool> --key-transaction remove-promoted` with the previous grantId and Owner blob. These target an exact matching standalone line. Removing one such line does not cancel other SSH logins. Losing the last usable Owner login can require manual setup.

## Review the implementation

- Android orchestration and live handles — [CloudVault](../../app/src/main/kotlin/CloudVault.kt), [password and file setup](../../app/src/main/kotlin/SshPasswordOptions.kt), [setup line removal](../../app/src/main/kotlin/SetupKeyRemoval.kt), [first activation](../../app/src/main/kotlin/RemoteLibrarySetup.kt).
- QR issuance and verification — [OwnerKeyInvitation](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerKeyInvitation.kt), [linked upgrade](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/AdministratorRequest.kt), [approval](../../app/src/main/kotlin/AdministratorLinks.kt), [new phone](../../app/src/main/kotlin/InvitedOwnerConnection.kt).
- SSH channels and wire formats — [SftpLibrary](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/SftpLibrary.kt), [key transactions](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/AdministratorInstallation.kt), [framing](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/Transport.kt), [Owner preconditions](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerBootstrap.kt), [gate commands](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/Gate.kt).
- Rust — [dispatch](../../tools/doxa-remote/src/main.rs), [account edits](../../tools/doxa-remote/src/store/gate/managed/transaction.rs), [managed entries](../../tools/doxa-remote/src/store/gate/managed.rs), [grant provisioning](../../tools/doxa-remote/src/store/gate/enroll.rs), [file publication](../../tools/doxa-remote/src/disk.rs).
- Executable checks — [bootstrap](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerBootstrapTest.kt), [enrollment](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerEnrollmentTest.kt), [loopback](../../modules/cloud-library/src/test/kotlin/io/github/fpqc/doxa/cloudlibrary/v4/OwnerLoopbackTest.kt). This document is an implementation reference, not a report of an independent security assessment.
- Executable selection — [KeyTool.kt](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/KeyTool.kt) and [OwnerPlan.kt](../../modules/cloud-library/src/main/kotlin/io/github/fpqc/doxa/cloudlibrary/v3/OwnerPlan.kt).
