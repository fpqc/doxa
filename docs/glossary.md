# Cloud Library glossary

This is the English wording contract for the Android app and the [SSH](ssh-access.md) and [Cloud Library](cloud-library.md) guides. The inventory below describes revision `2970a2b0` plus the icon-only change in `aa1480a6`. Use sentence case. Keep the names Cloud Library and Cloud Librarian distinct. Use a person’s name for a person and a device name for a device.

## The four steps

1. **Provide a setup credential.** Choose an SSH key file, enter a password or scan an invitation. The credential is temporary **in Doxa**. An existing SSH login can remain valid elsewhere.
2. **Create this phone’s key.** The phone generates its own private key in Android Keystore. Owner and reading keys require hardware protection. Personal SFTP can use a generated key or reopen a selected file. Full SSH access uses an Owner key and a separate reading key.
3. **Verify access.** Test the new key. With full SSH access, also verify the reading key for everyday use. A missing reply can mean the server already accepted the key.
4. **Retire the setup credential.** Clear the temporary copy. An invitation expires or is consumed. Doxa does not disable password sign-in. With a key file, keeping or revoking the matching public entry on the server is a separate decision. The original private file is unchanged.

A reading invitation carries a one-time key. A full Owner invitation starts a two-way exchange with a signed return request. The current Owner authorizes the new public key. The two phones never exchange an Owner private key. Manual public-line installation is a fallback for a person with an independent login, not another kind of setup credential.

## Vocabulary decisions

The last column gives the proposed user-facing label. Slash-separated concepts in the first column distinguish actions with different effects. The inventory preserves complete sentences and source locations, including supporting text, status, errors and accessibility labels. Words inside commands, IDs, storage fields, role codes and test tags are outside this vocabulary.

| Concept | Current labels and guide wording | Proposed label |
|---|---|---|
| Product | Cloud Library, Cloud library, cloud library, primary library | Cloud Library |
| Program on the server | Cloud Librarian, helper, installed helper, gate, library helper | Cloud Librarian |
| Setup program | key utility, SSH key utility, verified copy | SSH key utility |
| First connection | Connect a library, Set up with SSH, Sign in with SSH, SSH setup, First phone | Set up with SSH |
| Temporary proof | setup key, setup login, setup keyfile, setup password, one-time credential, temporary key, one-time key, keyfile, private key | Setup credential |
| File option | SSH key, keyfile, private key file, Choose private key, Change private key, Paste private key | SSH key file |
| Password option | Password, Setup password, SSH password | SSH password |
| Server identity | Server key, server host key, server fingerprint, SSH server key | Server fingerprint |
| Account holder | Owner, owner, administrator, full-access phone | Owner |
| Account-level credential | Owner key, owner key, Full access key, administrator key, full-access key | Owner key |
| Capability granted by that key | Full access, Full SSH access, administrator access, Owner · Full access, Grant full SSH access | Full SSH access |
| Owner profile without shell access | Reduced access, Owner · Reduced access, Owner profile · Manager, reduced-access Owner phone | Library access only |
| Personal library identity | Owner profile, owner user, permanent Doxa identity | Owner profile |
| Everyday credential for Cloud Librarian | reading key, paired reading key, device key, reader key, companion, restricted device key, This device | Reading key |
| Remember a document reference | Personal SFTP only, never a pasted key or Owner setup credential | Remember this file for personal SFTP |
| Stop reopening a document | Clears the preference, leaves the original and server access unchanged | Forget file |
| File-only sign-in | device key, SFTP device key, personal SFTP identity | SFTP key |
| Local phone | This device, This phone, Current, current phone | This phone |
| Group of phones sharing history | My profile, profile, user, reader, linked profile | Profile |
| Other person’s access | role, permission, permissions, Choose role, Choose permissions, Change permission | Permission |
| Read without profile sync | Guest | Guest |
| Read and sync personal data | Friend | Friend |
| Also edit the shared library | Manager | Manager |
| Install this phone’s key with a setup credential | Add an Owner key…, Add an Owner key?, Add and verify | Set up Owner key |
| Generate a public line for manual installation | Generate an Owner key on this device, Create the Owner key, Save the setup key on the phone | Generate Owner key |
| Upgrade a phone already on the owner profile | Add an Owner key, Join with full access, Review full SSH access | Request full SSH access |
| Give another phone account access | Add an Owner key, Authorize device, Grant full SSH access | Authorize full SSH access |
| Invite a phone to this profile | Enroll new device, Link devices, Link your other device, Add my device, Add my other device, Add device, Link another phone | Invite device |
| Invite a different person | For someone else, Invite, Add a reader, Share with another reader, Invite reader | Invite person |
| New or existing profile | New user, Existing user, Choose a user, Other readers, New reader | New person / Existing person |
| Accept an invitation | Link this device, Join, Connect to library, Link this device?, Set up this device | Join library |
| Continue a previous attempt | Finish linking, Finish joining, Finish linking this phone, Finish Owner setup | Finish setup |
| Display invitation | Show invitation QR, Show one-time QR code, New invitation | Show invitation |
| Read invitation, including retries | Scan invitation, Scan Owner invitation, Scan Full access invitation, Scan a new invitation, Scan a fresh invitation | Scan invitation |
| Read signed reply, including retries | Scan key request, Scan Owner key request, Scan another request, Scan a different request | Scan key request |
| Verify new access | Verify access and connect, Verify device access, Verify this phone’s reading key, Connect to library | Verify access and connect |
| Check an Owner key alone | Test Owner key, Verify Owner key, Finish Owner key verification | Verify Owner key |
| Check invitation outcome | Refresh status, Review device invitation, Review reader invitation | Check invitation |
| End current session only | Disconnect, disconnect and keep profile | Disconnect |
| Restore an existing session | Reconnect, Refresh access, Reconnect reading key, Sign in to resume | Reconnect |
| Withdraw library access on server | Revoke access, Revoke device, Revoke this device?, Revoke access? | Revoke device access / Revoke person’s access |
| Withdraw one server login | Deauthorize on server, remove SSH entry, revoke the setup key | Revoke SSH access |
| Keep that server login | Keep authorized, leave the login working | Keep SSH access |
| Erase local key only | Forget locally, Forget reader key, Forget device key, Delete local key, Forget this key? | Remove key from this phone |
| Erase local connection | Forget connection…, Forget connection and keep files | Remove connection from this phone |
| Retire an Owner key remotely and locally | Forget Owner key, Remove and forget | Revoke SSH access and remove keys |
| Stop tracking an invitation locally | Forget invitation, Forget invitation on this device, Stop tracking this invitation? | Remove invitation from this phone |
| Drop local retry state | Forget local retry, Forget the local retry? | Remove retry from this phone |
| Stop a pending operation | Cancel, Cancel setup, Cancel invitation, Cancel upload, Cancel download | Cancel + operation |
| Dismiss a view without changes | Close, Done, Back, Cancel | Close |
| Remove verified local copy | Remove, Remove download, Remove downloads, Close and remove | Remove download |
| Remove local copy and hide | Delete on this device and hide | Remove download and hide |
| Irreversible book deletion | Permanently delete, permanent cloud deletion | Permanently delete |
| Transfers and recent activity | Activity, Transfers, Recent, Pending, In progress | Activity |
| Individual operation | Transfer details, transfer details | Transfer details |
| Transfer settings | Transfer preferences, Wi-Fi and imports, Wi-Fi, imports and verification | Transfer preferences |
| Owner’s people page | People, Manage access, Manage users and devices | People |
| Other profile’s people page | My profile, Reader access | My profile |
| List and device pages | View people, My devices, Devices | View people / My devices / Devices |
| Server administration | Server, Manage | Server |
| Connection settings | Connection, Review connection, Connection details | Connection |
| Local key management | Keys on this phone, This device, Reader access | Keys on this phone |
| Server checks | Security status, View security status | Security status |
| Sharing and handoff | Sharing, Library sharing, Review sharing, handoff | Sharing |
| File-only mode | SFTP only, SFTP-only, plain SFTP, personal SFTP, SFTP fallback | Personal SFTP |
| Start or end an exclusive write session | Start personal SFTP session, Finish personal SFTP session | Start personal SFTP session / Finish personal SFTP session |
| Library diagnostics | Library health, Rebuild or verify | Library health |
| Diagnostic details | Library issues, Review issues | Library issues |
| Catalog reconstruction | Rebuild catalog, Read the library records again | Rebuild catalog |
| Content verification | Verify library, Read and check every book, Start verification | Verify library |
| Recover identity | Recover owner access, Recover the owner profile, Recover access, Resume recovery, Resume owner recovery | Recover Owner access |
| Recover bytes under a new identity | Recover as a new book | Recover as a new book |

**Invite** is the action on the current phone. **Join** is the action on the new phone. The noun after **Revoke** names exactly which server access ends. Revoking library access leaves shell access intact. Removing a local connection can require revoking its generated Owner key first. **Cancel invitation** invalidates an outstanding invitation on the server. Removing a local record does not cancel it. **Library access only** still allows the owner profile to manage and permanently delete books. It is not a fourth reader permission.

## Implementation boundaries found in Phase 1

- `checkedCloudKeyInfo` checks the live Android Keystore handle for every saved Cloud Library key. Only Owner and reading keys require a hardware-backed handle. Personal SFTP also accepts a file selected by the user. Only the Owner key additionally requires user authentication. The server receives no hardware attestation.
- `Connect` can sign in for one session. Only key setup creates durable Owner access. A password may also be saved by Android at the user’s request. A private file in Downloads remains the user’s responsibility.
- `KeyTool.kt` checks the bundled architecture and digest. A matching installed Cloud Librarian is reused. Otherwise an approved SSH key utility is installed under `~/.local/lib/doxa-key-setup/` and left there for reuse. That utility does not activate sharing. Manual installation of the public lines skips that utility. Cloud Librarian still has its own platform requirements.
- A rejected claim consumes the invitation. A scan error before submission or a lost response requires different advice. Verify a saved key first if the result is unknown.
- The hand-setup walkthrough calls the exported Owner public line a setup key. This is a permanent phone key. Fully manual setup requires both public lines. Automatic installation can supply the second line.
- A person administering the Linux host is distinct from the library Owner. `Administrator` also occurs in class names and persistence keys. Those identifiers do not create a permission. The existing guide uses “administrator” in prose.

## Source inventory

Source inventory for translation and automated checks. Numbers refer to source lines before the wording pass. Each group includes exact strings or non-empty parts of formatted sentences. Repeated literals in one file share a row. Technical diagnostics are listed separately because some are wrapped or substituted before display. Examples, generated IDs, server responses and filenames are data. The app supplies the surrounding text. The guides are indexed by heading and emphasized interface wording. Follow the source links for full instructions.


<details>
<summary>docs/ssh-access.md · 155 entries</summary>

| Lines | Current wording |
|---|---|
| 1 | `How to enroll an owner` |
| 3 | `one` |
| 5 | `1. Manually enroll by keyfile · Recommended for a new library` |
| 7 | `Your keyfile is only for setup.` |
| 9, 21, 81, 229 | `Cloud Library → Set up with SSH` |
| 9, 21, 81, 165, 176 | `Check server` |
| 10 | `SSH key → Choose private key` |
| 11, 22 | `Add an Owner key… → Add and verify` |
| 11, 23, 178, 259 | `Owner key verified` |
| 12 | `Keep authorized` |
| 12 | `Deauthorize on server` |
| 13, 23, 108, 168, 178 | `Use saved Owner key` |
| 15 | `Your private key file is never deleted or changed.` |
| 19 | `2. Manually enroll by password` |
| 22, 176 | `Password` |
| 25 | `3. Add an Owner key from another owner device · Recommended for an existing library` |
| 27, 29 | `Current phone` |
| 27 | `Cloud Library → People → Add my device → Full access` |
| 28, 30 | `New phone` |
| 28, 238, 297 | `Cloud Library → Scan invitation` |
| 28 | `Confirm account and generate Owner key` |
| 29 | `Scan key request` |
| 29 | `Authorize device` |
| 30, 32, 109, 122, 300 | `Verify access and connect` |
| 34 | `Setup details and alternatives` |
| 36, 108, 168, 178 | `Connect` |
| 36, 177 | `Add an Owner key…` |
| 40 | `Testing an earlier v4 build?` |
| 42 | `The owner is the person who controls the library.` |
| 50 | `First time using SSH? Set up the first phone by hand` |
| 52 | `Doxa Libre` |
| 54 | `Manual setup uses a POSIX shell.` |
| 54 | `Download raw file` |
| 58 | `1. Get the details from Linux` |
| 67 | `Use your own results.` |
| 79 | `2. Save the setup key on the phone` |
| 83 | `SSH key → Generate an Owner key on this device` |
| 84, 96, 167 | `Owner key` |
| 84, 109, 167, 196, 323 | `Save public key (.pub)` |
| 86 | `3. Add that public key on Linux` |
| 106 | `4. Install Cloud Librarian and add the reading key` |
| 108, 168 | `Trust and connect` |
| 109 | `skip to step 5` |
| 109 | `Set up this device` |
| 109 | `SSH home directory` |
| 110 | `This device` |
| 124 | `First phone` |
| 126 | `Prepare the server` |
| 150 | `Enable QR invitations on the server` |
| 152 | `Optional.` |
| 154 | `entire file` |
| 156, 185, 187 | `Enable QR invitations` |
| 158 | `outside the section` |
| 162 | `Create the Owner key` |
| 164, 168, 323 | `Set up with SSH` |
| 164 | `Absolute folder path` |
| 166 | `SSH key` |
| 166 | `Generate an Owner key on this device` |
| 167, 323 | `Copy public key line` |
| 172 | `Use a password to install a key` |
| 176 | `Setup password` |
| 176 | `Fill with Android` |
| 176 | `Offer to save with Android after sign-in` |
| 177 | `Add and verify` |
| 180 | `If the server is reachable from the internet, we strongly recommend disabling SSH password sign-in after testing key access and a separate recovery login.` |
| 182 | `Activate Cloud Librarian and verify the first device` |
| 185 | `Install Cloud Librarian` |
| 185, 192 | `Manage Cloud Librarian` |
| 185 | `I control this account and have stopped other writers.` |
| 190, 323, 334 | `Server → Keys on this phone` |
| 190 | `Reconnect` |
| 192 | `Lock full access` |
| 192 | `Server → Connection → Set up with SSH` |
| 194 | `Install a public line` |
| 196 | `public` |
| 210 | `Editor alternative.` |
| 210 | `as the library account` |
| 224 | `Recover the owner profile` |
| 229 | `Recover owner access` |
| 229 | `Enable QR invitations if needed` |
| 230 | `Recover access` |
| 231 | `Resume recovery` |
| 233 | `Another phone` |
| 235 | `another device you control` |
| 237 | `People → Add my device → Reduced access → Show invitation QR` |
| 237 | `My profile → Add my device → Show one-time QR code` |
| 239, 297 | `Link this device` |
| 241 | `Anyone with a copy of the QR can claim it first.` |
| 241, 300 | `Refresh status` |
| 241 | `Cancel invitation` |
| 241 | `Forget invitation on this device` |
| 245, 255, 263 | `Add an Owner key` |
| 247 | `already linked with reduced access` |
| 251 | `Server` |
| 251, 304 | `My profile` |
| 251 | `Keys on this phone → Add an Owner key` |
| 256 | `Scan Owner invitation` |
| 256 | `Generate request` |
| 257 | `Scan Owner key request` |
| 258 | `Grant full SSH access` |
| 258 | `Verify on the new phone` |
| 259, 263 | `Verify Owner key` |
| 261 | `Already have a saved Owner key?` |
| 261 | `Test Owner key` |
| 263 | `If the code expires or the connection drops` |
| 263 | `Keys on this phone → Owner key → Save public key (.pub)` |
| 265 | `Forgetting a key and revoking access` |
| 267 | `You may need to repeat manual setup.` |
| 269 | `Server → Keys on this phone → Forget Owner key` |
| 269 | `Connection → Forget connection` |
| 271 | `I checked the server` |
| 277 | `Add a reader` |
| 279 | `People → Invite` |
| 281 | `New user` |
| 282, 300 | `Existing user` |
| 282, 300, 305, 306 | `People → View people` |
| 296 | `Show one-time QR code` |
| 300 | `If the connection drops` |
| 302 | `Manage users and devices` |
| 304 | `People` |
| 304 | `My devices` |
| 304, 306 | `Revoke device` |
| 305 | `Change permission` |
| 306 | `Add device` |
| 307 | `Revoke access` |
| 308 | `Review pending change` |
| 308 | `Forget local retry` |
| 310 | `Pause sharing and switch to personal SFTP` |
| 312 | `Server → Sharing → Review sharing → Review server` |
| 314 | `Pause sharing` |
| 315 | `Remove Cloud Librarian` |
| 315, 317 | `Resume sharing` |
| 316 | `Start personal SFTP session` |
| 316 | `Finish personal SFTP session` |
| 317 | `Reinstall Cloud Librarian` |
| 319 | `Review server` |
| 321 | `SFTP only` |
| 323 | `Continue with SFTP` |
| 323 | `I will use one writing device at a time.` |
| 323, 334 | `Generate device key` |
| 323 | `Verify device access` |
| 325 | `Server → Connection → Disconnect` |
| 325 | `Server → Sharing → Install Cloud Librarian` |
| 325 | `Finish linking` |
| 327 | `Troubleshooting` |
| 329 | `Check server is disabled.` |
| 330 | `Authorization expired or cancelled.` |
| 331 | `Cloud Librarian is missing or differs from this build.` |
| 332 | `First activation interrupted.` |
| 332 | `Finish linking → Resume SSH setup with this key` |
| 333 | `Owner verification failed.` |
| 334 | `SFTP device key missing or rejected.` |
| 334 | `Forget device key` |
| 335 | `Lost phone.` |
| 336 | `Forgetting a key is permanent on the phone.` |

</details>


<details>
<summary>docs/cloud-library.md · 63 entries</summary>

| Lines | Current wording |
|---|---|
| 1 | `Cloud Library on Android` |
| 5 | `Search additional libraries` |
| 7 | `Connect a library` |
| 9 | `v4` |
| 11 | `Cloud Librarian` |
| 13 | `Set up with SSH` |
| 13 | `Absolute folder path` |
| 13 | `Check server` |
| 14 | `Enable QR invitations` |
| 15 | `Verify access and connect` |
| 17 | `Link another phone` |
| 19 | `People → Add my device` |
| 21 | `My profile → Add my device → Show one-time QR code` |
| 23 | `Share with another reader` |
| 25 | `People → Invite` |
| 25 | `New user` |
| 25 | `Existing user` |
| 25 | `Show one-time QR code` |
| 25 | `Cloud Library → Scan invitation` |
| 25 | `Link this device` |
| 27 | `Guest` |
| 28 | `Friend` |
| 29 | `Manager` |
| 31, 41 | `People → View people` |
| 31 | `Add device` |
| 33 | `Manage access` |
| 35, 84 | `Activity` |
| 37 | `People` |
| 37 | `Server` |
| 37 | `Connection` |
| 37 | `Keys on this phone` |
| 39 | `My profile` |
| 41 | `My devices` |
| 45 | `owner profile` |
| 47 | `device key` |
| 48 | `Owner key` |
| 49 | `Revocation` |
| 51 | `Read on two devices` |
| 55 | `Last updated` |
| 57 | `Understand the transfer controls` |
| 61 | `Activity → Transfer preferences → Ask each time` |
| 64 | `Upload only on Wi-Fi` |
| 64 | `Verify SFTP uploads automatically on Wi-Fi` |
| 68 | `One Thousand and One Books` |
| 70 | `Server → Sharing → Install Cloud Librarian` |
| 72 | `1,000 live books` |
| 74 | `Heed the librarian` |
| 74 | `Press on like the King of Thieves` |
| 76 | `Keep the right copy` |
| 78 | `Remove download` |
| 78 | `Close and remove` |
| 79 | `Hide` |
| 79 | `Permanently delete` |
| 80 | `Connection → Disconnect` |
| 80 | `Forget device key` |
| 80 | `Connection → Forget connection` |
| 82 | `When the listing looks wrong` |
| 84 | `Server → Library health` |
| 84 | `Library health` |
| 84 | `Review issues` |
| 88 | `Rebuild catalog` |
| 89 | `Verify library` |
| 90 | `Recover as a new book` |

</details>


<details>
<summary>Library filters and offline status · 4 entries</summary>

| File and line | Current wording |
|---|---|
| LibraryFilterStrip.kt 23 | `Storage` |
| LibraryFilterStrip.kt 80 | `Storage · Demo` |
| LibraryFilterStrip.kt 149 | `All` |
| UnifiedLibraryScreen.kt 863 | `Offline · Last updated` |

</details>

<details>
<summary>Android string resources · 8 entries</summary>

| Lines | Current wording |
|---|---|
| 29 | `action_ok = OK` |
| 33 | `action_back = Back` |
| 369 | `status_downloading = Downloading…` |
| 3177 | `cloud_provider_connect = Connect cloud provider` |
| 3178 | `cloud_library_connected = Cloud Library, connected` |
| 3179 | `cloud_library_disconnected = Cloud Library, disconnected` |
| 3180 | `cloud_library_title = Cloud Library` |
| 3181 | `cloud_library_pending = Cloud Library is under construction` |

</details>

### Android interface

<details>
<summary>AdministratorDialog.kt · 34 entries</summary>

| Lines | Current wording |
|---|---|
| 24 | `Reopen Cloud Library to authorize access.` |
| 42, 82 | `Scan Owner key request` |
| 42, 102 | `Scan Owner invitation` |
| 43 | `the Owner key request on the new phone` |
| 43 | `Add an Owner key on the approving phone` |
| 56 | `Verify on the new phone` |
| 57 | `Owner key verified` |
| 58 | `Add an Owner key` |
| 71 | `On the new phone, tap Verify Owner key. Keep this phone’s screen lock and key until the new phone confirms it can sign in.` |
| 75 | `This phone signed in with its own Owner key. Everyday reading still uses its device key.` |
| 76 | `Keep a secure screen lock on this phone. Removing it invalidates the Owner key.` |
| 79 | `On the linked phone, open Keys on this phone → Add an Owner key → Scan Owner invitation. Then scan its reply here.` |
| 84 | `This phone signed in with its Owner key.` |
| 85 | `Test Owner key` |
| 90 | `Full shell access lets the other phone run commands, read private data and change SSH keys.` |
| 92 | `Removing a device from Doxa won’t revoke SSH access. To revoke it, remove its public key on the server and end existing sessions.` |
| 94 | `Only proceed if nobody else is editing this account’s SSH keys. Android will ask you to confirm your identity.` |
| 95 | `Grant full SSH access` |
| 96 | `Scan a different request` |
| 99 | `On the phone with full access, open Keys on this phone → Add an Owner key. Scan its invitation directly from that screen.` |
| 100 | `This phone will get its own key for full SSH access. The private key stays in Android Keystore. Removing the screen lock invalidates this phone’s key.` |
| 104 | `Generate request` |
| 105 | `Scan a new invitation` |
| 108 | `Already approved? Verify the saved key to finish.` |
| 109, 117 | `Verify Owner key` |
| 113 | `On the phone with an Owner key, open Keys on this phone → Add an Owner key → Scan Owner key request.` |
| 116 | `After approval, sign in here to verify the new key. Keep the other phone’s screen lock until verification succeeds.` |
| 129 | `$account@$host:$port` |
| 130 | `Library folder\n$root\nLibrary ID\n$libraryId\nLinked device ID\n${device.grantId}` |
| 153 | `Can’t display this code. Reopen Add an Owner key on both phones and check the server address and folder length.` |
| 164 | `Owner invitation. Scan on the linked phone.` |
| 165 | `Owner key request. Scan on the phone with an Owner key.` |
| 166 | `The two scans expire 10 minutes after the first code was created.` |
| 169 | `Code expired. Reopen Add an Owner key on both phones to restart. If already approved, verify on the linked phone.` |

</details>


<details>
<summary>AdministratorLinks.kt · 12 entries</summary>

| Lines | Current wording |
|---|---|
| 23 | `This phone no longer matches the active owner list. Check the library and link the owner device again.` |
| 55 | `Finish linking the owner devices before adding an Owner key.` |
| 56 | `Reconnect to this Cloud Library before adding an Owner key.` |
| 58 | `The saved Owner key doesn’t match this account and folder. Check the server under Connection.` |
| 60 | `This request belongs to a different owner link. Verify the original link or forget the pending Owner key.` |
| 70 | `Removing the screen lock invalidates the Owner key. Keep another working login. Forgetting an Owner key also removes its paired reading key.` |
| 71 | `Set a PIN, pattern or password in Android Settings before requesting an Owner key. Everyday reading needs no screen lock.` |
| 120 | `Scan a fresh Owner key request from another linked owner phone.` |
| 136 | `The SSH server key changed. Confirm the saved server with its administrator before retrying.` |
| 176 | `Check the secure screen lock and reopen Add an Owner key to resume.` |
| 217 | `Couldn’t confirm the key update. Verify on the new phone first. If sign-in fails, retry this same request.` |
| 230 | `This Owner key couldn’t sign in. Check the connection and confirm approval on the other phone, then retry.` |

</details>


<details>
<summary>AndroidSshPasswords.kt · 9 entries</summary>

| Lines | Current wording |
|---|---|
| 29 | `Check the SSH server, username and host fingerprint before using Android passwords.` |
| 31 | `Doxa SSH $user@$address:$port $fingerprint` |
| 46 | `Password selection canceled. Your entry is unchanged.` |
| 48 | `No saved password found for this SSH account and host key. Enter it manually.` |
| 50 | `Android couldn’t fill the password. Check your password manager or enter it manually.` |
| 54 | `The selected login doesn’t match this SSH account and host key. Enter the password manually.` |
| 68 | `There’s no SSH password to save.` |
| 74 | `Signed in. Saving the password was canceled.` |
| 76 | `Signed in, but Android couldn’t save the password. Check your password manager settings.` |

</details>


<details>
<summary>CloudAccount.kt · 74 entries</summary>

| Lines | Current wording |
|---|---|
| 24 | `Hide public details` |
| 24 | ` · View public details` |
| 27 | `Keep this login outside the Doxa section in ~/.ssh/authorized_keys so device changes leave your shell access intact.` |
| 38 | `Copy public key line` |
| 49, 50, 59, 73, 94, 226 | `device key` |
| 56 | `Forget $item?` |
| 60 | `If this is your last working Owner key, you may have to repeat manual setup. Test another Owner login before continuing.` |
| 63 | `$account@$host:$port` |
| 64 | `Doxa will remove this generated public key from authorized_keys, then permanently delete its private key from this phone. Existing SSH sessions stay open.` |
| 66 | `This phone can’t identify the old key. Check the server manually before clearing this entry.` |
| 68 | `This key was supplied separately. Forgetting the local copy leaves the original file and server entry untouched.` |
| 70 | `Deleting a key on this device is permanent. Keep another way to sign in.` |
| 71, 75, 76, 200, 228 | `Owner key` |
| 72 | `Remove the matching SFTP device line from authorized_keys separately.` |
| 74 | `This also deletes the paired reading key and ends everyday access on this phone. Revoke its device grant separately. Other phones keep their access.` |
| 75, 186 | `Device key` |
| 77 | `All saved keys and the profile will be forgotten. Downloaded books stay.` |
| 78 | `Your connection profile and downloaded books stay.` |
| 82 | `No one else is editing SSH keys. Remove the exact public line shown above.` |
| 86 | `I checked the server. This key was never installed or has already been removed.` |
| 89 | `Cancel` |
| 110 | `Remove and forget` |
| 110 | `Forget locally` |
| 117 | `Server` |
| 119 | ` · Port ` |
| 120 | `Folder` |
| 122 | `Details` |
| 122 | `Server fingerprint and library ID` |
| 130 | `Session` |
| 132 | `Finish personal SFTP session` |
| 132 | `Disconnect` |
| 133 | `Keep this phone’s sign-in and downloads` |
| 137, 216 | `Finish linking` |
| 137 | `Verify the reading key to complete the Cloud Librarian upgrade` |
| 140, 160 | `Personal SFTP` |
| 140 | `Review access before starting a session` |
| 143, 191 | `Reconnect` |
| 143 | `Use this phone’s saved key` |
| 148 | `Set up with SSH` |
| 148 | `Check the server or recover Owner access` |
| 153, 225 | `Remove from this phone` |
| 154 | `Forget connection…` |
| 154 | `Review which keys will be removed. Downloaded books stay.` |
| 160 | `Cloud Librarian` |
| 161 | `Only one device should write at a time. Invitations are unavailable in this mode.` |
| 162 | `Disconnecting this phone leaves sharing active for everyone else.` |
| 164 | `Connection` |
| 164 | `Disconnect this phone before changing how the library is shared` |
| 167 | `Review sharing` |
| 167 | `Check the server and active devices before changing access` |
| 170 | `Install Cloud Librarian` |
| 170 | `Review the installation and sharing options` |
| 172 | `Use a phone with the paired Owner key to review or resume sharing.` |
| 177 | `Reader access` |
| 177 | `Review this phone’s reader key` |
| 179 | `Ask the library owner to change your permissions.` |
| 183 | `Remove the old imported key and link a device key. Downloads stay here.` |
| 187 | `This key belongs to a previous setup. Remove its old server entry before forgetting it.` |
| 189 | `Install the complete public line in authorized_keys for this account before verifying. Use a dedicated account confined to this library.` |
| 191 | `Verify device access` |
| 195 | `Generate device key` |
| 195 | `The private key stays in Android Keystore. Install the public line on your server.` |
| 199 | `Device key unavailable. Forget this key and enroll again.` |
| 202 | `Checking Android Keystore…` |
| 209 | `Can’t read the security level. Check Android Keystore.` |
| 213 | `Paired reading key` |
| 216 | `Verify this phone’s reading key` |
| 221 | `Finish Owner key verification` |
| 221 | `Add an Owner key` |
| 222 | `Review full SSH access` |
| 222 | `Reconnect to continue` |
| 226 | `Forget device key…` |
| 227 | `Forget Owner key…` |
| 227 | `Review the server entry and paired reading key` |

</details>


<details>
<summary>CloudActivity.kt · 47 entries</summary>

| Lines | Current wording |
|---|---|
| 47 | `Pending` |
| 47 | `In progress` |
| 51 | `Show more transfers` |
| 51 | `${pending.size - limit} remaining` |
| 55 | `Recent` |
| 58 | `Your uploads and downloads will appear here.` |
| 59 | `Library` |
| 61 | `1 book` |
| 61 | `$it books` |
| 61 | `Refresh library` |
| 64 | `Last updated $it` |
| 70 | `Wi-Fi, imports and verification` |
| 70 | `Wi-Fi and imports` |
| 71 | `Transfer preferences` |
| 73 | `Library health` |
| 73 | `Rebuild or verify` |
| 76 | `Progress, annotations and shelves stay on this phone.` |
| 78 | `Note conflicts` |
| 80 | `Note` |
| 80 | `Review versions` |
| 84 | `Hidden books` |
| 86 | `Unhide` |
| 95 | `Upload complete` |
| 95 | `Download complete` |
| 110 | `This transfer has left recent activity. Return to the library to check the book.` |
| 116 | `Upload` |
| 116 | `Download` |
| 120 | `$action complete` |
| 124 | `Original bytes verified` |
| 124 | `The remote file matches this device.` |
| 139 | `Cancel upload` |
| 139 | `Cancel download` |
| 140 | `Keep the local file` |
| 140 | `Keep the remote file` |
| 149 | `Only a Manager or Owner can upload. Your local copy is safe.` |
| 150 | `Refresh access` |
| 154 | `Sign in to resume` |
| 155 | `Retry` |
| 156 | `Resume` |
| 171 | `When I add a book` |
| 175 | `Ask each time` |
| 175 | `Only on this device` |
| 175 | `Upload to cloud` |
| 189 | `Transfers` |
| 190 | `Upload only on Wi-Fi` |
| 192 | `Verify SFTP uploads automatically on Wi-Fi` |
| 193 | `Verification reads the entire file back from the server.` |

</details>


<details>
<summary>CloudActivityHealth.kt · 30 entries</summary>

| Lines | Current wording |
|---|---|
| 26, 99, 110 | `Cancel` |
| 28 | `Refresh library` |
| 42 | `Rebuild incomplete. The previous catalog was kept. Review the issues before continuing.` |
| 43 | `Rebuild catalog` |
| 43 | `Read the library records again` |
| 46 | `Verify library` |
| 46 | `Read and check every book` |
| 50 | `No recorded issues` |
| 51 | `1 recorded issue` |
| 52 | `${issues.size} recorded issues` |
| 54 | `Review issues` |
| 60 | `1 book` |
| 60 | `$count books` |
| 61 | ` in the last catalog` |
| 63 | `Check every file against its record. No files will change. Large libraries can take a long time.` |
| 65 | `Personal SFTP reads all bytes over your connection. Data charges may apply.` |
| 69 | `Start verification` |
| 73 | `No recorded issues. Verify the library to check every file.` |
| 74 | `Keep the original until recovery is confirmed. Doxa does not delete leftover files automatically.` |
| 81 | `Keep the original. Review the damaged generation on the server before replacing it.` |
| 83, 108 | `Recover as a new book` |
| 83 | `Check for a matching local copy` |
| 86 | `Recovery blocked. The library could not verify this generation and its history.` |
| 90 | `Show more issues` |
| 90 | `${issues.size - limit} remaining` |
| 96 | `Check damaged books?` |
| 97 | `Doxa will read affected books and covers over SFTP to verify library membership. Data charges may apply. Cancel to keep the previous catalog.` |
| 98 | `Check books` |
| 101 | `Recover as a new book?` |
| 104 | `\nDoxa will upload a verified copy with empty history. Positions, annotations and pending changes stay with the old generation. Its files remain under Leftover files.` |

</details>


<details>
<summary>CloudAdmin.kt · 37 entries</summary>

| Lines | Current wording |
|---|---|
| 53 | `Connect a library` |
| 56, 207 | `Personal SFTP` |
| 57 | `Owner` |
| 58 | `Reduced access` |
| 61 | `Keep your books on a server you control.` |
| 62 | `Offline · ` |
| 63 | `Connected · ` |
| 119 | `My profile` |
| 158 | `This phone` |
| 159 | `Connection` |
| 160, 198 | `Keys on this phone` |
| 174 | `Finish Owner setup` |
| 174 | `Verify the new key and connect` |
| 176 | `Finish joining` |
| 176 | `Review this phone’s reader access` |
| 180 | `I have an invitation` |
| 181 | `Scan invitation` |
| 181 | `Use the code on the other phone` |
| 188 | `I manage the server` |
| 189, 197 | `Set up with SSH` |
| 189 | `Use an existing account or recover access` |
| 192 | `Doxa does not provide a hosting account.` |
| 196, 205, 213 | `Finish linking` |
| 196 | `Review this device’s reading key` |
| 197 | `Continue with this phone’s key` |
| 201 | `Downloaded books are available. Transfers are paused.` |
| 205 | `Verify the reading key to complete the Cloud Librarian upgrade` |
| 207 | `Review the writing device before connecting` |
| 209 | `Reconnect` |
| 210 | `Reader access` |
| 210 | `Finish linking this phone` |
| 213 | `Review the reading key` |
| 214 | `Set up a device key` |
| 215 | `Verify this phone for everyday reading` |
| 216 | `Sign in with SSH` |
| 219 | `Review connection` |
| 221 | `Use only one writing device at a time.` |

</details>


<details>
<summary>CloudAuthorization.kt · 6 entries</summary>

| Lines | Current wording |
|---|---|
| 64 | `Owner key authorization expired. Authenticate again in Cloud Library.` |
| 98 | `An Owner key requires a secure screen lock. Set a PIN, pattern or password in Android Settings, or link an existing library with a device key.` |
| 103 | `Use the Owner key for full SSH access?` |
| 104 | `Confirm this Owner key action` |
| 104 | `For this library screen only, up to 15 minutes` |
| 114 | `Android couldn’t confirm your identity. Check the screen lock and try again.` |

</details>


<details>
<summary>CloudDialogs.kt · 48 entries</summary>

| Lines | Current wording |
|---|---|
| 69 | `One Thousand and One Books` |
| 73 | `Unlike Scheherazade, Doxa-tan has her limits.` |
| 76 | `Your SFTP-only library has reached the recommended maximum of 1,000 books.` |
| 77 | `These uploads would take your SFTP-only library past the recommended maximum of 1,000 books.` |
| 78 | `Beyond this limit, performance and data consistency are not guaranteed. ` |
| 79 | `Doxa-tan strongly recommends installing the Cloud Librarian helper.` |
| 84 | `Heed the librarian` |
| 90 | `Press on like the King of Thieves` |
| 92 | `Continue at your own risk` |
| 112 | `Add to your cloud library?` |
| 113 | `Choose where to keep ` |
| 113 | ` book(s).` |
| 114 | `Remember this answer for this library` |
| 115 | `Only on this device` |
| 116 | `Upload to cloud` |
| 121 | `Re-extract metadata?` |
| 122 | `Doxa can recover metadata from this device’s copy. The original file and record will stay unchanged. Covers stay on this device.` |
| 123, 133, 150, 161 | `Cancel` |
| 124 | `Re-extract metadata` |
| 129 | `Verify upload?` |
| 131 | `SFTP verification reads the entire file over your connection. Data charges may apply.` |
| 132 | `Doxa will check this device’s copy against the file held by the Cloud Librarian.` |
| 134 | `Verify` |
| 140 | `Permanently delete?` |
| 142 | ` on ` |
| 144 | `Delete this book for everyone and remove this device’s copy. Saved profile history stays on the server and cannot be used with a new copy of the book.` |
| 145 | `Remove ` |
| 145 | ` cloud files, the device copy and all bookmarks and annotations. A deletion record remains. An older fallback catalog can retain metadata until its slot is reused.` |
| 146 | `Confirmation ` |
| 147 | `Use only one writing device. SFTP cannot exclude other writers.` |
| 148 | `I understand this cannot be undone` |
| 151 | `Permanently delete` |
| 157 | `Delete on this device and hide?` |
| 159 | `Remove verified downloads here and hide these books on devices using this profile. The shared books stay in the library.` |
| 160 | `Remove verified downloads and hide these books on this device. The shared books stay in the library.` |
| 162 | `Delete on this device and hide` |
| 171 | `page ` |
| 172 | `chapter ` |
| 172 | `the saved position` |
| 174 | `Continue from $page on your other device?` |
| 175 | `Stay here` |
| 176 | `Continue` |
| 186 | `Note conflict` |
| 194 | `Note` |
| 195 | `Combine` |
| 196 | `Keep this one` |
| 198 | `Close` |
| 199 | `Save` |

</details>


<details>
<summary>CloudEnrollment.kt · 35 entries</summary>

| Lines | Current wording |
|---|---|
| 38 | ` If you started 5 invitations in the last hour across your devices, wait until the oldest is an hour old.` |
| 39 | `Check the limit of 5 active reading devices per user. An Owner can revoke an unused device.$rate ` |
| 40 | `If the limit hasn’t been reached, ask the server owner to check the 64 KiB authorized_keys limit.` |
| 43 | `Check for an open invitation from this device. Finish it, cancel it or wait up to 10 minutes for it to expire.` |
| 44 | `Check for an open invitation for this user on another Owner device or a pending library change. Finish it before inviting again.` |
| 45 | `The library is busy. Finish any pending change, then refresh the invitation status.` |
| 47 | `Access changed. Refresh the invitation status and check the user’s current permission before inviting again.` |
| 49 | `The device may already have joined. Refresh status and check the device list before trying to cancel again.` |
| 51 | `The server couldn’t confirm this invitation. Check your access and refresh status. Only forget local tracking if you have verified there is no open invitation.` |
| 89 | `Cannot read this device’s enrollment. Check local storage before creating another key.` |
| 115 | `The SSH server key changed. Ask the library owner to check the server before retrying.` |
| 117 | `Your permission changed. Reconnect in Reader access before linking a device.` |
| 120 | `This helper or library uses an incompatible access model. Ask the owner to verify the installed version.` |
| 121 | `Ask the Owner to check the device count and the 64 KiB limit for ~/.ssh/authorized_keys.` |
| 122 | `Check that the SSH account owns ~/.ssh (0700) and its regular authorized_keys file (0600). Use regular paths without symbolic or hard links.` |
| 123 | `There may be an outstanding invitation. Check or cancel it on the issuing device before trying again.` |
| 125 | `The server could not confirm this invitation. Check the Doxa section in ~/.ssh/authorized_keys and this device’s permissions. If no invitation exists, forget the local invitation.` |
| 126 | `Access denied. Ask the owner to check device access and issue a new invitation if needed.` |
| 139 | `Could not prepare the device key. Check the library, profile and root IDs and Android Keystore.` |
| 149 | `Check the device enrollment and finish pending changes before recovery.` |
| 151 | `Could not create a replacement reading key. Check Android Keystore and reopen SSH setup.` |
| 156 | `No replacement key was saved. Reopen SSH setup.` |
| 161 | `This recovery does not match the saved device. Check the server, library and original device name.` |
| 167 | `Could not verify this device. Check the network and retry. If access was revoked, ask for a new invitation.` |
| 189 | `Could not display an invitation. Check the connection and refresh its status before trying again.` |
| 203 | `Cannot check this invitation. Check the connection and refresh again.` |
| 212 | `Cancellation was not confirmed. Refresh to check the invitation before retrying.` |
| 222 | `Could not forget this invitation. Check local storage and reopen device linking.` |
| 236 | `This code needs a second approval. Update Doxa on both devices and request a new invitation.` |
| 241 | `This invitation appears expired. Check the device clock or request a new code.` |
| 249 | `This is not a valid Doxa invitation. Scan a fresh code from your other device.` |
| 270 | `Enter a device name of up to 64 UTF-8 bytes without control characters.` |
| 276 | `Couldn’t confirm enrollment. Retry with the saved device key or ask for a new invitation if no key was created.` |
| 277 | `The invitation expired. Request a fresh code.` |
| 305 | `Android could not forget this device key. Check local storage and try again.` |

</details>


<details>
<summary>CloudEnrollmentKeys.kt · 4 entries</summary>

| Lines | Current wording |
|---|---|
| 40 | `Owner recovery requires the owner credential store` |
| 102 | `A device key already exists. Verify it before linking again.` |
| 130 | `Android cannot open this device key. Link this device again with a new key.` |
| 145 | `This reading key belongs to the Owner key. Use Forget Owner key in Keys on this phone.` |

</details>


<details>
<summary>CloudInviteQr.kt · 10 entries</summary>

| Lines | Current wording |
|---|---|
| 45 | `One-time device invitation. Scan in Doxa on your other device.` |
| 74 | `Scan invitation` |
| 75 | `the invitation on your other device` |
| 98 | `Camera permission was denied. Allow camera access in Android app settings and try again.` |
| 100 | `Doxa needs camera access to scan $source. Frames stay on this device.` |
| 102 | `Doxa couldn’t open the camera. Check camera access, close other camera apps and try again.` |
| 104 | `Center the entire Doxa code in the square. Keep both devices steady.` |
| 120 | `Allow camera` |
| 121 | `Try again` |
| 125 | `Cancel` |

</details>


<details>
<summary>CloudLibraryDemo.kt · 12 entries</summary>

| Lines | Current wording |
|---|---|
| 83 | `Demo transfer animations` |
| 84 | `Simulate transfers for this session. No files are sent, saved or removed.` |
| 89 | `Reset demo` |
| 93 | `Doxa-tan, secret agent` |
| 94 | `Doxa-tan, construction worker` |
| 107 | `Show next job` |
| 131 | `Agent δ` |
| 142 | `Compose Content` |
| 143 | `Use prepared EPUB pages in reading and overview this session on Android 15+. Continuous scrolling is unchanged.` |
| 151 | `Slide` |
| 152 | `Classic curl` |
| 153 | `Rolling curl` |

</details>


<details>
<summary>CloudLibraryPreview.kt · 26 entries</summary>

| Lines | Current wording |
|---|---|
| 35 | `Upload to cloud` |
| 35, 43, 244 | `Local only` |
| 36 | `Download` |
| 36, 44, 244 | `Cloud only` |
| 37, 294 | `Remove download` |
| 37, 45, 244 | `Downloaded` |
| 131 | `Demo: downloaded, ` |
| 171 | `$action, ${book.cardTitle()}` |
| 233 | `Remove downloads` |
| 236 | `$label ($count)` |
| 244, 245 | `All` |
| 258 | `Storage policy` |
| 259, 264 | `On demand` |
| 259 | `Keep offline` |
| 259 | `Mirror` |
| 275 | `Automatically upload new books` |
| 276 | `Upload local files to the selected remote folder when you add them to your library.` |
| 282 | `File controls preview` |
| 287 | `Preview` |
| 296 | `Recovery controls preview` |
| 297 | `Missing file or lost access` |
| 299 | `Locate` |
| 299 | `Retry` |
| 299 | `Reconnect` |
| 303 | `Review conflict` |
| 304 | `Retry blocked deletion` |

</details>


<details>
<summary>CloudPage.kt · 12 entries</summary>

| Lines | Current wording |
|---|---|
| 12 | `Activity` |
| 12 | `People` |
| 12 | `Server` |
| 13 | `Transfer details` |
| 13 | `Transfer preferences` |
| 14 | `Library health` |
| 14 | `Verify library` |
| 14 | `Library issues` |
| 15 | `Connection` |
| 15 | `Keys on this phone` |
| 15 | `Security status` |
| 15 | `Sharing` |

</details>


<details>
<summary>CloudPeoplePage.kt · 8 entries</summary>

| Lines | Current wording |
|---|---|
| 29 | `People` |
| 29 | `My devices` |
| 30 | `My profile` |
| 32 | `Change permission` |
| 33 | `Revoke this device?` |
| 34 | `Revoke access?` |
| 35 | `Review pending change` |
| 36 | `Forget the local retry?` |

</details>


<details>
<summary>CloudQrCamera.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 30 | `Doxa QR` |

</details>


<details>
<summary>CloudReading.kt · 4 entries</summary>

| Lines | Current wording |
|---|---|
| 51 | `$count books need attention. $first` |
| 271, 286 | `Device time looks wrong. Changes are saved here.` |
| 282 | `Saved annotation history is damaged. Local edits were kept. Restore the reading data before retrying.` |
| 308 | `Check device time.` |

</details>


<details>
<summary>CloudServer.kt · 29 entries</summary>

| Lines | Current wording |
|---|---|
| 42, 96 | `Cloud Librarian` |
| 45 | `Offline` |
| 46 | `Reconnect to this library to check the current session.` |
| 47, 96 | `Personal SFTP` |
| 48 | `This phone is using SFTP directly. Use only one writing device at a time.` |
| 51 | `Active` |
| 52 | `Cloud Librarian answered for this library and folder when this phone connected.` |
| 53, 63, 65, 67 | `Unverified` |
| 54 | `Reconnect to confirm the helper and the library folder.` |
| 57, 59 | `SSH key management` |
| 57 | `Doxa key file` |
| 58 | `Doxa uses authorized_keys. With QR invitations enabled, Doxa manages a marked section. Owner keys stay outside it.` |
| 59 | `Unavailable` |
| 60 | `Key management for invitations requires an active Cloud Librarian connection.` |
| 63 | `Virtual environment` |
| 64 | `Doxa cannot tell if this server runs in a VM or container. Check which host files and services the library account can reach.` |
| 65 | `Dedicated account` |
| 66 | `Doxa cannot tell who else uses this login. A separate Linux account limits access to personal files.` |
| 67 | `Independent backup` |
| 68 | `Keep a separate backup the library account cannot change. Check its schedule and try restoring a copy elsewhere.` |
| 79 | `Security status` |
| 90 | `These checks describe the current configuration. They cannot guarantee server security.` |
| 93 | `Manage` |
| 95 | `Library health` |
| 95 | `Rebuild or verify` |
| 96 | `Sharing` |
| 98 | `Connection` |
| 99 | `Keys on this phone` |
| 105 | `View security status` |

</details>


<details>
<summary>CloudShelves.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 225 | `Shelves changed during refresh. Refresh again to merge the edits.` |

</details>


<details>
<summary>CloudVault.kt · 20 entries</summary>

| Lines | Current wording |
|---|---|
| 54 | `StrongBox` |
| 55 | `Hardware-backed` |
| 56 | `Software` |
| 57 | `Security level unknown` |
| 63 | `Android couldn’t confirm hardware protection for this Owner key. Use your SSH key to connect once, or set up an Owner key on a device with hardware-backed Android Keystore.` |
| 91 | `Choose an RSA or P-256 SSH key.` |
| 100 | `Use an absolute Cloud Librarian path and folder with letters, digits, dots, underscores or hyphens.` |
| 123 | `Invalid public key. Forget this key and generate a new one.` |
| 144 | `SSH entry too long. Use a shorter library path.` |
| 167 | `The saved Owner key belongs to another device or library. Check Keys on this phone.` |
| 233 | `Finish forgetting the old Owner key before creating a replacement.` |
| 234 | `Forget the previous key before generating a replacement.` |
| 236 | `Set a secure screen lock before saving an Owner key.` |
| 288 | `Android couldn’t save the key. Check your screen lock and try generating a new key.` |
| 300 | `No matching device key. Set up device access in Cloud Library.` |
| 314 | `Finish forgetting this Owner key in Keys on this phone before signing in.` |
| 316 | `Open Keys on this phone → Add an Owner key and verify this phone’s Owner key first.` |
| 318 | `This Owner key belongs to a different connection. Check the server and folder.` |
| 339 | `Android couldn’t verify the saved Owner key. Check your screen lock or use the setup key for a one-time connection.` |
| 369 | `Android can’t open this key. Forget it in Cloud Library and enroll a replacement.` |

</details>


<details>
<summary>DeviceKeySecurity.kt · 3 entries</summary>

| Lines | Current wording |
|---|---|
| 37 | `Checking Android Keystore…` |
| 43 | `Android Keystore · $level` |
| 47 | `Key protection unavailable. Reopen Cloud Library and check this device’s key.` |

</details>


<details>
<summary>InvitedOwner.kt · 34 entries</summary>

| Lines | Current wording |
|---|---|
| 84 | `Couldn’t save enrollment. Check storage and retry on this phone.` |
| 94 | `The saved invitation is unreadable. Cancel setup and scan a new invitation.` |
| 95 | `Finish forgetting the previous Owner key in Keys on this phone.` |
| 97 | `The saved Owner key has changed or is missing. Cancel setup and check Keys on this phone before starting again.` |
| 100 | `This phone already has a reading key. Check its library in Keys on this phone before enrolling.` |
| 103 | `Finish the current library connection or pending transfers before enrolling this phone.` |
| 116 | `This code is for a linked phone. Open Keys on this phone → Add an Owner key to scan it.` |
| 118 | `This invitation is for a different account, library or profile. Scan a fresh code for the original library.` |
| 124 | `Couldn’t read this invitation. Scan a fresh Full access invitation.` |
| 193 | `Check approval and the server connection, then retry Verify access and connect.` |
| 194 | `Couldn’t sign the request. Check the screen lock and Android Keystore, then retry.` |
| 217 | `Cancel setup on this phone?` |
| 218 | `Canceling leaves any saved keys and server access in place. To remove this phone’s Owner key from the server and phone, choose Forget Owner key in Keys on this phone.` |
| 219, 272 | `Cancel setup` |
| 220 | `Keep setting up` |
| 232 | `Full SSH access` |
| 234 | `$account@$host:$port\n$root` |
| 236 | `Reopen Cloud Library to authenticate on this phone.` |
| 238 | `Continue only if you scanned the invitation directly from your other phone and control this account. Full access lets this phone run commands and change SSH keys.` |
| 239 | `Android keeps a separate hardware-backed Owner key on this phone. Removing the screen lock invalidates it.` |
| 241 | `Device name` |
| 242 | `Use 1–64 UTF-8 bytes without control characters.` |
| 243 | `Device · ` |
| 245 | `On the inviting phone, tap Scan key request and scan this code directly from this screen.` |
| 255 | `Full access request. Scan on the inviting phone.` |
| 256 | `Couldn’t display the request. Scan a fresh invitation to retry.` |
| 259 | `After approval, verify SSH access. Doxa will add a separate reading key to this account for everyday use.` |
| 261 | `Verify access and connect` |
| 264 | `Invitation expired. If the other phone hasn’t approved the request, scan a fresh invitation for the same library.` |
| 267 | `Show request with saved key` |
| 267 | `Confirm account and generate Owner key` |
| 271 | `Scan a fresh invitation` |
| 275 | `Scan Full access invitation` |
| 275 | `the Full access invitation on the other owner phone` |

</details>


<details>
<summary>InvitedOwnerConnection.kt · 7 entries</summary>

| Lines | Current wording |
|---|---|
| 19 | `Check the saved Owner key and finish any previous connection before joining this library.` |
| 25 | `Invitation cannot install a helper` |
| 33 | `Review the server, library and owner profile with the inviting phone.` |
| 49 | `Check the reading key and retry Verify access and connect.` |
| 56 | `Owner access granted. Reading setup incomplete. ` |
| 57 | `Check the connection and retry Verify access and connect on this phone.` |
| 58 | `Couldn’t verify the new Owner key. Confirm approval on the other phone, then try again.` |

</details>


<details>
<summary>LibrarySelectionSheet.kt · 52 entries</summary>

| Lines | Current wording |
|---|---|
| 154 | `Reconnect` |
| 170, 317 | `Add to shelf` |
| 172 | `Mark as finished (${unfinished.size})` |
| 172 | `Mark as finished` |
| 176 | `Mark not finished (${finished.size})` |
| 176 | `Mark not finished` |
| 180 | `Copy properties to…` |
| 182 | `More` |
| 186 | `Pin / unpin` |
| 187 | `Tags` |
| 188 | `Select all` |
| 189 | `Book info` |
| 190 | `Export original` |
| 195 | `Refresh reading data` |
| 198 | `Re-extract metadata` |
| 199 | `Hide` |
| 201 | `Verify upload` |
| 203 | `Note conflict` |
| 207 | `Share` |
| 208 | `Export annotations` |
| 212 | `More actions` |
| 230 | `Done` |
| 286 | `Collapse actions` |
| 286 | `Expand actions` |
| 318 | `View all` |
| 324 | `New shelf` |
| 344 | `Select only cloud books to remove downloads and hide them, or only local books to delete them.` |
| 347 | `Permanent cloud deletion requires Cloud Librarian. You can remove downloads or hide books.` |
| 357 | `Remove from shelf` |
| 357 | `Delete on this device and hide` |
| 357, 415 | `Permanently delete` |
| 379 | `${books.size} books` |
| 382 | `Permanently delete $subject?` |
| 386 | `cloud copies on $cloudHost` |
| 387 | `device copies and cloud copies on $cloudHost` |
| 388 | `remote copies` |
| 389 | `local and remote copies` |
| 390 | `local copies` |
| 394 | `Deletion would affect the $copies and all bookmarks and annotations. No files will be deleted.` |
| 396 | `Retry` |
| 398 | `This will delete the $copies, along with all bookmarks and annotations. This cannot be undone.` |
| 403 | `I understand this cannot be undone` |
| 407 | `Original files in linked folders will also be deleted:` |
| 412, 439 | `Cancel` |
| 431 | `The selected books are now closed.` |
| 432 | `“${open.single().cardTitle()}” is open. Doxa will close it before removing the download.` |
| 433 | `Doxa will close ${open.size} open books before removing the selected downloads.` |
| 437 | `Remove download?` |
| 437 | `Remove ${downloads.size} downloads?` |
| 438 | `$subject Cloud Library will keep your reading progress, annotations, and a copy of each book.` |
| 445 | `Remove` |
| 445 | `Close and remove` |

</details>


<details>
<summary>LibrarySftp.kt · 31 entries</summary>

| Lines | Current wording |
|---|---|
| 193 | `Cloud Librarian refused the request (${e.reason}). Check the device grant and SSH authorization, then reconnect.` |
| 231 | `Finish the current transfer before changing access.` |
| 235 | `Disconnect before changing Cloud Librarian access.` |
| 239 | `Sign in with the saved Owner key on a phone without an existing reader connection.` |
| 249 | `The reading key was registered but sign-in failed. Check the server and retry SSH setup with the same Owner key.` |
| 254 | `Setup is pending. Check the reading key in Finish linking. If missing, install its exact public line, then verify again.` |
| 262 | `Owner profile recovered. Revoke lost devices in People → My devices and remove any lost Owner keys from authorized_keys.` |
| 285 | `Verify the reading key in Finish linking before reconnecting.` |
| 290, 305 | `Finish the current transfer before connecting.` |
| 314 | `Access updated · ` |
| 314 | `. Previous transfers and edits remain paused.` |
| 343, 358, 371, 435 | `Wait for the current library operation to finish.` |
| 364 | `Device key forgotten. Profile and downloads kept. Revoke the old public key on the server.` |
| 368, 464 | `Finish or cancel pending transfers before forgetting this library.` |
| 377 | `The owner key could not be removed. Check Android Keystore and retry.` |
| 407 | `Link a device key to reconnect.` |
| 411 | `This key belongs to a different library. Forget the device key and link this library.` |
| 413 | `Wait for the current transfer to finish.` |
| 451 | `Owner key cleanup is incomplete. Check Android storage and retry Forget Owner key.` |
| 462 | `Finish all transfers and any personal SFTP session before forgetting access.` |
| 466 | `The saved key is unreadable. Check authorized_keys on the server before removing the local entry.` |
| 478 | `Owner key removed from the server and this phone.` |
| 479 | `Owner key forgotten on this phone. Server entries were left unchanged.` |
| 480 | ` Revoke the reading grant separately from another device.` |
| 511 | `Setup public key deauthorized on ${target.user}@${target.host}:${target.port}. Connect with this phone’s saved Owner key.` |
| 515 | `Couldn’t confirm deauthorization. Check ~/.ssh/authorized_keys for ${expected.setup.fingerprint} on ${target.user}@${target.host}:${target.port}. The new Owner key is still saved.` |
| 525 | `Open SSH setup for this account and finish any pending connection before adding a key.` |
| 538 | `Owner key verified. Use the saved key to connect. Password login is still enabled on the server.` |
| 545 | `Owner key verified. Doxa couldn’t confirm a single unrestricted entry for the setup key. Nothing was removed. Connect with the saved Owner key and check ~/.ssh/authorized_keys manually if you want to revoke the setup key.` |
| 564 | `Check the server fingerprint before signing in.` |
| 576 | `Enter the SSH password or choose an Owner key.` |

</details>


<details>
<summary>LibrarySftpSettings.kt · 32 entries</summary>

| Lines | Current wording |
|---|---|
| 25 | `SSH` |
| 135 | `Choose a readable SSH private key up to 128 KiB.` |
| 146 | `Install Cloud Librarian` |
| 146 | `Set up with SSH` |
| 151 | `Host` |
| 152 | `Port` |
| 155 | `Username` |
| 156 | `Absolute folder path` |
| 157 | `Use a dedicated folder that already exists.` |
| 158 | `$user@$host:$port$folder` |
| 161 | `Verify this fingerprint before connecting.` |
| 162 | `Edit server` |
| 167 | `Lock full access` |
| 170 | `Full access can change every file the SSH account controls, including other keys. Use a dedicated library account. Setup ends before reading or transfers start.` |
| 172 | `If this key isn’t installed yet, add its public line to ~/.ssh/authorized_keys outside the Doxa section. To use your original login, uncheck Use saved Owner key.` |
| 173 | `Owner key` |
| 176 | `Use saved Owner key` |
| 181 | `Password` |
| 182 | `SSH key` |
| 189 | `Generate an Owner key on this device` |
| 192 | `Choose private key` |
| 192 | `Change private key` |
| 194 | `Use file` |
| 194 | `Paste private key` |
| 196 | `RSA or P-256 key` |
| 200 | `Passphrase (optional)` |
| 200 | `Setup password` |
| 208 | `This keyfile or pasted key is for setup only. Doxa doesn’t save it or its passphrase.` |
| 255 | `Check server` |
| 256 | `Trust and connect` |
| 257 | `Connect` |
| 266 | `OK` |

</details>


<details>
<summary>LibraryUsers.kt · 9 entries</summary>

| Lines | Current wording |
|---|---|
| 149 | `The SSH host key changed. Check the server fingerprint before retrying.` |
| 151 | `Your permission changed. Reconnect in Reader access to review it.` |
| 155 | `Another access change is in progress. Wait for it to finish, then refresh.` |
| 156 | `Access denied. Check your device and permissions with the library owner.` |
| 157 | `Access changed on another device. Refresh the list and review the current permissions.` |
| 159 | `Couldn’t confirm the device list or access change. Check the connection and refresh before retrying.` |
| 171 | `Reconnect the linked owner device before managing users.` |
| 182 | `No installation during user management` |
| 227 | `Reconnect with your device key, then try again.` |

</details>


<details>
<summary>LibraryUsersDialog.kt · 62 entries</summary>

| Lines | Current wording |
|---|---|
| 28 | `Reader key` |
| 28 | `Device key` |
| 42, 164 | `My profile` |
| 44 | `Owner · Full access` |
| 46 | `Owner · Reduced access` |
| 49 | `My devices` |
| 53 | `Review device invitation` |
| 53, 195 | `Add my device` |
| 54, 69 | `Check its status or cancel it` |
| 54 | `Share my profile and reading history` |
| 59, 186 | `This phone` |
| 62, 156 | `Other readers` |
| 63 | `View people` |
| 63 | `Use the Owner key to manage permissions and devices` |
| 67 | `Finish the invitation for your device before inviting a reader.` |
| 68 | `Review reader invitation` |
| 68, 169 | `Invite` |
| 69 | `Add a reader or link an existing profile` |
| 77 | `Use a phone with an Owner key to invite other people or change permissions.` |
| 91 | `Confirm your identity to see people and devices.` |
| 91 | `Load your linked devices.` |
| 92 | `Try again` |
| 99 | `Refresh` |
| 105 | `Change permission` |
| 105 | `Applies to all linked devices` |
| 110 | `Profile ID` |
| 113 | `Revoke access…` |
| 113 | `All devices and invitations` |
| 124 | `Revoke device…` |
| 124 | `Keeps other devices linked` |
| 131 | `Only this device loses library access. Existing downloads remain. Other devices keep access.` |
| 132 | `An Owner key still grants SSH access. Remove its public line separately to retire this phone.` |
| 133 | `Revoke device` |
| 140 | `This clears the retry for ${change.user.displayName} on this phone. It cannot undo a change on the server. Check the current permission before making another change.` |
| 141 | `Forget local retry` |
| 149 | `Unconfirmed change` |
| 150 | `Review pending change` |
| 151 | `Forget local retry…` |
| 155 | `You` |
| 157 | `Pending invitations` |
| 158 | `Revoked access` |
| 173 | `Owner` |
| 174 | `1 device` |
| 174 | `$deviceCount devices` |
| 181 | `Devices` |
| 182 | `No linked devices` |
| 185, 257 | `Revoked` |
| 187, 258 | `Owner profile` |
| 197 | `Add device` |
| 197 | `Keep this profile and permission` |
| 207 | `This change applies to one linked device.` |
| 208 | `Permission applies to all ${user.deviceCount} linked devices.` |
| 218 | ` · Current` |
| 227 | `Save permission` |
| 232 | `Earlier transfers and edits will pause for review.` |
| 233 | `Reading history stays on the server. New activity stays on each device.` |
| 242 | `All linked devices and open invitations lose access. Existing downloads and reading history are kept. A new invitation creates a separate profile.` |
| 243 | `Revoke access` |
| 249 | `Retry permission change` |
| 255 | ` · This phone` |
| 261 | `Linked ` |
| 262 | `Issued by ` |

</details>


<details>
<summary>OwnerHandoff.kt · 7 entries</summary>

| Lines | Current wording |
|---|---|
| 74 | `Reconnect the paired Owner key before switching writers.` |
| 130 | `The SSH host key changed. Verify the server fingerprint before trying again.` |
| 134 | `The library is busy or changed. Close other writers, finish outstanding work and review again.` |
| 136 | `Couldn’t confirm this handoff. Check the SSH connection, owner identity and unfinished transfers, then review again.` |
| 146 | `Sharing is paused. Review again to remove Cloud Librarian or resume sharing.` |
| 147 | `Cloud Librarian removed. Review again to start a personal SFTP session.` |
| 148 | `Cloud Librarian installed. Review users and devices before resuming sharing.` |

</details>


<details>
<summary>OwnerHandoffDialog.kt · 27 entries</summary>

| Lines | Current wording |
|---|---|
| 17 | `Library sharing` |
| 22 | `Checking the library…` |
| 24 | `Review the server with your Owner key. Switching to personal SFTP pauses all shared access. Other users keep their data.` |
| 25 | `Only one owner device can write at a time in personal SFTP. If a transfer was interrupted, reconnect the last writer first.` |
| 28 | `$account@$host:$port$root` |
| 29 | `Server key · $fingerprint` |
| 31 | `Revision ` |
| 32 | `Sharing active` |
| 33 | `Sharing paused` |
| 34 | `Personal SFTP` |
| 39 | `Owner` |
| 42 | ` · Revoked` |
| 48 | `Sharing has resumed. Verify this phone’s reading key to reconnect.` |
| 49 | `Reconnect reading key` |
| 52 | `Pause access for all linked devices. Cloud Librarian stays installed until you approve its removal separately.` |
| 54 | `Removing Cloud Librarian affects the whole SSH account, including other libraries using this executable. The library and SSH keys stay in place.` |
| 56 | `Or resume sharing with the users and devices reviewed above. Revoked devices stay revoked.` |
| 59 | `Start a personal session on this phone, or reinstall Cloud Librarian to prepare for sharing. Reinstallation alone keeps sharing paused.` |
| 65 | `I’ve stopped all other writers. No other device will write until I finish.` |
| 72 | `Pause sharing` |
| 74 | `Remove Cloud Librarian` |
| 75 | `Resume sharing` |
| 78 | `Start personal SFTP session` |
| 79 | `Reinstall Cloud Librarian` |
| 80 | `An unfinished upload must be reconciled on the last writing phone.` |
| 89 | `Review server` |
| 89 | `Refresh` |

</details>


<details>
<summary>OwnerInvite.kt · 28 entries</summary>

| Lines | Current wording |
|---|---|
| 48 | `Reconnect the owner phone and finish any transfers before inviting another owner.` |
| 54 | `Check the library connection and device clock before creating another invitation.` |
| 65 | `Scan the key request from the phone that received this invitation. If it expired, create a new invitation.` |
| 89 | `Couldn’t confirm the Owner key. Try connecting on the new phone first. If needed, retry with that same key.` |
| 102 | `For myself` |
| 104 | `For someone else` |
| 107 | `Existing owner ID · Share my reading history and shelves.` |
| 108 | `Separate profile · No access to your personal reading history.` |
| 120 | `Owner key authorized` |
| 121 | `On the new phone, tap Verify access and connect. Doxa will set up its reading key automatically.` |
| 125 | `Choose permissions` |
| 127 | `Full access` |
| 129 | `Reduced access` |
| 134 | `Manage books, including permanent deletion. No SSH access or user administration.` |
| 135 | `Anyone who scans this code first can read and manage your books as you. Show it only to your own phone.` |
| 136 | `Show invitation QR` |
| 139 | `Anyone who can unlock the new phone and use its Owner key controls the entire library and SSH account. Removing the device from Doxa won’t revoke SSH access.` |
| 147 | `Invitation expired. Invite the same phone again with its saved key.` |
| 148 | `New invitation` |
| 157 | `Couldn’t display this invitation. Check the server address and folder length.` |
| 160 | `On the new phone, open Cloud Library → Scan invitation. Then scan its request here.` |
| 162, 169 | `$account@$host:$port$root` |
| 164 | `Full access invitation` |
| 165, 179 | `Scan key request` |
| 171 | `Only authorize a request scanned directly from the new phone. Make sure nobody else is editing this account’s SSH keys.` |
| 174 | `Authorize device` |
| 175 | `Scan another request` |
| 179 | `the request on the new phone` |

</details>


<details>
<summary>OwnerKeyRetirement.kt · 3 entries</summary>

| Lines | Current wording |
|---|---|
| 19 | `The Owner key changed. Review the current key before deleting it.` |
| 46 | `Server removal unconfirmed. This phone kept the Owner key. ` |
| 47 | `Check the connection and retry. If the key is no longer installed, verify its absence in authorized_keys before finishing locally.` |

</details>


<details>
<summary>OwnerLinksDialog.kt · 66 entries</summary>

| Lines | Current wording |
|---|---|
| 58 | `Join with full access` |
| 59 | `Forget this key?` |
| 60 | `Add my device` |
| 61 | `Link this device?` |
| 62 | `Finish linking` |
| 63 | `Link your other device` |
| 64 | `Set up this device` |
| 65 | `Link devices` |
| 78 | `This permanently deletes this phone’s device key. You’ll need a new invitation or manual setup to reconnect.` |
| 79 | `Server access and any outstanding invitation will remain. Cancel invitations and revoke the device on the server first.` |
| 89 | `Delete local key` |
| 96 | `Connecting with this device’s new key…` |
| 98 | `Scan the one-time invitation shown on a linked phone to join a library or add this device to your profile.` |
| 100 | `Scan invitation` |
| 102 | `Starting a new library? Go back and choose Set up with SSH.` |
| 122 | `Server key` |
| 128 | `Library\n$library\nUser ID\n$profile\nRoot ID\n$rootId` |
| 148 | `Give this device a name you’ll recognize in the library.` |
| 149 | `Device name` |
| 151 | `Owner profile · Manager` |
| 154 | `This phone will register its name and public key with the library.` |
| 155 | `The library owner can access reading data on the server.` |
| 160 | `Link this device` |
| 161 | `Invitation expires at ` |
| 179 | `Recovery for ${link.recoveryLabel} is pending. Use the saved Owner key to retry with this same device.` |
| 180, 226, 254 | `This device` |
| 184 | `Resume owner recovery` |
| 189 | `Your profile · ` |
| 195 | `This phone saved its key for $claim. Retry the connection to finish linking.` |
| 203 | `Add my other device` |
| 204 | `Share your reading history and ` |
| 204 | ` permission. Anyone with this code can join. Only show it to a device you control.` |
| 207 | `Show one-time QR code` |
| 219 | `Connect to library` |
| 219 | `Verify access and connect` |
| 222 | `Hide connection details` |
| 222 | `Connection details` |
| 228 | `Grant ID\n${device.grantId}` |
| 230 | `This device key is paired with the Owner key. To remove both, choose Keys on this phone → Forget Owner key.` |
| 233 | `To remove this device key, use Connection → Forget connection.` |
| 235 | `Forget device key` |
| 241 | `Check the SSH home directory, then append the entire public line to ~/.ssh/authorized_keys outside the Doxa section. Keep the Owner key in place.` |
| 243 | `SSH home directory` |
| 246 | `Enter an absolute home path without spaces or shell characters.` |
| 251 | `Device public key` |
| 252 | `Copy public key line` |
| 256 | `Hide public key line` |
| 256 | `Show public key line` |
| 260 | `Resume SSH setup with this key` |
| 318 | `This code appears to have expired. Refresh status to check whether the device joined before it expired.` |
| 320 | `Keep this code private. The first person to use it gets access without another approval.` |
| 322 | `On the new phone, open Cloud Library → Scan invitation. Once connected, you can close this screen.` |
| 323 | `Expires at ` |
| 326 | `Refresh the status to see if the device joined. If it hasn’t joined, cancel this invitation before showing a new code.` |
| 328 | `Refresh status` |
| 329 | `Cancel invitation` |
| 332 | `Forget invitation on this device` |
| 335 | `Stop tracking this invitation?` |
| 336 | `This cannot cancel an invitation on the server. Anyone with the code can still join until it expires, up to ten minutes.` |
| 342 | `Forget invitation` |
| 344 | `Keep tracking` |
| 353 | `Device linked` |
| 355 | `If you don’t recognize this device, revoke it from the device list.` |
| 358 | `Invitation cancelled.` |
| 359 | `This invitation was disputed. Check both devices before inviting again.` |
| 360 | `Invitation expired. Create a fresh invitation to try again.` |

</details>


<details>
<summary>OwnerRecovery.kt · 21 entries</summary>

| Lines | Current wording |
|---|---|
| 26 | `Review the active library and device name before confirming recovery.` |
| 42 | `If QR invitations were never enabled, enable them during recovery to create the managed key section.` |
| 44 | `Check the Doxa section of authorized_keys and the saved device grant before retrying.` |
| 46 | `Check the connection and the managed section of authorized_keys.` |
| 48 | `Recovery is unconfirmed. $hint Retry SSH setup with the saved Owner key and the same device.` |
| 63 | `Recover owner access` |
| 63 | `Resume owner recovery` |
| 67 | `$account@$host:$port$root` |
| 68 | `Library $libraryId` |
| 70 | `Owner profile ${request.profileId}` |
| 72 | `Still have a linked phone? Choose Scan invitation in Cloud Library.` |
| 75 | `Recovery requires a saved Owner key. Return to SSH setup and sign in with an Owner key installed on this account.` |
| 77 | `Recover this profile with a restricted reading key for this phone. Books and reading history stay in place. Lost devices keep access until you revoke them.` |
| 80 | `Device name` |
| 81 | `Use 1–64 UTF-8 bytes without control characters.` |
| 83 | `Device $pending` |
| 88 | `Enable QR invitations if needed. Select this if the account has never had a Doxa key section.` |
| 92 | `I control this account, have stopped other key editors and approve adding this device to the Doxa section of ~/.ssh/authorized_keys.` |
| 101 | `Recover access` |
| 101 | `Resume recovery` |
| 104 | `Cancel` |

</details>


<details>
<summary>PrimaryLibrary.kt · 111 entries</summary>

| Lines | Current wording |
|---|---|
| 78, 1209 | `Remove download` |
| 79 | `SSH disconnected before the cloud copy could be verified. Download kept. Reconnect and try Remove download again.` |
| 80 | `SSH disconnected during $operation. Check the network and reconnect in Cloud Library.` |
| 82 | `Library conflict` |
| 82 | `Conflicting versions of this book were found. Open Cloud Library and choose Verify library.` |
| 83 | `Another device is writing to this library. Wait for it to finish and refresh.` |
| 84 | `The server denied this operation. Check write permission for your SSH account.` |
| 85 | `Remote command did not complete` |
| 85 | `The helper didn’t finish. Reconnect and refresh before retrying.` |
| 87 | `$operation failed on the server (${error.reason}). Reconnect and verify the library before retrying.` |
| 90 | `${error.reason}. Open Cloud Library and choose Verify library before removing any copy.` |
| 91 | `Access denied during $operation. Check file access and your SSH account permissions.` |
| 92 | `File unavailable during $operation. Check that the file still exists and Doxa can open it.` |
| 93 | `$operation stopped while reading or writing data. Check the connection and available storage.` |
| 94 | `$operation couldn’t finish. Pull down to refresh. If it fails again, reconnect in Cloud Library.` |
| 118 | `Library access changed. Review the current permission and request the transfer again.` |
| 147 | `Sign in to resume.` |
| 155 | `Only a manager or owner can change or verify the shared library. Your local files are unchanged.` |
| 219, 1006, 1018 | `Book` |
| 219, 856 | `Sign in to resume` |
| 243 | `Cached library unavailable. Reconnect and refresh to reload it.` |
| 251 | `Bookshelves` |
| 291 | `Deleted on another device. Unsent edits remain here for review.` |
| 320 | `Check local copy` |
| 323 | `Keep a matching local copy on this device before recovery.` |
| 332 | `Recover as a new book` |
| 335, 1021, 1022, 1057 | `Waiting for Wi-Fi` |
| 336 | `Local copy changed` |
| 340 | `Recovered as a new book with empty history. Previous files remain under Leftover files.` |
| 375 | `Library revision decreased. Review the remote store.` |
| 380 | `Unavailable metadata` |
| 381 | `Catalog rebuild incomplete. Previous catalog kept. Open Library health → Review issues.` |
| 407 | `Shared catalog updated` |
| 408 | `Shared catalog not updated. Local catalog kept.` |
| 409 | `Shared catalog update unconfirmed. Local catalog kept.` |
| 454 | `Checking library` |
| 461 | `Cancelled · ready to resume` |
| 462 | `Cancelled` |
| 473 | `Access changed · start a new transfer after reconnecting` |
| 478 | `Your library permission changed. Transfers and edits are paused. Reconnect in Reader access to review it.` |
| 479 | `Access denied. Check this device with the library owner before reconnecting. Local files and edits are kept.` |
| 490 | `The downloaded file could not be verified. Refresh and retry, or ask the library owner to verify the book.` |
| 494, 1071, 1076 | `Uploaded · verification pending` |
| 495, 1071 | `Verification pending` |
| 503 | `Waiting to resume` |
| 512 | `Delete on this device and hide` |
| 534 | `Refresh reading data` |
| 559 | `Re-extract metadata` |
| 566 | `No metadata found. Original kept.` |
| 571 | `Checked ` |
| 571 | `. User edits take priority. The original record and cover are unchanged.` |
| 578 | `Export original` |
| 584 | `Reading` |
| 623 | `Reconnect and refresh your personal library before activating Cloud Librarian.` |
| 627 | `Reconnect and refresh personal SFTP to finish pending transfers, reading data and shelf changes first.` |
| 636 | `Reconnect the previous writer and finish transfers, reading changes and shelf updates first.` |
| 722 | `Cloud Library` |
| 736 | `Deletion could not be confirmed. Local files kept. Verify the library before making more changes.` |
| 742 | `Deletion did not complete. Your local copy was kept. Review the book before trying again.` |
| 743 | `Book retired. Review leftover files on the server. Local files were kept.` |
| 744 | `Remote deletion confirmed. Review any local copy separately.` |
| 751 | `Catalog rebuilt on this device · ` |
| 751 | ` books · ` |
| 752 | `Read-only. No remote files changed.` |
| 768 | `Refresh library` |
| 771 | `Verify library` |
| 780 | `Verifying ` |
| 780 | ` of ` |
| 784, 1072, 1073, 1077 | `Verifying` |
| 786 | `Verification cancelled. Checked $completed of ` |
| 787 | ` issues so far.\n` |
| 793 | `Verified ` |
| 812, 1065 | `Already in your cloud library.` |
| 848 | `Unavailable metadata. Add a matching local copy and rebuild the catalog to identify its format.` |
| 879 | `Hashing` |
| 886 | `Cloud uploads` |
| 934 | `Library revision decreased. Check the server before retrying.` |
| 947 | `The server could not confirm the interrupted upload. Check the library and reconnect before retrying.` |
| 969 | `A transfer was queued with different permissions. Reconnect with the original grant before retrying.` |
| 971 | `A pending transfer needs the original library grant. Reconnect with that device key.` |
| 988, 1154 | `Confirm SFTP upload` |
| 1013 | `Deleted remotely` |
| 1015 | `Deleted on another device. Local copy and reading data kept for review.` |
| 1035, 1259 | `Local file changed` |
| 1039 | `Already downloaded under this profile. Your separate local copy and reading history are unchanged.` |
| 1059 | `Uploading` |
| 1067 | `Length mismatch` |
| 1095 | `This download no longer matches the selected cloud book. Refresh the library and check the local copy.` |
| 1102 | `A different local file occupies this download. File kept. Check the local copy before retrying.` |
| 1108, 1225 | `The book changed during verification. Download kept. Refresh and select it again.` |
| 1119 | `Downloading` |
| 1139 | `The local entry changed or belongs to a linked folder. Refresh the library and check the local copy.` |
| 1181 | `Reading data` |
| 1194 | `Saving reading data` |
| 1208 | `Review one cloud book at a time.` |
| 1209 | `Prepare deletion` |
| 1213 | `This book is no longer in the cloud catalog. Refresh the library and select it again.` |
| 1215 | `Original kept. Review the damaged book in Library health → Review issues.` |
| 1221 | `This download is already gone. Refresh the library.` |
| 1238 | `The local copy moved or is no longer available. Refresh and select the book again.` |
| 1239 | `This file belongs to a linked folder. Manage it in that folder.` |
| 1247 | `Doxa can’t locate the local file. Restore it or select the file again.` |
| 1252 | `Original kept. Check the local file path.` |
| 1256 | `Original kept. Unsupported local source.` |
| 1266 | `The local library entry changed. File kept. Refresh and select it again.` |
| 1269 | `Doxa couldn’t delete the file or restore its library entry. Reopen the local file.` |
| 1270 | `Android couldn’t delete the file. Download kept. Close other apps using it and try again.` |
| 1288 | `Remove download first. The original outside Doxa will be kept.` |
| 1292 | `A previous deletion is awaiting confirmation from the server. Refresh before deleting another book.` |
| 1309 | `Permanently deleted.` |
| 1309 | `Book retired · Leftover files need review.` |

</details>


<details>
<summary>PublicKeyFile.kt · 6 entries</summary>

| Lines | Current wording |
|---|---|
| 56 | `The public key line changed. Check the current line and save it again.` |
| 66 | `Public key saved.` |
| 70 | `Couldn’t save the public key. Check available space or choose another folder.` |
| 78 | `Invalid public key line. Reopen Keys on this phone and check the key.` |
| 85 | `Couldn’t open Android’s file picker. Use Copy public key line instead.` |
| 88 | `Save public key (.pub)` |

</details>


<details>
<summary>ReaderCredentials.kt · 9 entries</summary>

| Lines | Current wording |
|---|---|
| 47 | `The reader grant or permission history changed unexpectedly. Check the library and device with the owner.` |
| 53 | `This device key does not match the invitation. Ask for a fresh code.` |
| 72 | `A reader key already exists. Finish linking or forget it before starting again.` |
| 75 | `Enter a device name of up to 64 UTF-8 bytes without control characters.` |
| 115 | `Forget the unfinished reader key and scan a fresh invitation.` |
| 150 | `The saved reader key or approval changed. Reopen Cloud Library before retrying.` |
| 156 | `Android cannot find this reader key. Forget it and ask the owner to send a fresh invitation.` |
| 162 | `This phone’s key changed. Ask the owner for a new invitation.` |
| 167 | `Android cannot open this reader key. Forget it and ask the owner to send a fresh invitation.` |

</details>


<details>
<summary>ReaderLinkDialog.kt · 38 entries</summary>

| Lines | Current wording |
|---|---|
| 40 | `Forget this reader key?` |
| 41 | `Invite` |
| 42 | `Reader access` |
| 54 | `This permanently deletes the reader key on this phone. You’ll need a new invitation to reconnect. To revoke access on the server, use My devices on another linked phone or ask the library owner.` |
| 61 | `Delete local key` |
| 79 | `This device shares the user’s reading history, notes and shelves. Other devices keep access until revoked.` |
| 80 | `Anyone who scans this code can join as ` |
| 80 | `. Show it only to the intended person.` |
| 81 | `Reopen Cloud Library to use your Owner key.` |
| 85 | `Show one-time QR code` |
| 91 | `This phone saved its key. Retry the connection to finish linking.` |
| 92 | `Your library owner can access personal reading data on the server.` |
| 93 | `This device · ` |
| 97 | `Connect to library` |
| 97 | `Verify access and connect` |
| 100 | `This reader key has no invitation. Forget it and choose Scan invitation in Cloud Library.` |
| 103 | `To remove this key, use Connection → Forget connection.` |
| 105 | `Forget reader key` |
| 115 | `Guest` |
| 115 | `Browse and download books. Reading data stays on the reader’s phone.` |
| 116 | `Friend` |
| 116 | `Browse and download books. Link your own devices and sync progress, annotations, bookmarks and shelves.` |
| 117 | `Manager` |
| 117 | `All Friend permissions, plus uploading, verifying and repairing the library, editing shared metadata and permanently deleting books for everyone.` |
| 120 | `Invalid reader role` |
| 130 | `New user` |
| 133 | `Existing user` |
| 145 | `Choose a user` |
| 153 | ` · ID ` |
| 161 | `No active readers yet. Choose New user to add someone.` |
| 167 | `User ID\n` |
| 170 | `Load users` |
| 170 | `Refresh users` |
| 177 | `Person’s name` |
| 179 | `Use a shorter name without control characters.` |
| 180 | `Choose role` |
| 201 | `SSH server\n$account@$host:$port\n$root` |
| 202 | `Server key\n$fingerprint\nLibrary\n$libraryId\nReader profile\n${device.profileId}\nDevice fingerprint\n${device.fingerprint}` |

</details>


<details>
<summary>ReaderLinks.kt · 26 entries</summary>

| Lines | Current wording |
|---|---|
| 73 | `Reconnect to verify your permission before linking a device.` |
| 84 | `Finish or forget the existing connection before linking another reading profile.` |
| 131 | `Reconnect with this library’s Owner key to load existing users.` |
| 137 | `Couldn’t load users. Check the connection and refresh the list.` |
| 159 | `No installation during enrollment` |
| 221 | `Connect this owner device and finish any open invitation before adding a reader.` |
| 233 | `Open People → Review reader invitation to check or cancel the previous invitation before recovering this device.` |
| 242 | `Cannot read the saved invitation. Check storage and reopen the invitation in People.` |
| 251 | `Cannot read the saved reader key. Check local storage before linking again.` |
| 252 | `Finish or forget the existing connection in Cloud Library → Connection before joining as a reader.` |
| 286 | `The SSH server key changed. Ask the library owner to check the server before reconnecting.` |
| 290 | `This library or helper uses an incompatible access model. Check the version with the library owner.` |
| 312 | `Reconnect with this library’s Owner key to manage invitations.` |
| 317 | `Couldn’t confirm the invitation. Check your connection and refresh the invitation status.` |
| 343 | `Finish the pending library change, then open People → Invite.` |
| 345 | `Access changed. Refresh users and choose the person again.` |
| 379 | `Cannot forget the invitation. Check storage and open People → Invite.` |
| 395 | `This phone has no saved reader key. Request a new reader link.` |
| 396 | `Open Reader access to finish connecting this device.` |
| 406 | `This helper or library uses an incompatible access model. Ask the owner to verify the installed version.` |
| 412 | `Verify the original reader profile and device before reconnecting.` |
| 414 | `The server returned older permissions. Check the library with the owner.` |
| 419 | `This invitation now grants ` |
| 420 | ` access. Review Reader access, then connect.` |
| 426 | `Your permissions changed again during sign-in. Refresh the library to reconnect.` |
| 442 | `Couldn’t clear the reader key. Check storage and retry.` |

</details>


<details>
<summary>RemoteLibrarySetup.kt · 38 entries</summary>

| Lines | Current wording |
|---|---|
| 38 | `This transfer needs the original library grant. Reconnect with that device key.` |
| 75 | `This transfer belongs to an earlier permission.` |
| 88 | `This library uses a reader key. Reconnect as a reader or forget this library before setting up owner access.` |
| 111 | `Cloud Library paused. Doxa couldn’t read the saved connection or transfer queue. ` |
| 112 | `Your local books are available and the saved data is unchanged. ` |
| 113 | `Update Doxa and restart. If this continues, report the issue without clearing app data.` |
| 177 | `The connected reader grant does not match the saved approval. Check the library and device in My profile.` |
| 180, 221 | `Finish pending transfers before connecting as a reader.` |
| 197 | `A different device or profile owns this library. Finish pending transfers and forget the old connection before linking again.` |
| 219 | `This reader key belongs to a different library or grant. Finish pending work and forget the saved connection first.` |
| 234 | `Check the saved library and owner identity before reconnecting.` |
| 253 | `Recovery needs an existing active Cloud Librarian. Check the server and library folder.` |
| 255 | `A previous connection is saved. Finish outstanding transfers and forget that connection before enrolling a replacement.` |
| 257 | `Resume the saved recovery in SSH setup before changing the connection.` |
| 261 | `This phone already has a device key for another library. Check Keys on this phone before changing servers.` |
| 263 | `Finish or cancel the invitation in People before setting up access.` |
| 272 | `The library folder identity changed. Check the original server before reconnecting.` |
| 280 | `Choose Scan invitation or recover this owner profile with your saved Owner key.` |
| 282 | `Could not create the device key. Check Android Keystore.` |
| 284 | `This key belongs to a different library folder. Check the server before resuming setup.` |
| 296 | `Could not confirm the device key. Check ~/.ssh/authorized_keys before retrying.` |
| 306 | `QR invitations were not confirmed. Check ~/.ssh/authorized_keys for duplicate keys or damaged Doxa markers, then retry Enable QR invitations in SSH setup.` |
| 325 | `Finish the transfers on the previous connection before changing writers.` |
| 373 | `Install Cloud Librarian` |
| 374 | `Manage Cloud Librarian` |
| 375, 406 | `Continue with SFTP` |
| 381 | `$account@$host:$port$root` |
| 382 | `Library $libraryId` |
| 384 | `Create a new Doxa library in this empty directory.` |
| 387 | `Install the verified helper in ${request.home}/.local/lib/doxa-remote/gate.` |
| 389 | `SHA-256 ` |
| 391 | `Activate restricted access. This ends direct SFTP access.` |
| 393 | `Doxa will set up a separate reading key for this phone and add its restricted line to ~/.ssh/authorized_keys outside the managed section. Stop other key editors before continuing.` |
| 394 | `Full access can change unrelated files on this account. We recommend a separate account in an isolated container or VM.` |
| 397 | `I control this account and have stopped other writers.` |
| 401 | `Enable QR invitations. Allow Doxa to manage a marked section of ~/.ssh/authorized_keys. Keep other tools from editing this file during Doxa key updates.` |
| 411 | `I will use one writing device at a time.` |
| 418 | `Cancel` |

</details>


<details>
<summary>SetupKeyRemoval.kt · 10 entries</summary>

| Lines | Current wording |
|---|---|
| 83 | `To edit SSH keys, allow Doxa to run its verified helper and install a copy under ~/.local/lib/doxa-key-setup/ if needed.` |
| 95 | `Owner key verified` |
| 98 | `This phone signed in with its new Owner key. Doxa no longer needs the setup key or passphrase.` |
| 99 | `Keep the setup key authorized?` |
| 102 | `Comment from server` |
| 105 | `Doxa matched the public key from your setup keyfile to one entry in ~/.ssh/authorized_keys on this server. Deauthorizing removes only that entry. Your private key file and this phone’s new Owner key stay unchanged.` |
| 106 | `Every device relying on that entry will lose access on the next login. Existing sessions stay open. Keep a separate way to sign in.` |
| 112 | `I have another way to sign in and no one else is editing this account’s SSH keys.` |
| 119 | `Keep authorized` |
| 130 | `Deauthorize on server` |

</details>


<details>
<summary>SshPasswordOptions.kt · 17 entries</summary>

| Lines | Current wording |
|---|---|
| 36 | `Choose a readable SSH private key up to 128 KiB.` |
| 38 | `Choose an RSA or P-256 setup key.` |
| 55 | `Use the original SSH account and an Owner key generated on this phone.` |
| 59 | `The saved key changed. Reopen SSH setup before trying again.` |
| 73 | `The public line was added, but this key couldn’t sign in and run a command. Keep the original login and check authorized_keys. Retry with the same key.` |
| 99 | `Your Android password manager can save this login. Doxa doesn’t store the password.` |
| 113 | `Fill with Android` |
| 118 | `Offer to save with Android after sign-in` |
| 120 | `For internet-facing servers, we strongly recommend disabling password login in sshd after you verify key access and a backup login.` |
| 129 | `Add an Owner key…` |
| 133 | `Add an Owner key?` |
| 137 | `Android generates a new hardware-backed Owner key. Doxa uses your setup key once to register the public key on the server. After verification, you can keep the setup key authorized or remove its public entry from this account.` |
| 138 | `Use this password once to add this phone’s hardware-backed Owner key. Password login stays enabled.` |
| 140 | `Doxa will add the public key to ~/.ssh/authorized_keys, creating the folder and file if needed, then test a separate login with the new key.` |
| 141 | `This grants shell access to private data and other keys. Only continue if you control this account, it uses this file and nobody else is editing SSH keys.` |
| 144 | `Add and verify` |
| 145 | `Cancel` |

</details>


<details>
<summary>TransferDisplay.kt · 6 entries</summary>

| Lines | Current wording |
|---|---|
| 28 | `Waiting to upload` |
| 28 | `Waiting to download` |
| 37 | `Uploading` |
| 37 | `Downloading` |
| 79 | `Checking library` |
| 98 | `Verified` |

</details>


<details>
<summary>TransferSheet.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 74 | `Transfers, ` |

</details>


<details>
<summary>AdditionalSearch.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 102 | `Already in your cloud library.` |

</details>

### Cloud Library module diagnostics

<details>
<summary>SftpLibrary.kt · 20 entries</summary>

| Lines | Current wording |
|---|---|
| 20 | `Verify the server key` |
| 119 | `Could not sign in with this Owner key. Check the connection and confirm the key in authorized_keys.` |
| 139 | `Couldn’t verify Full access. Check the saved public line and SSH command access, then retry with this key.` |
| 190 | `Cloud Library` |
| 205 | `The server didn’t request this credential. Check its SSH authentication settings.` |
| 221 | `Server fingerprint changed. Verify the host key before reconnecting.` |
| 223 | `Can't find the server. Check its host name and network.` |
| 224 | `SSH timed out. Check the server address and network.` |
| 225 | `Can't connect to the SSH port. Check the port and whether the server is running.` |
| 226 | `No network route to this server. Check Wi-Fi or VPN.` |
| 228 | `SSH connected. Access to the remote folder was denied.` |
| 230 | `SSH connected. Check that the absolute library folder exists.` |
| 232 | `Android couldn’t sign with this device key. Forget it and link the device again.` |
| 233 | `Android couldn't sign with this key. Clear saved sign-in and choose the private key again.` |
| 235 | `Server rejected this device. Check the device line in authorized_keys or enroll a new key.` |
| 236 | `SSH key sign-in failed. Check the username and authorized public key, or choose another private key.` |
| 237 | `Password sign-in failed. Check the username and password, or choose SSH key.` |
| 238 | `SSH negotiation failed. Check the server, port and supported authentication methods.` |
| 239 | `Check the host, port, username and absolute folder path.` |
| 240 | `Could not open Cloud Library. Check the connection and access to the library folder.` |

</details>


<details>
<summary>SshSigner.kt · 7 entries</summary>

| Lines | Current wording |
|---|---|
| 53 | `Choose an RSA or P-256 setup key.` |
| 63 | `Can't read this SSH key. Choose a supported private key, not a .pub file.` |
| 65 | `This SSH key needs its passphrase. Enter it below.` |
| 66 | `Couldn't unlock the SSH key. Check the passphrase or key format.` |
| 78 | `The public and private parts of the SSH key do not match. Choose the original setup key.` |
| 83 | `Couldn't import this SSH key. Check its format and passphrase.` |
| 109 | `Cloud Library` |

</details>


<details>
<summary>Bundle.kt · 3 entries</summary>

| Lines | Current wording |
|---|---|
| 32 | `Invalid architecture reply` |
| 40 | `Unsupported helper architecture: $display` |
| 80 | `Bundled helper verification failed` |

</details>


<details>
<summary>KeyTool.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 20 | `Allow Doxa to install the SSH key utility or add the public key manually.` |
| 29 | `Could not verify the SSH key utility. Check SSH command and SFTP access to the account’s home folder.` |

</details>


<details>
<summary>LibraryClient.kt · 12 entries</summary>

| Lines | Current wording |
|---|---|
| 98 | `Unfinished operation. Reconcile before refreshing.` |
| 115 | `Leftover files` |
| 124, 153 | `Library conflict` |
| 125 | `Missing content` |
| 126 | `Unavailable metadata · ` |
| 150 | `Unavailable metadata · missing or damaged cover` |
| 155 | `Unrecognized inventory entry` |
| 193 | `Deleted on another device. Local original kept. Add again requires confirmation.` |
| 244 | `Live record differs from catalog` |
| 271, 276, 279 | `Length mismatch` |
| 281 | `Digest mismatch` |
| 309 | `Permanent deletion requires Cloud Librarian. You can remove the download or hide this book instead.` |

</details>


<details>
<summary>LibraryEvent.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 77 | `Unknown annotation action` |
| 103 | `Unknown event kind` |

</details>


<details>
<summary>OwnerPlan.kt · 8 entries</summary>

| Lines | Current wording |
|---|---|
| 42 | `Cloud Librarian differs from this build. Leave the existing gate in place. Check the installed build and follow the owner handoff procedure.` |
| 49 | `An unfinished change needs attention. Reconnect the writing device before installing Cloud Librarian.` |
| 59 | `Choose an empty folder or an existing Doxa v4 library.` |
| 63 | `Choose an empty folder or an active Doxa v4 library. Older stores and withdrawn gates cannot connect here.` |
| 71 | `The library or owner profile changed. Check the folder before reconnecting.` |
| 75 | `This library requires Cloud Librarian. Use the owner device key or scan an invitation.` |
| 85 | `SSH commands are unavailable. Use one writing device at a time.` |
| 94 | `The active gate is missing. Reinstalling cannot restore its identity. Check the original server and recover the library before connecting.` |

</details>


<details>
<summary>Provider.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 9 | `SSH connection closed` |
| 181 | `Finish transfers and reconcile pending changes first.` |

</details>


<details>
<summary>Setup.kt · 26 entries</summary>

| Lines | Current wording |
|---|---|
| 43 | `This server cannot prevent simultaneous writes. Use only one device at a time to make changes, including in Shell mode.` |
| 61 | `Cannot verify that the Doxa helper is absent from this SSH account. SFTP-only access is paused.` |
| 66 | `Doxa helper detected. Reconnect to use Shell. Pending changes are kept.` |
| 78 | `Expected an empty directory or an unmixed Doxa v${if(profiles) 4 else 3} library. No files were changed.` |
| 80 | `Incomplete library` |
| 89 | `Only Doxa library schema 3 is supported.` |
| 90 | `Unsupported pre-release library layout. Select a new empty folder. No files were changed.` |
| 118 | `Cannot establish home ownership` |
| 130 | `Unsafe helper directory permissions` |
| 132 | `Unexpected helper directory owner` |
| 141 | `Incomplete helper directory` |
| 142 | `Unexpected helper file owner` |
| 145 | `Unexpected helper contents or permissions` |
| 147 | `Installed helper digest mismatch` |
| 174 | `Version directory still contains files` |
| 213 | `Approve the Full-access key in Manage access first.` |
| 239 | `Cloud Librarian is installed. Set up a restricted Cloud Librarian device key for this library.` |
| 242 | `Library identity changed` |
| 244 | `Device access needs the original library. Check the folder and library ID.` |
| 249 | `SSH command execution is unavailable.` |
| 314 | `Approve Full-access setup first.` |
| 315 | `Finish pending transfers before changing access.` |
| 361 | `Helper execution failed. Check execution permissions. SFTP-only is blocked while the helper is installed.` |
| 370 | `Cloud Librarian changed. Verify the installed version and update the device key line.` |
| 385 | `Remote library directory changed` |
| 390 | `Unresolved library change. Check operation status before switching modes.` |

</details>


<details>
<summary>SftpBatch.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 80 | `SFTP request $command failed ($status)` |

</details>


<details>
<summary>SftpLimit.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 17 | `Adding these books would exceed the SFTP-only recommendation of 1,000 books. Review the upload or install Cloud Librarian.` |

</details>


<details>
<summary>SftpProvider.kt · 14 entries</summary>

| Lines | Current wording |
|---|---|
| 41 | `Book generation changed. Refresh the library.` |
| 58 | `This folder already contains a library. Open it or choose an empty folder.` |
| 104 | `Unknown file kind` |
| 144 | `Bulk transfer only` |
| 213, 218, 484 | `Library conflict` |
| 343 | `Unexpected shared data. Check the library format before refreshing.` |
| 404 | `Library revision decreased. Review the remote store.` |
| 586 | `Atomic position replacement is unavailable` |
| 649 | `Damaged content` |
| 687 | `Could not verify the interrupted upload. Inspect the library before resuming.` |
| 1070 | `Missing catalog` |
| 1150 | `This operation needs a profile-aware Cloud Library client.` |
| 1203 | `Digest mismatch` |
| 1206 | `This operation needs the v3 client projection and publication checks.` |

</details>


<details>
<summary>SharedCatalog.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 28, 31, 41 | `Library revision decreased. Review the remote store.` |

</details>


<details>
<summary>Transport.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 107 | `Remote command did not complete` |
| 243 | `Digest mismatch` |

</details>


<details>
<summary>AdministratorInstallation.kt · 23 entries</summary>

| Lines | Current wording |
|---|---|
| 88 | `Could not confirm removal of the setup key. Check authorized_keys before retrying.` |
| 89 | `Could not confirm removal. Check authorized_keys from another login before retrying or deleting the local Owner key.` |
| 90 | `Could not confirm the SSH key change. Try signing in with the saved key before retrying setup.` |
| 91 | `Could not confirm the device line. Verify this device in Link devices before retrying.` |
| 117, 184 | `Remote command did not complete` |
| 118 | `Check SSH command access and permission to run the key utility before retrying removal.` |
| 119 | `Check SSH command access or add the saved public key manually.` |
| 120 | `Could not check SSH access. Allow the key utility to run and permit two SSH sessions, then retry.` |
| 124 | `The setup key changed or is no longer unique. Review authorized_keys and inspect it again.` |
| 126 | `Could not match one unchanged Owner key outside the managed section. Check authorized_keys for edits or duplicates.` |
| 129 | `A library or SSH key change is in progress. Wait for it to finish and try again.` |
| 130 | `Could not finish the key file update. Check server storage and authorized_keys before retrying.` |
| 131 | `The SSH key file changed or contains a conflicting entry. Review authorized_keys before retrying.` |
| 132 | `Check the damaged Doxa section of authorized_keys before retrying.` |
| 133 | `Check the Doxa section of authorized_keys and enable QR invitations before retrying.` |
| 134 | `The SSH key file would exceed 64 KiB. Review authorized_keys before retrying.` |
| 135 | `Check ownership, links and permissions. Use 700 for .ssh and 600 for authorized_keys.` |
| 141 | `Could not confirm the key change. Verify the Owner key on the new phone or retry with the same code.` |
| 170 | `Could not identify one unrestricted setup key. Review authorized_keys manually.` |
| 171 | `Check ownership and permissions of .ssh and authorized_keys before inspecting this key.` |
| 172 | `An SSH key change is in progress. Wait for it to finish and try again.` |
| 185 | `The setup key inspection stopped. Check SSH command access before retrying.` |
| 188 | `Could not verify the setup key entry. Check authorized_keys before retrying.` |

</details>


<details>
<summary>AdministratorRequest.kt · 9 entries</summary>

| Lines | Current wording |
|---|---|
| 61 | `The request is dated in the future. Check automatic time on both phones and reopen the code.` |
| 63 | `This administrator code expired. Reopen it on the requesting phone and scan the new code.` |
| 69 | `This reply belongs to a different invitation. Scan the current invitation on the linked phone first.` |
| 77 | `Open the same Cloud Library and owner profile on both phones before scanning.` |
| 80 | `Scan the administrator request from a different linked owner phone.` |
| 87 | `The library changed or has an unfinished operation. Refresh it before approving access.` |
| 96 | `Both phones need active owner access. Check the devices in Manage access and link again.` |
| 98 | `This key belongs to a restricted device. Generate a new Full-access key on the requesting phone.` |
| 134 | `Invalid administrator request. Reopen the code on the linked owner phone and scan it again.` |

</details>


<details>
<summary>Gate.kt · 4 entries</summary>

| Lines | Current wording |
|---|---|
| 98 | `Reconnect to set up the SSH key utility.` |
| 383 | `Library access changed. Reconnect to review your current permissions.` |
| 500 | `Use Full-access setup to create a library.` |
| 526 | `This operation is unavailable on the current Cloud Librarian.` |

</details>


<details>
<summary>OwnerBootstrap.kt · 7 entries</summary>

| Lines | Current wording |
|---|---|
| 34 | `This library is in owner SFTP fallback. Finish the handoff before changing access.` |
| 43 | `Approve Full-access setup before managing this library.` |
| 67 | `The library changed. Inspect it again before approving this operation.` |
| 73 | `An unfinished library change is pending. Reconcile it before setting up devices.` |
| 130 | `The library changed. Inspect it before activating this device.` |
| 135 | `The gate is active. Link this device from an owner device or use recovery.` |
| 139 | `Another grant conflicts with this device. Review the roster before retrying.` |

</details>


<details>
<summary>OwnerEnrollment.kt · 4 entries</summary>

| Lines | Current wording |
|---|---|
| 28 | `The saved key does not match this owner device. Select the original key or link again.` |
| 31 | `No installation during device linking` |
| 65 | `Use the transfer queue for this library and device before connecting.` |
| 142 | `Invalid device invitation. Request a new link.` |

</details>


<details>
<summary>OwnerFallback.kt · 6 entries</summary>

| Lines | Current wording |
|---|---|
| 46 | `The shared library is missing. Check the server before reconnecting.` |
| 64 | `Owner fallback changed. Reopen Manage access to verify the handoff.` |
| 106 | `An upload is unfinished. Reconnect with its saved operation before writing.` |
| 148 | `Permission changes unavailable during fallback` |
| 149 | `Removal unavailable during fallback` |
| 151 | `Only SFTP file operations are available during fallback` |

</details>


<details>
<summary>OwnerHandoff.kt · 5 entries</summary>

| Lines | Current wording |
|---|---|
| 26 | `The library or installed helper changed. Review the handoff again.` |
| 70 | `A change is unfinished. Reconnect the last writing device first.` |
| 73 | `This phone’s reading key is no longer active. Recover owner access before switching writers.` |
| 83 | `The reviewed revision or user list changed. Inspect the library before starting another handoff.` |
| 114 | `Other helper files are present. Check the SSH account before removing Cloud Librarian.` |

</details>


<details>
<summary>OwnerKeyInvitation.kt · 9 entries</summary>

| Lines | Current wording |
|---|---|
| 40 | `Scan Add an Owner key on another Owner phone linked to this library.` |
| 47 | `This invitation is dated in the future. Check automatic time on both phones.` |
| 49 | `This invitation expired. Show a new Owner invitation on the approving phone.` |
| 79 | `Invalid Owner invitation. Open a new invitation on the approving phone and scan it again.` |
| 132 | `The library or approving device changed. Refresh the library and issue a new invitation.` |
| 137 | `This device needs an active Owner link. Check Manage access before inviting another phone.` |
| 139 | `This key belongs to a restricted device. Generate a new Owner key on the new phone.` |
| 150 | `Invalid Owner key reply. Show the code on the new phone and scan it again.` |
| 155 | `This reply belongs to a different invitation. Scan the current invitation on the new phone.` |

</details>


<details>
<summary>OwnerLibrary.kt · 6 entries</summary>

| Lines | Current wording |
|---|---|
| 21 | `The library or owner profile changed. Check the server before reconnecting.` |
| 27 | `No library found. Check the folder or create a library first.` |
| 32 | `Unsupported library header. Select a schema 4 library.` |
| 34 | `Personal SFTP is disabled for this library. Contact the server owner.` |
| 60 | `The saved library or owner profile changed. Check the server.` |
| 181 | `This SFTP server cannot atomically replace reading data. Use Cloud Librarian.` |

</details>


<details>
<summary>OwnerLinks.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 224 | `No installation during device linking` |
| 288 | `Invalid device invitation. Request a new link.` |

</details>


<details>
<summary>ProfileFile.kt · 1 entries</summary>

| Lines | Current wording |
|---|---|
| 13 | `${kind.wire} exceeds the file size limit` |

</details>


<details>
<summary>ProfileReader.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 124 | `Unsupported profile event` |
| 162 | `Check the device clock. Shelf changes are saved locally.` |

</details>


<details>
<summary>ProfileStore.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 56 | `Invalid ${kind.wire} history or ordering` |
| 60 | `Incomplete or conflicting history` |

</details>


<details>
<summary>ProfileSync.kt · 7 entries</summary>

| Lines | Current wording |
|---|---|
| 100 | `Conflicting annotation history` |
| 109 | `Previously saved data is missing` |
| 167 | `Another device is editing this file. Retry shortly.` |
| 168 | `Access denied. Check this device’s grant.` |
| 170 | `File size limit reached. Export the local edits.` |
| 171 | `Could not sync. Check access and retry. Local edits are preserved.` |
| 172 | `Could not verify the history. Check the server copy or export local edits.` |

</details>


<details>
<summary>ReaderEnrollment.kt · 5 entries</summary>

| Lines | Current wording |
|---|---|
| 29 | `Invalid reader request. Scan the code on the new phone.` |
| 116 | `This approval does not match your reader request. Scan the approval for this phone.` |
| 133 | `Use the transfer queue for this library and reader grant before connecting.` |
| 135 | `The saved key does not match this reader. Use the original phone or request access again.` |
| 137 | `Reader access cannot install a helper` |

</details>


<details>
<summary>ReadingData.kt · 8 entries</summary>

| Lines | Current wording |
|---|---|
| 10 | `Shelves belong to the profile` |
| 22 | `Conflicting metadata history` |
| 44 | `Event belongs to a different book generation` |
| 65 | `Event does not belong in ${kind.wire}` |
| 67 | `Divergent event ID` |
| 97 | `Divergent position sequence` |
| 119 | `Missing reading data field` |
| 121 | `Invalid reading data field` |

</details>


<details>
<summary>Shelves.kt · 2 entries</summary>

| Lines | Current wording |
|---|---|
| 100 | `Conflicting shelf event ID` |
| 102 | `Conflicting shelf origins` |

</details>


<details>
<summary>UserRoster.kt · 3 entries</summary>

| Lines | Current wording |
|---|---|
| 12 | `This library uses an incompatible access model. Check the helper and library version with the owner.` |
| 50 | `Owner device` |
| 87 | `Access changed. Refresh the device list.` |

</details>
