# Cloud Library access and recovery

[Enroll a phone](ssh-access.md) · [Prepare a server](ssh-server.md) · [Recover an account](#recover-the-owner-profile) · [Lost phone](#forgetting-a-key-and-revoking-access) · [Troubleshooting](#troubleshooting)

## Manual setup

Use this fallback if you have a trusted terminal but no setup credential for the phone, or the standalone SSH key utility cannot run. You still need a server that can run Cloud Librarian. A file-only account can use [personal SFTP](#sftp-only).

A fully manual installation requires **two public lines**. The Owner key grants account access. The reading key limits daily use to Cloud Librarian. Automatic setup installs both for you. If the first line is already working, [continue with the reading key](#install-the-reading-key).

[Prepare the account and folder](ssh-server.md#1-create-an-account-the-phone-can-reach). Keep an independent terminal open. Save [enroll_ssh_key.sh](../tools/scripts/enroll_ssh_key.sh) in the library account’s home directory. Use **Download raw file** on GitHub. The script needs a POSIX shell and standard utilities. The fingerprint checks use OpenSSH's `ssh-keygen`. Use only Doxa's exported public lines with this script. Never transfer the private Owner key.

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

### Install the reading key

1. Back on the phone keep **Use saved Owner key** selected. Tap **Trust and connect** or **Connect**. Skip automatic Owner key setup. Review the account and folder, then pause changes to the library and SSH keys. If you want to link more phones, read [Enable QR invitations](ssh-server.md#enable-qr-invitations-on-the-server). Approve **Install Cloud Librarian** or **Manage Cloud Librarian**.
2. If Doxa already installed the reading line and the library refreshes, skip to step 5. If **Finish setup** appears, try **Verify access and connect** first in case only the reply was lost. If the key cannot sign in, check the **SSH home directory**. Use `/home/reader` in the example. Tap **Save public key (.pub)** again. Transfer this *second* file to the same home directory and name it `reading.pub`. Keep both SSH entries.
3. Check the second fingerprint against **Reading key**. Look for a `doxa-device-` label. Stop on any error or mismatch.

```sh
ssh-keygen -E sha256 -lf "$HOME/reading.pub"
```

4. Run the same script in `reading` mode. Check the entire line, especially `command=`, the home directory and the library folder, before typing `yes`. The forced command limits this key to Cloud Librarian.

```sh
sh "$HOME/enroll_ssh_key.sh" reading "$HOME/reading.pub"
```

5. After a manual install, tap **Verify access and connect**. An empty library is expected. Close and reopen Doxa, reconnect and check that the library refreshes before you close the terminal. Use [Another phone](ssh-access.md#how-to-enroll-another-device) for the next device.

## Install a public line

The server owner does this once per key. **Save public key (.pub)** writes the entire authorized_keys entry with one final line break, including any command restrictions. Exchange only the **public** line through a trusted channel. Before installing the line, compare its SHA-256 fingerprint with the value displayed by Doxa. For example, save only that line in a temporary text file such as `phone.pub` and run `ssh-keygen -E sha256 -lf phone.pub`. Check the account, the restrictions and the final key label before authorizing access.

| Label at the end | Check the start of the line |
| --- | --- |
| `doxa-full-…` or `doxa-admin-…` | `restrict` with no forced command. Only approve this for administration. |
| `doxa-device-…` with Cloud Librarian | `restrict,command="…/.local/lib/doxa-remote/gate --root … --profile … --grant … --fingerprint …"` with the exact home, folder, profile, grant and device fingerprint |
| `doxa-device-…` with SFTP only | `restrict,command="internal-sftp"` on a server-confined account |

The Cloud Librarian command identifies the profile and device. Cloud Librarian looks up the current permission for that person on each request. Changing a permission keeps the public lines intact. Use the exact exported line and never add a role to it.

OpenSSH’s [`restrict`](https://man.openbsd.org/sshd.8#restrict) disables terminal allocation, port, agent and X11 forwarding and `~/.ssh/rc`. An Owner key can still run arbitrary commands as the account because its line has no forced `command=`. Keep `restrict` on both keys.

For a Doxa export, follow the [script instructions](#install-the-owner-public-line). Use `setup` for either Owner key label, `reading` for the first owner device or `sftp` for a [confined SFTP account](#sftp-only) with access to a trusted server terminal. Leave Doxa and other key writers idle throughout. The script appends outside the managed section. It cannot coordinate with concurrent writers or verify the section digest.

### Editor alternative

For a typical OpenSSH account using the default file, run these commands **as the library account**. Check the file and directory first. If the server manages keys centrally, use its normal key management tool and leave QR invitations off.

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

While Doxa is idle, append the entire copied line on its own line at the end of the file, after any Doxa end marker. Preserve existing entries. Keep the quotes, command, restrictions and label intact. Save and exit. With nano use Ctrl+O, Enter, then Ctrl+X. Check the installed fingerprints with `ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"`. Never paste a key line into a shell prompt.

OpenSSH’s [authorized_keys format](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) explains the restrictions. The [ssh-keygen manual](https://man.openbsd.org/ssh-keygen.1) covers fingerprint checks.

## Recover the owner profile

If another Owner phone still works, use it to [enroll the replacement](ssh-access.md#owner).

If you lost your last Owner phone, you need an active Cloud Librarian and independent access to the server. If you cannot sign in, restore shell access first through the local console or your hosting provider’s recovery process. Doxa cannot retrieve a lost private key. You can authorize a new Owner key for the existing profile.

1. On a phone without a saved library connection, [create an Owner key](#create-the-owner-key) and [install its public line](#install-a-public-line) using an independent login if needed. Leave the existing Doxa section intact.
2. In **Cloud Library → Set up with SSH**, sign in with the saved Owner key. Check the server fingerprint, account, library folder and owner profile under **Recover Owner access**. Give this phone a device name. If the account has never had a managed Doxa section, select **Enable QR invitations if needed**.
3. Stop other key editors, confirm exclusive control and tap **Recover Owner access**. Doxa adds a restricted reading key to the same owner profile and verifies a fresh login. Books and reading history stay in place.
4. If interrupted, reopen SSH setup with the same key and choose **Recover Owner access**. Keep the saved reading key until verification finishes. After connecting, [revoke lost devices](#manage-users-and-devices) and remove each lost Owner public key separately. Recovery leaves existing logins in place.

## Invitations

Only show the code directly to the intended recipient. Never send a screenshot. For a one-scan invitation the code holds a setup credential that expires after ten minutes. The receiving phone makes its own reading key. Only full SSH access needs a return scan. [Choose the right invitation](ssh-access.md#how-to-enroll-another-device).

- A failed claim consumes the invitation. Make a new one. If the reply was lost, keep the saved key and try **Verify access and connect**. On the issuing phone use **Check invitation**. Look in **People → View people** before creating another person. Choose **Existing person** if the profile exists.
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

**If the code expires or the connection drops**, try **Verify Owner key** first if you already granted access. If needed, reopen the authorization and request screens and repeat both scans using the same key. An exact match leaves the existing line alone. If the key utility cannot run or the server disallows the second channel, use **Keys on this phone → Owner key → Save public key (.pub)**, [install that public line manually](#install-a-public-line) and verify on the new phone.

### Forgetting a key and revoking access

Before forgetting your last working Owner key, test another login. **You may need to repeat manual setup.**

**Server → Keys on this phone → Remove Owner key from this phone → Revoke SSH access and remove keys** removes this phone’s Doxa-generated Owner public line from the server first. Check the exact key, stop other key editors and authenticate. Doxa then permanently deletes the Owner key and its paired reading key from the phone. **Connection → Remove connection from this phone** also removes the saved connection. Neither action edits your original setup keyfile or removes its login. Other phones keep working.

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

For a personal SFTP account without a helper, check the host fingerprint and sign in through **Set up with SSH** on each phone. Choose **Continue with personal SFTP** when offered. Confirm that no other device will write until you finish. In **Server → Keys on this phone** select **Generate SFTP key**, then **Save public key (.pub)** or **Copy public key line**. Have the server owner [install it](#install-a-public-line) and tap **Verify access and connect**. Repeat for another phone using the exact same library folder. QR invitations need Cloud Librarian.

The server must confine file access to the intended library and keep SSH authorization files outside the writable area. The forced SFTP command alone does not enforce folder boundaries. For an upgrade in Libre, finish all transfers, stop all other writers, choose **Server → Connection → Disconnect** and open **Server → Sharing → Install Cloud Librarian**. If the first connection is interrupted after registration, use **Finish setup** to verify the new reading key. Follow [activation](ssh-access.md#set-up-cloud-librarian) and retire the old SFTP device lines on the server.

## Troubleshooting

- **An older test library won’t open.** Doxa cannot convert a v3 store or a device-based v4 test library in place, including one switched to SFTP fallback. Preserve the folder and a backup. Use a separate account and empty folder for a new library. Editing `library.json` cannot migrate it. Personal SFTP libraries that never used Cloud Librarian are unaffected.
- **Owner key setup failed.** Keep password or file access available. Check the public line and try the saved key before creating another. The utility may need a supported processor, command execution and two simultaneous SSH channels. [Manual setup](#manual-setup) avoids the separate utility.
- **End a setup session.** Use **Lock full SSH access**. A normal library refresh tests the reading key. To check the Owner key, choose **Verify Owner key**.

- **Check server is disabled.** Fill in all connection fields. The port must be 1–65535. The folder must start with `/` and cannot be the root directory itself.
- **Authorization expired or cancelled.** Open SSH setup again and authenticate. Full access lasts at most 15 minutes and expires after more than 90 seconds in the background.
- **Cloud Librarian is missing or differs from this build.** Check that you reached the original server, account and folder. Leave any existing gate in place. An active library is bound to the original installation. Copying a fresh binary to the same path cannot restore that identity. Contact the administrator for recovery before reconnecting.
- **First activation interrupted.** Keep the original key and folder. On the first phone try **Finish setup → Continue setup with this reading key**. If reading already works, keep the pair and retry only the [QR option](ssh-access.md#set-up-cloud-librarian).
- **Owner verification failed.** Check the account home, gate path, grant and fingerprint in the installed line. For a linked phone, check approval and the effective OpenSSH key sources. Keep the phone’s existing key while diagnosing a lost response.
- **SFTP key missing or rejected.** Check the server account and installed line first. If the key was lost, remove the old line on the server. Use **Remove SFTP key from this phone** and **Generate SFTP key** in **Server → Keys on this phone**. Install the replacement line and verify again. Keep the connection profile.
- **Lost phone.** Have the administrator revoke the matching device grant first. Withdraw the corresponding SSH access, including any Owner key line, and close active sessions. Leave the marked section to Cloud Librarian. Review the account if the phone had administrator access. Removing a server line alone does not terminate existing sessions.
- **Removing a key from the phone is permanent.** A generated private key cannot be exported. See [removing the Owner key and revoking device access](#forgetting-a-key-and-revoking-access).

[Back to enrollment](ssh-access.md) · [Cloud Library](cloud-library.md) · [Owner enrollment trace](owner-enrollment-audit.md) · [Reader enrollment trace](reader-enrollment-audit.md)
