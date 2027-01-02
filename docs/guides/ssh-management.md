# Cloud Library access and recovery

[Enroll a phone](ssh-access.md) · [Prepare a server](ssh-server.md) · [Recover an account](#recover-the-owner-profile) · [Lost phone](#forgetting-a-key-and-revoking-access) · [Troubleshooting](#troubleshooting)

## Manual setup

**First Owner only.** If the library account already accepts a [setup credential](ssh-access.md#check-the-server), use it. If another Owner phone works, [invite the new phone](ssh-access.md#owner). Use this fallback only when you have independent shell access and need to authorize the first Owner login yourself. Cloud Librarian still needs command access. For a file-only account use [personal SFTP](#sftp-only).

[Prepare the account and folder](ssh-server.md#1-create-an-account-the-phone-can-reach). Keep an independent terminal open. Save [enroll_ssh_key.sh](../../tools/scripts/enroll_ssh_key.sh) in the library account’s home directory. Use **Download raw file** on GitHub. The script needs a POSIX shell and standard utilities. The fingerprint checks use OpenSSH's `ssh-keygen`. Use only Doxa's exported public lines with this script. Never transfer the private Owner key.

### Create the Owner key

1. Set a PIN, password or pattern on the phone. Open **Cloud Library → Set up with SSH**, fill in the [server details](ssh-server.md#1-create-an-account-the-phone-can-reach) and tap **Check server**.
2. Check the server fingerprint against the [fingerprints from the Linux terminal](ssh-server.md#get-the-server-fingerprint). This identifies the computer. Stop if none match.
3. Tap **SSH key file → Generate Owner key** and authenticate with Android.
4. Under **Owner key**, tap **Save public key (.pub)**. Save to Downloads. Transfer that one file to the Linux account’s home directory by USB or another trusted route. If the server is headless, an existing file transfer connection works too. For this walkthrough rename the copy on Linux to `setup.pub`.

### Install the Owner public line

The file `~/.ssh/authorized_keys` is the account’s list of allowed public keys. `~` means your home directory. These instructions assume the usual OpenSSH key file on a personal account. If another program manages that file, ask the server administrator to [install the public line](#install-a-public-line) instead.

Check the file you transferred.

```sh
ssh-keygen -E sha256 -lf "$HOME/setup.pub"
```

Look for one fingerprint matching **Owner key** on the phone and a label starting with `doxa-full-`. This fingerprint identifies the phone key. It differs from the server fingerprint above. Stop on any error or mismatch.

Keep Doxa idle and close any other key editors. Run this as the library account.

```sh
sh "$HOME/enroll_ssh_key.sh" setup "$HOME/setup.pub"
```

Check the destination and the entire displayed line against the phone, including the opening `restrict`. The fingerprint only identifies the key. Type `yes` to add it. Any other answer cancels. The script creates the directory and file if missing, preserves existing logins and skips an exact repeat. If it reports a conflict or a permission problem, [check the account and key file](ssh-server.md#enable-qr-invitations-on-the-server). Never use `sudo` to get past an error.

### Finish on the phone

Select **Use saved Owner key**, then **Trust and connect** or **Connect**. [Approve Cloud Librarian](ssh-access.md#set-up-cloud-librarian). Doxa takes care of the restricted reading key. If setup stops, [resume with the same key](#troubleshooting). Never turn a reading key into a shell login by copying a bare key or editing command restrictions.

## Install a public line

Use this reference for the **first Owner login** or an optional key on a **personal SFTP** account. For a temporary setup credential, follow [the SSH login instructions](ssh-server.md#add-your-own-public-key). Use a trusted transfer for the exact public line from **Save public key (.pub)**. Preserve all restrictions. Leave reading keys and the managed section to Cloud Librarian.

- A first Owner line starts with `restrict` and ends with `doxa-full-…`. It grants account access. Check the exported file as described [above](#install-the-owner-public-line).
- An optional SFTP line uses `restrict,command="internal-sftp"`. The server must also confine this account to the intended folder.

OpenSSH’s [`restrict`](https://man.openbsd.org/sshd.8#restrict) disables terminal allocation, port, agent and X11 forwarding and `~/.ssh/rc`. An Owner key can still run arbitrary commands as the account because its line has no forced `command=`. Keep the exported restrictions intact.

For a Doxa export, follow the [script instructions](#install-the-owner-public-line). Use `setup` for the first Owner login or `sftp` for a [confined SFTP account](#sftp-only) with access to a trusted server terminal. Leave Doxa and other key writers idle throughout. The script appends outside the managed section. It cannot coordinate with concurrent writers or verify the section digest.

### Editor alternative

For a typical OpenSSH account using the default file, run these commands **as the library account**. Check the file and directory first. If the server manages keys centrally, use its normal key management tool and leave QR invitations off.

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

For a new SSH login, while Doxa is idle, append the entire copied line on its own line at the end of the file, after any Doxa end marker. Preserve existing entries. Keep the complete line intact. Save and exit. With nano use Ctrl+O, Enter, then Ctrl+X. Never paste a key line into a shell prompt.

OpenSSH’s [authorized_keys format](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) explains the restrictions. The [ssh-keygen manual](https://man.openbsd.org/ssh-keygen.1) covers fingerprint checks.

## Recover the owner profile

If another Owner phone still works, use it to [enroll the replacement](ssh-access.md#owner).

First setup and recovery both start with an unrestricted SSH login for the library account. An existing phone or reading key is optional. If you have lost all logins, recover account access through the console or hosting provider first.

1. Finish transfers and stop other writers on this account. Open **Set up with SSH**. Use the original folder for an existing library. The default is `~/Library`.
2. Use the saved owner key or choose **Set up or restore owner access** with an authorized SSH key file. Doxa reuses the phone key or creates one and checks a separate login. **Keep key** leaves the installation login active. **Remove key** affects only the single verified public entry on this server. The original file stays untouched. If identification fails, the entry stays.
3. Sign in with the saved owner key. For **Recover Owner access**, confirm the profile and name the phone. Enable invitations if needed. Doxa verifies a separate reading login. Retry interrupted registration with the same phone key.
4. Revoke lost reading devices and remove lost SSH logins separately. Recovery preserves books, profiles and access for other devices.

| Owner action | Result and way back |
| --- | --- |
| Disconnect | Ends the session. Reconnect with the saved login. |
| Change address | Disconnect and tap the address. Verify a changed fingerprint independently before accepting. Check library identity before resuming work. |
| Forget server | Clears local connection state. Retains keys and their account details for another sign-in. |
| Disenroll this device | Reviews key removal separately. Save another full login first. Re-enroll through SSH. |
| Add a server | Select a separate saved server. Authorize the exported public key there to reuse the phone key. |
| First setup | Choose shared Cloud Librarian or personal SFTP when available. |
| Update or repair | Sign in with full SSH. The phone checks the existing library and known helper before restoring sharing. |
| Pause sharing | Resume through owner management. Direct SFTP stays blocked while the helper is installed. |
| Remove the helper | Use personal SFTP with one writer. Finish that session before reinstalling and resuming. |
| Lost all phone keys | Use an independent account login and register a new phone on the existing owner profile. |

## Invitations

Only show the code directly to the intended recipient. Never send a screenshot. For a one-scan invitation the code holds a setup credential that expires after ten minutes. The receiving phone makes its own reading key. Only full SSH access needs a return scan. [Choose the right invitation](ssh-access.md#how-to-enroll-another-device).

Open **Invitations** under **My profile** for codes issued by this phone. Full Owners can also open **Invitations** under **Other people** for codes issued by any Owner phone. Each list shows the 50 most recent invitations. Use the refresh icon at the top to update it. Full SSH access uses a separate two-way exchange.

Tap a pending invitation to check it or cancel an unused code. Tap an accepted invitation to see the linked device if it still appears in the roster. The permission shown in history is the one offered at the time. Check the current profile for access today.

- A failed claim consumes the invitation. Make a new one. If the reply was lost, keep the saved key and try **Verify access and connect**. On the issuing phone open **Invitations** and choose **Check invitation** for the pending request. Look in **People → View people** before creating another person. Choose **Existing person** if the profile exists.
- If the wrong phone joins, [revoke device access](#manage-users-and-devices). Use **Cancel invitation** for an unused code. Closing the screen or choosing **Remove invitation from this phone** leaves the code valid until use, cancellation or expiry. Late claims fail even if the entry remains in the SSH file. Cloud Librarian removes expired entries during later enrollment. An accepted claim may finish after disconnection.
- For a second device on the same profile, each issuing device can have one open invitation. A profile allows five starts in a rolling hour and up to five active devices.

## Add an Owner key

This section is for a phone **already linked with library access only**. For a new phone, use [full access in one approval](ssh-access.md#owner). For reading and syncing your own books, stop after [linking another phone](ssh-access.md#how-to-enroll-another-device). For a separate reading history use [Add a reader](ssh-access.md#someone-else).

Both phones need a secure screen lock and a connection to the same owner profile. Finish any pending owner invitation first. Keep a separate recovery login. The approving phone needs a working, saved Owner key. The automated step uses the [existing Doxa section](ssh-server.md#enable-qr-invitations-on-the-server), Linux with SFTP and two simultaneous SSH command channels. Stop any other editor or job that changes SSH keys.

In Cloud Library, open **Server** on the approving phone and **My profile** on the linked phone. Open **Keys on this phone** on both. Choose **Authorize full SSH access** on the approving phone and **Request full SSH access** on the linked phone.

| Where | What to tap | What changes |
| --- | --- | --- |
| Approving phone | **Authorize full SSH access** | Keep the invitation on screen. Both scans must happen within ten minutes. |
| New phone | **Scan invitation** → **Generate request**, then authenticate | Scan the approving phone. Android creates or reuses a pending Owner key. The existing reading key signs a reply specific to that invitation. Nothing changes on the server yet. |
| Approving phone | **Scan key request** | Scan directly from the new phone. Doxa checks the signature and the saved connection automatically. Check the account, folder and linked device shown on screen. |
| Approving phone | **Authorize full SSH access**, then authenticate again | This phone checks both device grants for the owner profile and adds one SSH public key outside the managed section. Anyone with that access can read private data and change other keys. **Verify on the new phone** means approval finished, with sign-in still to check. |
| New phone | **Verify Owner key**, then authenticate | This phone checks the new SSH login and signs in again with its existing reading key. Only after both succeed does Doxa pair the two. Wait for **Owner key verified** before retiring the old login. |

**Already have a saved Owner key?** Choose **Verify Owner key** on that phone. A normal library refresh only checks the reading connection. There is no need to reinstall Cloud Librarian.

**If the code expires or the connection drops**, try **Verify Owner key** first if you already granted access. If needed, reopen the authorization and request screens and repeat both scans using the same key. An exact match leaves the existing line alone. If the key utility cannot run or the server disallows the second channel, check command access and retry from the existing Owner phone.

### Forgetting a key and revoking access

Before forgetting your last working Owner key, test another login. **You may need to repeat manual setup.**

**Server → Keys on this phone → Remove Owner key from this phone → Revoke SSH access and remove keys** removes this phone’s Doxa-generated Owner public line from the server first. Check the exact key, stop other key editors and authenticate. Doxa then permanently deletes the Owner key and its paired reading key from the phone. **Connection → Disenroll this device** also removes the saved connection. Neither action edits your original setup keyfile or removes its login. Other phones keep working.

If removal cannot be confirmed, Doxa keeps the local key. Check the server with an independent login. Use **I checked the server** only after confirming that exact line was never installed or has already been removed. An unfinished upgrade of a linked phone leaves its independent reading key intact.

To retire a phone completely, [revoke its device grant](#manage-users-and-devices) and close open sessions. Revoking the grant alone leaves shell access in place. If you lost the phone, remove the exact Owner line through a trusted server login. Preserve recovery logins and leave the managed section to Cloud Librarian.

[Removing Android’s secure screen lock](https://developer.android.com/reference/android/security/keystore/KeyPermanentlyInvalidatedException) invalidates that phone’s Owner key. Adding a PIN again cannot restore it. The paired reading key can still work until you forget the pair. Verify another way into the library before forgetting either key. To replace the pair, set a secure lock, link the device again and request a new Owner key.

## Manage users and devices

**Revoking a device leaves its Owner key working.** For a lost Owner phone, also [remove the exact Owner line through a trusted login](#forgetting-a-key-and-revoking-access) and close its active sessions.

- Open **People** on an Owner phone with full access or **My profile** on a linked phone. **My devices** lists phones on your profile. From another connected phone, the owner, a Friend or a Manager can select **Revoke device access** for a lost phone. Check the name and fingerprint first. Other linked phones keep working. Existing downloads remain on the removed phone.
- **People → View people** requires an Owner key. Choose a person, then select a phone to review or revoke it. **Change permission** affects every linked device for that person. The owner profile always has Manager permissions.
- To replace a lost phone, open **People → View people**, choose the reader and tap **Invite device**. Show a [one-time invitation](ssh-access.md#someone-else) and scan it on the replacement phone. This keeps the profile, permission and history. Verify the new phone, then select the lost device on the same profile and tap **Revoke device access**.
- **Revoke person’s access** blocks the selected person’s devices and open invitations. Check the device count before confirming. Existing downloads and reading history remain. Adding the person again starts a separate profile.
- A change to Guest leaves remote history on the server. Guest activity stays on the phone. If a reply gets lost, refresh the list and use **Review pending change** before retrying. **Remove retry from this phone** cannot undo a server change.

## Changing builds

Finish transfers and personal sessions before owner setup. A current verified helper stays in place. For recognized earlier releases, a full SSH owner can update from the current phone without the old app or reading key. Doxa verifies the replacement, pauses sharing, switches the executable and checks the device list before and after resuming. A missing active helper can be restored using the saved installation record. An unrecognized executable, mismatched library or incomplete write needs investigation. Keep the library intact.

## Pause sharing and switch to personal SFTP

Use a connected owner phone with a verified Owner key. Finish all transfers, stop every other writer and disconnect this phone. Open **Server → Sharing → Review server**. Authenticate with the Owner key and check the account, folder, users and devices.

1. Confirm exclusive access and choose **Pause sharing**. Review the server again. All linked phones lose shared access until you resume it. Profiles and files stay in place.
2. To continue, confirm **Remove Cloud Librarian** separately. This affects every library using the same executable on the SSH account. You can still choose **Resume sharing** instead while the helper is installed.
3. Review the server and choose **Start personal SFTP session**. Only one owner phone may write at a time. Use **Finish personal SFTP session** before switching phones. After an interruption, reconnect the last writing phone first to finish its pending work.
4. To share again, finish the session and choose **Reinstall Cloud Librarian**. Review the users and devices again, then choose **Resume sharing**. Doxa checks the reading key before reconnecting. Revoked devices remain revoked.

If a step loses its reply, use **Review server** to check what finished. A connection failure alone never turns on personal SFTP.

## SFTP only

If you already have an authorized SSH key file, select it with Android’s file picker and enable **Remember this file for personal SFTP** before connecting. Choose personal SFTP and confirm the single-writer warning. Doxa remembers permission to read the original file. Leave it in place. Android Password Manager can save the file’s passphrase and may ask you to select it on reconnect. Removing the preference leaves the file, the password manager entry and server access intact. If you replace the file, select it again.

Personal SFTP does not require hardware protection or edit `authorized_keys`. A separate key per phone lets you revoke just one device. With a shared file, revocation affects every copy. Switching a shared library into temporary Owner fallback still requires its Owner key.

For a personal SFTP account without a helper, check the host fingerprint and sign in through **Set up with SSH** on each phone. Choose **Continue with personal SFTP** when offered. Confirm that no other device will write until you finish. Once connected, no new key is required. If you want a separate key for this phone, select **Server → Keys on this phone → Generate SFTP key**, then **Save public key (.pub)** or **Copy public key line**. Have the server owner [install it](#install-a-public-line) and tap **Verify access and connect**. Repeat for another phone using the exact same library folder. QR invitations need Cloud Librarian.

The server must confine file access to the intended library and keep SSH authorization files outside the writable area. The forced SFTP command alone does not enforce folder boundaries. For an upgrade in Libre, finish all transfers, stop all other writers, choose **Server → Connection → Disconnect** and open **Server → Sharing → Install Cloud Librarian**. If the first connection is interrupted after registration, use **Finish setup** to verify the new reading key. Follow [activation](ssh-access.md#set-up-cloud-librarian) and retire the old SFTP device lines on the server.

## Troubleshooting

- **An older test library won’t open.** Doxa cannot convert a v3 store or a device-based v4 test library in place, including one switched to SFTP fallback. Preserve the folder and a backup. Use a separate account and empty folder for a new library. Editing `library.json` cannot migrate it. Personal SFTP libraries that never used Cloud Librarian are unaffected.
- **Owner key setup failed.** Keep password or file access available. Check the public line and try the saved key before creating another. The utility may need a supported processor, command execution and two simultaneous SSH channels. [Manual setup](#manual-setup) is a fallback for the first Owner login only.
- **End a setup session.** Use **Lock full SSH access**. A normal library refresh tests the reading key. To check the Owner key, choose **Verify Owner key**.

- **Check server is disabled.** Fill in all connection fields. The port must be 1–65535. The folder must start with `/` and cannot be the root directory itself.
- **Authorization expired or cancelled.** Open SSH setup again and authenticate. Full access lasts at most 15 minutes and expires after more than 90 seconds in the background.
- **Cloud Librarian is missing or differs from this build.** Check that you reached the original server, account and folder. Leave any existing gate in place. An active library is bound to the original installation. Copying a fresh binary to the same path cannot restore that identity. Contact the administrator for recovery before reconnecting.
- **First activation interrupted.** Keep the original key and folder. On the first phone try **Finish setup → Continue setup with this reading key**. If reading already works, keep the pair and retry only the [QR option](ssh-access.md#set-up-cloud-librarian).
- **Owner verification failed.** Check the account and library folder, then retry verification with the saved key. For a linked phone, check approval and the effective OpenSSH key sources. Keep the phone’s existing key while diagnosing a lost response.
- **SFTP key missing or rejected.** Check the server account and installed line first. If the key was lost, remove the old line on the server. Use **Remove SFTP key from this phone** and **Generate SFTP key** in **Server → Keys on this phone**. Install the replacement line and verify again. Keep the connection profile.
- **Lost phone.** Have the administrator revoke the matching device grant first. Withdraw the corresponding SSH access, including any Owner key line, and close active sessions. Leave the marked section to Cloud Librarian. Review the account if the phone had administrator access. Removing a server line alone does not terminate existing sessions.
- **Removing a key from the phone is permanent.** A generated private key cannot be exported. See [removing the Owner key and revoking device access](#forgetting-a-key-and-revoking-access).

[Back to enrollment](ssh-access.md) · [Cloud Library](cloud-library.md) · [Owner enrollment trace](../reference/owner-enrollment-audit.md) · [Reader enrollment trace](../reference/reader-enrollment-audit.md)
