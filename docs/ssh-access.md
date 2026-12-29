# How to enroll an owner

Choose **one** route. Each gives this phone its own hardware-backed Owner key in Android Keystore. Keep a secure screen lock and a separate way to sign in to the server. Anyone who can use the Owner key controls the whole library and the SSH account.

## 1. Manually enroll by keyfile · Recommended for a new library

**Your keyfile is only for setup.** Android generates a fresh Owner key on the phone. Doxa uses the keyfile once to sign in and register the new public key on the server. After verification, Doxa uses the phone’s own keys. It never saves your keyfile or its passphrase. The private key file stays where you saved it.

1. In **Cloud Library → Set up with SSH**, enter the server, port, username and absolute library folder. Tap **Check server** and [compare the server fingerprint](#prepare-the-server).
2. Choose **SSH key → Choose private key**. Select an existing RSA or P-256 key that can sign in to this account. Enter its passphrase if needed.
3. Tap **Add an Owner key… → Add and verify** and authenticate with Android. Wait for **Owner key verified**. Doxa checks that this phone can sign in with its new key.
4. If Doxa finds one matching public key entry, check the account, fingerprint and comment. Choose **Keep authorized** to leave the login working. Back also keeps it. Choose **Deauthorize on server** to remove that public entry from this account’s `~/.ssh/authorized_keys`. Confirm another login works, pause other key edits and authenticate with Android.
5. Select **Use saved Owner key**, connect and [activate Cloud Librarian](#activate-cloud-librarian-and-verify-the-first-device). Enable QR invitations if you want to add another phone later.

**Your private key file is never deleted or changed.** Deauthorization affects every computer or phone that relies on that entry the next time it signs in. Existing sessions stay open. If you use the same key for your usual shell login, keeping it authorized lets you continue using it. Doxa discards its temporary copy either way.

Doxa matches the public key it derives from the private key you used. If the entry is missing, duplicated, restricted or changed, Doxa leaves the file alone. If a connection drops during removal, check the matching entry in `~/.ssh/authorized_keys` from another login before trying again.

## 2. Manually enroll by password

1. Enter the same server details under **Cloud Library → Set up with SSH**, tap **Check server** and verify the fingerprint.
2. Choose **Password** and enter the SSH password. Tap **Add an Owner key… → Add and verify** and authenticate with Android.
3. After **Owner key verified**, connect with **Use saved Owner key** and [activate Cloud Librarian](#activate-cloud-librarian-and-verify-the-first-device). Doxa leaves password login unchanged. See [password and recovery options](#use-a-password-to-install-a-key).

## 3. Add an Owner key from another owner device · Recommended for an existing library

1. **Current phone** — Choose **Cloud Library → People → Add my device → Full access**. Keep the invitation on screen.
2. **New phone** — Choose **Cloud Library → Scan invitation**. Scan directly from the current phone, review the account, name the phone and tap **Confirm account and generate Owner key**. Authenticate with Android.
3. **Current phone** — Tap **Scan key request** and scan the new phone’s screen. Doxa checks that the signed reply matches this invitation. Check the phone’s name, stop other SSH key edits and tap **Authorize device**. Authenticate with Android.
4. **New phone** — Tap **Verify access and connect**. Doxa tests the new Owner key, then sets up a separate reading key on the same owner profile. No second approval or private key transfer is needed.

If approval may have succeeded, try **Verify access and connect** before starting over. Cancelling setup leaves any approved SSH access in place. For reading and managing books without shell access, choose [Reduced access](#another-phone). For a different person, choose [For someone else](#add-a-reader).

## Setup details and alternatives

**Connect** by itself can use a keyfile or password for one session. Choose **Add an Owner key…** to keep access. Android must confirm hardware protection for Owner and reading keys, including Guest access. Removing your secure screen lock invalidates the Owner key.

Automatic installation uses a Linux shell, SFTP and the account’s usual `~/.ssh/authorized_keys`. Doxa reuses a matching Cloud Librarian. If the installed version lacks the new key commands or the library has no helper yet, Doxa asks to use a verified copy under `~/.local/lib/doxa-key-setup/`. This leaves any existing library helper in place and does not turn on sharing. Pause other key edits during setup. Full access by QR also needs [QR invitations enabled](#enable-qr-invitations-on-the-server) and a working Owner key on the current phone. If you have no setup keyfile or password, or the server cannot run the key utility, [install this phone’s public key by hand](#first-time-using-ssh-set-up-the-first-phone-by-hand). If you lost all your phones, [recover the owner profile](#recover-the-owner-profile).

**Testing an earlier v4 build?** Cloud Librarian now reads permissions from a user list. It cannot open a test library that used the older device-based permissions, including one switched to SFTP fallback. Keep the old folder and a backup. Use a separate SSH test account and an empty library folder for this build. Editing the version in `library.json` cannot convert the permissions. Personal SFTP libraries that have never used Cloud Librarian are unaffected.

**The owner is the person who controls the library.** Your owner profile is your permanent Doxa identity in this library. Personal SFTP uses that profile automatically. Cloud Librarian uses the same profile for your linked devices. Your reading position, notes and shelves belong to the profile, so changing how you connect or replacing a key keeps your history together.

| Key | What it does | Where it belongs |
| --- | --- | --- |
| Server host key | Identifies the server to Doxa | Compare its SHA-256 fingerprint with a trusted copy |
| Owner key | Can run commands as the SSH account, install Cloud Librarian and manage access | Only on devices you trust with the entire account. Its public line stays outside Doxa’s managed section. |
| Device key | Signs in for everyday reading, uploads and downloads within the granted permissions | One per phone, with its own public line |

## First time using SSH? Set up the first phone by hand

This walkthrough assumes SSH already works and you can open a terminal on the Linux computer that will hold your books. Use **Doxa Libre** on the phone. Leave the terminal open until you finish. You can do this on your home network without exposing SSH to the internet.

**Manual setup uses a POSIX shell.** Save [enroll_ssh_key.sh](../tools/scripts/enroll_ssh_key.sh) from this repository in the Linux account’s home directory. On GitHub use **Download raw file**. The script uses POSIX `sh` and standard utilities. The separate fingerprint checks use OpenSSH’s `ssh-keygen`. You can check the public files on another trusted computer if necessary.

There are two public lines for the Linux account. The Owner key lets Doxa set up Cloud Librarian. The second key limits everyday reading to Cloud Librarian commands. You install the first line here. You only need to install the second by hand if the automatic step fails. Each `.pub` file contains one complete line. The private part stays on the phone.

### 1. Get the details from Linux

Sign in as the account that should hold the books. Run the following commands in its terminal, one line at a time. You do not need `sudo`.

```sh
id -un
printf '%s\n' "$HOME"
```

Find the computer’s local IP address in its network settings or your router’s device list. The example uses the account `reader`, home `/home/reader` and address `192.168.1.20`. **Use your own results.**

| Doxa field | Example | How to find it |
| --- | --- | --- |
| Host | `192.168.1.20` | The computer’s address reachable from the phone. With several addresses, use the one on your home network. For a VM or WSL, use the address and port forwarded to the guest. |
| Port | `22` | The SSH port. Use the forwarded port if you set one up. |
| Username | `reader` | Output of `id -un` |
| Absolute folder path | `/home/reader/Books` | Your home directory followed by `/Books`. Enter the full path without `~`. |
| SSH home directory | `/home/reader` | Output of the second command. You’ll need this later for the device key. |

Run `mkdir -m 700 "$HOME/Books"` once. If that folder already exists, leave it alone and make a new empty folder with a different name. Enter the new path on the phone. Doxa stores a database and book files here. Add books through Doxa.

### 2. Save the setup key on the phone

1. Set a PIN, password or pattern on the phone. Open **Cloud Library → Set up with SSH**, fill in the first four fields and tap **Check server**.
2. Check the server fingerprint against the [fingerprints from the Linux terminal](#prepare-the-server). This identifies the computer. Stop if none match.
3. Tap **SSH key → Generate an Owner key on this device** and authenticate with Android.
4. Under **Owner key**, tap **Save public key (.pub)**. Save to Downloads. Transfer that one file to the Linux account’s home directory by USB or another trusted route. If the server is headless, an existing file transfer connection works too. For this walkthrough rename the copy on Linux to `setup.pub`.

### 3. Add that public key on Linux

The file `~/.ssh/authorized_keys` is the account’s list of allowed public keys. `~` means your home directory. These instructions assume the usual OpenSSH key file on a personal account. If another program manages that file, ask the server administrator to [install the public line](#install-a-public-line) instead.

Check the file you transferred.

```sh
ssh-keygen -E sha256 -lf "$HOME/setup.pub"
```

Look for one fingerprint matching **Owner key** on the phone and a label starting with `doxa-full-`. This fingerprint identifies the phone key. It differs from the server fingerprint in step 2. Stop on any error or mismatch.

Keep Doxa idle and close any other key editors. Run this as the library account.

```sh
sh "$HOME/enroll_ssh_key.sh" setup "$HOME/setup.pub"
```

Check the destination and the entire displayed line against the phone, including the opening `restrict`. The fingerprint only identifies the key. Type `yes` to add it. Any other answer cancels. The script creates the directory and file if missing, preserves existing logins and skips an exact repeat. If it reports a conflict or a permission problem, [check the account and key file](#enable-qr-invitations-on-the-server). Never use `sudo` to get past an error.

### 4. Install Cloud Librarian and add the reading key

1. Back on the phone keep **Use saved Owner key** selected. Tap **Trust and connect** or **Connect**. Follow [activation](#activate-cloud-librarian-and-verify-the-first-device). If you want to link more phones by QR later, read [Enable QR invitations](#enable-qr-invitations-on-the-server) before approving.
2. If Doxa opens and refreshes the library, **skip to step 5**. If **Set up this device** appears, try **Verify access and connect** first in case only the reply was lost. If the key cannot sign in, check the **SSH home directory**. Use `/home/reader` in the example. Tap **Save public key (.pub)** again. Transfer this *second* file to the same home directory and name it `reading.pub`. Keep both SSH entries.
3. Check the second fingerprint against **This device**. Look for a `doxa-device-` label. Stop on any error or mismatch.

```sh
ssh-keygen -E sha256 -lf "$HOME/reading.pub"
```

4. Run the same script in `reading` mode. Check the entire line, especially `command=`, the home directory and the library folder, before typing `yes`. The forced command limits this key to Cloud Librarian.

```sh
sh "$HOME/enroll_ssh_key.sh" reading "$HOME/reading.pub"
```

5. After a manual install, tap **Verify access and connect**. An empty library is expected. Close and reopen Doxa, reconnect and check that the library refreshes before you close the terminal. Use [Another phone](#another-phone) for the next device.

## First phone

### Prepare the server

Full access can change unrelated files on the account. We recommend a separate, unprivileged SSH account in an isolated container or VM. Both precautions are optional. These examples assume its name is `reader`, its home is `/home/reader` and the library folder is `/home/reader/Books`. Substitute your actual values. Use a new empty directory for the first library. An existing collection of EPUBs is not a Doxa library.

From a trusted server terminal as the library account, check the home directory and create the new folder if needed.

```sh
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

If the directory already exists, inspect it before proceeding. Leave existing files in place. Use a different empty folder if needed. For Cloud Librarian choose an absolute path with letters, digits, dots, underscores and hyphens in the folder names.

For Cloud Librarian, setup needs SFTP and SSH command access on Linux. After setup, the restricted device key runs a single command over SSH. For a file-only account use [personal SFTP](#sftp-only). Use a different empty folder for an old test library. Doxa cannot convert a v3 library in place.

Ask the server owner for the SSH host fingerprint over a trusted channel. On a typical Linux server the owner can print the public host key fingerprints with this command.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

### Enable QR invitations on the server

**Optional.** For one phone you can skip this step. If OpenSSH already accepts keys from the account’s [usual key file](https://man.openbsd.org/sshd_config#AuthorizedKeysFile), you can enable invitations without root access, a second key file or an sshd configuration change.

1. As the library account, check that you own your home and no other account can write there. Use a real `~/.ssh` directory (mode `0700`) and an existing regular `~/.ssh/authorized_keys` file (mode `0600`), both owned by the account. The file must have exactly one hard link. Do not use symlinks. If the file is absent, [prepare it](#install-a-public-line) before enabling invitations. Leave room for new keys. The **entire file**, including existing entries and the Doxa section, must fit in 65,536 bytes.
2. Keep an independent sign-in open. Stop other writers before setup. Keep editors, key managers and provisioning jobs from changing the file during any Doxa key update. Doxa cannot lock out external tools. If you cannot prevent overlapping writes, leave QR invitations off.
3. On the first phone, check **Enable QR invitations** during [activation](#activate-cloud-librarian-and-verify-the-first-device). Cloud Librarian adds a section at the top of the file between `# BEGIN DOXA MANAGED KEYS v1 …` and `# END DOXA MANAGED KEYS v1 …`. It preserves every byte outside that section. Leave the markers and their contents to Doxa.

Owner keys, the first reading key and any independent recovery login stay **outside the section**. This applies to both automatic and manual installation. Revoking a device in Doxa leaves those entries in place. Keep Doxa’s linked keys out of every other login source. Malformed markers, duplicate keys or conflicting changes can stop linking. If that happens, preserve the file and check it against a trusted copy before retrying.

<a id="create-the-full-access-key"></a>

### Create the Owner key

1. Tap the cloud icon, then **Set up with SSH**. Enter the server address, SSH port, username and **Absolute folder path**. Use the path as seen by the SSH account.
2. Tap **Check server**. Compare the complete displayed fingerprint with the server’s host fingerprint. Stop if it differs.
3. Select **SSH key** → **Generate an Owner key on this device**. Confirm with Android’s secure screen lock or strong biometrics.
4. Under **Owner key**, tap **Save public key (.pub)** or **Copy public key line**. [Install that line on the server](#install-a-public-line). Generating the key on the phone does not give it access yet.
5. Leave **Use saved Owner key** checked. Tap **Connect** or **Trust and connect**. If the screen closed, reopen **Set up with SSH**.

If you already have a setup login, use the [keyfile or password route above](#how-to-enroll-an-owner). Doxa never saves the selected or pasted private key as this phone’s Owner key.

### Use a password to install a key

If you already sign in with an SSH password, you can use it once to install the first Owner public key. Skip this section if you installed that key manually.

1. Tap **Check server** and check the server fingerprint. Choose **Password**. Type your SSH password in **Setup password** or tap **Fill with Android**. To ask your Android password manager to save a password after sign-in, select **Offer to save with Android after sign-in**. Doxa does not store the password. A different host name, port, account or server key needs a separate entry. This option never saves a private key passphrase.
2. On a personal Linux shell account using the usual OpenSSH key file and SFTP access, tap **Add an Owner key…**. Check the login, stop any other key edits and tap **Add and verify**. Confirm with Android. This step may create `~/.ssh` and `authorized_keys` if missing. It preserves existing logins. If the key utility cannot run, [set up the first phone by hand](#first-time-using-ssh-set-up-the-first-phone-by-hand). For a central key manager, ask the administrator to add the public line. For file-only accounts use [personal SFTP](#sftp-only).
3. Wait for **Owner key verified**. Doxa opens a separate connection using the key alone and checks command access. If verification fails, leave password access enabled, check the public line and retry with the same key. Select **Use saved Owner key** and tap **Connect** to continue with activation. The reading key comes next, during Cloud Librarian activation.

**If the server is reachable from the internet, we strongly recommend disabling SSH password sign-in after testing key access and a separate recovery login.** Doxa never changes `sshd`. Ask the server administrator to review [PasswordAuthentication](https://man.openbsd.org/sshd_config#PasswordAuthentication) and any keyboard-interactive login that also accepts a password. Keep a working terminal open throughout. Check with the administrator before changing a server that uses two-factor authentication.

### Activate Cloud Librarian and verify the first device

1. Check the account, folder and library before approving creation or activation. For a personal file-only library use [SFTP only](#sftp-only). For Cloud Librarian, finish any outstanding transfers and stop all other writers, including SFTP sessions.
2. Review **Install Cloud Librarian** or **Manage Cloud Librarian**. Confirm **I control this account and have stopped other writers.** Only check **Enable QR invitations** after the [account checks](#enable-qr-invitations-on-the-server). Doxa cannot check which files OpenSSH actually reads.
3. Approve the requested actions. Doxa installs or verifies the gate at `~/.local/lib/doxa-remote/gate`, activates the library and registers the first device grant for your owner profile. This also works for an existing personal v4 library. Once activated, use the gate for library access. Removing the program does not restore SFTP access in Doxa.
4. Doxa tries to add the first restricted line to `~/.ssh/authorized_keys` outside the managed section. This step uses the setup login, Cloud Librarian and two simultaneous SSH command channels on Linux. It can create the directory and file if needed. It runs even when **Enable QR invitations** is off. Once the setup session ends, Doxa opens a new connection with the reading key.
5. Check that the expected library opens and refreshes. If setup is pending, [check or install the reading line by hand](#4-install-cloud-librarian-and-add-the-reading-key). If only the QR step failed, keep both keys and retry QR setup below.

**Server → Keys on this phone** shows the Owner key and its paired reading key, including both fingerprints and Android security levels. Day-to-day reading can reconnect without an Owner key prompt. Tap **Reconnect** on the cloud screen to reconnect a verified device.

Keep an independent administrator login. The Owner key can run commands as the account. Use **Lock full access** to end an active setup session. To enable invitations later, check the [account and key file](#enable-qr-invitations-on-the-server), disconnect and keep the profile, then reopen **Server → Connection → Set up with SSH** on the original device. Review **Manage Cloud Librarian** and enable the QR option.

## Install a public line

The server owner does this once per key. **Save public key (.pub)** writes the entire authorized_keys entry with one final line break, including any command restrictions. Exchange only the **public** line through a trusted channel. Before installing the line, compare its SHA-256 fingerprint with the value displayed by Doxa. For example, save only that line in a temporary text file such as `phone.pub` and run `ssh-keygen -E sha256 -lf phone.pub`. Check the account, the restrictions and the final key label before authorizing access.

| Label at the end | Check the start of the line |
| --- | --- |
| `doxa-full-…` or `doxa-admin-…` | `restrict` with no forced command. Only approve this for administration. |
| `doxa-device-…` with Cloud Librarian | `restrict,command="…/.local/lib/doxa-remote/gate --root … --profile … --grant … --fingerprint …"` with the exact home, folder, profile, grant and device fingerprint |
| `doxa-device-…` with SFTP only | `restrict,command="internal-sftp"` on a server-confined account |

The Cloud Librarian command identifies the profile and device. Cloud Librarian looks up the current permission for that person on each request. Changing a permission keeps the public lines intact. Use the exact exported line and never add a role to it.

OpenSSH’s [`restrict`](https://man.openbsd.org/sshd.8#restrict) disables terminal allocation, port, agent and X11 forwarding and `~/.ssh/rc`. An Owner key can still run arbitrary commands as the account because its line has no forced `command=`. Keep `restrict` on both keys.

For a Doxa export, follow the [script instructions](#3-add-that-public-key-on-linux). Use `setup` for either Owner key label, `reading` for the first owner device or `sftp` for a [confined SFTP account](#sftp-only) with access to a trusted server terminal. Leave Doxa and other key writers idle throughout. The script appends outside the managed section. It cannot coordinate with concurrent writers or verify the section digest.

**Editor alternative.** For a typical OpenSSH account using the default file, run these commands **as the library account**. Check the file and directory first. If the server manages keys centrally, use its normal key management tool and leave QR invitations off.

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

If another owner phone still works, use [Another phone](#another-phone). If you have lost every linked device, you can recover the existing owner profile on a replacement phone. This requires an active Cloud Librarian and an Owner key already authorized for the account.

1. On a phone without a saved library connection, [create an Owner key](#create-the-owner-key) and [install its public line](#install-a-public-line) using an independent login if needed. Leave the existing Doxa section intact.
2. In **Cloud Library → Set up with SSH**, sign in with the saved Owner key. Check the server fingerprint, account, library folder and owner profile under **Recover owner access**. Give this phone a device name. If the account has never had a managed Doxa section, select **Enable QR invitations if needed**.
3. Stop other key editors, confirm exclusive control and tap **Recover access**. Doxa adds a restricted reading key to the same owner profile and verifies a fresh login. Books and reading history stay in place.
4. If interrupted, reopen SSH setup with the same key and choose **Resume recovery**. Keep the saved device key until verification finishes. After connecting, [revoke lost devices](#manage-users-and-devices) and remove each lost Owner public key separately. Recovery leaves existing logins in place.

## Another phone

Use this for **another device you control**. The owner, Friends and Managers can link a phone to the same profile. Both devices share reading history and permissions. A Manager can delete books for everyone. Guests cannot issue invitations. Linking creates a new restricted device key without copying any private key or granting shell access. For a personal SFTP library, follow [SFTP only](#sftp-only).

1. On a phone with an Owner key, choose **People → Add my device → Reduced access → Show invitation QR**. Other eligible phones use **My profile → Add my device → Show one-time QR code**. Keep the screen private. The code contains a temporary SSH credential and expires after ten minutes.
2. On the new phone, choose **Cloud Library → Scan invitation** and scan directly from the first screen. Review the account, library and permissions. Doxa checks the server key automatically.
3. Name the phone and choose **Link this device**. Doxa creates a new key on this phone and signs in with it to check access. The first phone has nothing else to approve.

**Anyone with a copy of the QR can claim it first.** Don’t send a screenshot. If the wrong phone joins, [revoke that device](#manage-users-and-devices). Use **Refresh status** if the connection drops and **Cancel invitation** for an unused code. Closing the dialog or choosing **Forget invitation on this device** leaves the code valid until use, cancellation or expiry. Cloud Librarian rejects late claims even if the temporary entry is still in the SSH file. It removes expired entries the next time it handles enrollment. An already accepted claim can finish after a disconnect. Same-user linking allows one open invitation per issuing device, five starts per profile in a rolling hour and up to five active devices per profile.

<a id="add-an-administrator"></a>

## Add an Owner key

This section is for a phone **already linked with reduced access**. For a new phone, use [full access in one approval](#how-to-enroll-an-owner). For reading and syncing your own books, stop after [linking another phone](#another-phone). For a separate reading history use [Add a reader](#add-a-reader).

Both phones need a secure screen lock and a connection to the same owner profile. Finish any pending owner invitation first. Keep a separate recovery login. The approving phone needs a working, saved Owner key. The automated step uses the [existing Doxa section](#enable-qr-invitations-on-the-server), Linux with SFTP and two simultaneous SSH command channels. Stop any other editor or job that changes SSH keys.

In Cloud Library, open **Server** on the full-access phone and **My profile** on the reduced-access phone. On each phone choose **Keys on this phone → Add an Owner key**. The options depend on the keys already saved on each phone.

| Where | What to tap | What changes |
| --- | --- | --- |
| Approving phone | **Add an Owner key** | Keep the invitation on screen. Both scans must happen within ten minutes. |
| New phone | **Scan Owner invitation** → **Generate request**, then authenticate | Scan the approving phone. Android creates or reuses a pending Owner key. The existing reading key signs a reply specific to that invitation. Nothing changes on the server yet. |
| Approving phone | **Scan Owner key request** | Scan directly from the new phone. Doxa checks the signature and the saved connection automatically. Check the account, folder and linked device shown on screen. |
| Approving phone | **Grant full SSH access**, then authenticate again | This phone checks both device grants for the owner profile and adds one SSH public key outside the managed section. Anyone with that access can read private data and change other keys. **Verify on the new phone** means approval finished, with sign-in still to check. |
| New phone | **Verify Owner key**, then authenticate | This phone checks the new SSH login and signs in again with its existing reading key. Only after both succeed does Doxa pair the two. Wait for **Owner key verified** before retiring the old login. Both phones keep using their restricted device keys for reading. |

**Already have a saved Owner key?** Choose **Test Owner key** on that phone. A normal library refresh only checks the reading connection. There is no need to reinstall Cloud Librarian.

**If the code expires or the connection drops**, try **Verify Owner key** first if you already granted access. If needed, reopen **Add an Owner key** on both phones and repeat both scans using the same key. An exact match leaves the existing line alone. If the key utility cannot run or the server disallows the second channel, use **Keys on this phone → Owner key → Save public key (.pub)**, [install that public line manually](#install-a-public-line) and verify on the new phone.

### Forgetting a key and revoking access

Before forgetting your last working Owner key, test another login. **You may need to repeat manual setup.**

**Server → Keys on this phone → Forget Owner key** removes this phone’s Doxa-generated Owner public line from the server first. Check the exact key, stop other key editors and authenticate. Doxa then permanently deletes the Owner key and its paired reading key from the phone. **Connection → Forget connection** also removes the saved connection. Neither action edits your original setup keyfile or removes its login. Other phones keep working.

If removal cannot be confirmed, Doxa keeps the local key. Check the server with an independent login. Use **I checked the server** only after confirming that exact line was never installed or has already been removed. An unfinished upgrade of a linked phone leaves its independent reading key intact.

To retire a phone completely, [revoke its device grant](#manage-users-and-devices) and close open sessions. Revoking the grant alone leaves shell access in place. If you lost the phone, remove the exact Owner line through a trusted server login. Preserve recovery logins and leave the managed section to Cloud Librarian.

[Removing Android’s secure screen lock](https://developer.android.com/reference/android/security/keystore/KeyPermanentlyInvalidatedException) invalidates that phone’s Owner key. Adding a PIN again cannot restore it. The paired reading key can still work until you forget the pair. Verify another way into the library before forgetting either key. To replace the pair, set a secure lock, link the device again and request a new Owner key.

## Add a reader

Under **People → Invite**, choose how this phone should join.

- **New user** creates a separate profile. Enter a name and choose a role.
- **Existing user** adds a phone to the selected profile. Check the name, role and user ID. Friends and Managers share their reading history across devices. Guest history stays on each phone. Existing devices keep working. Change roles separately in **People → View people**.

A Friend or Manager with a working phone can also [link another phone](#another-phone) without involving the owner.

Before you start, the library needs Cloud Librarian with [QR invitations enabled](#enable-qr-invitations-on-the-server). The verified owner phone needs a [saved Owner key](#create-the-owner-key) for the account. Keep the key on that phone. There is no public sign-up.

| Role | Books | Reading data |
| --- | --- | --- |
| Guest (default) | Browse and download | Stays on this device |
| Friend | Browse and download | Syncs to the new reader profile |
| Manager | Also upload, verify and repair the library, edit shared metadata and permanently delete books | Syncs to the new reader profile |

Friends and Managers can link devices to their own profiles. Only an Owner key can add readers or change permissions. A Manager can delete a book for everyone. An administrator with direct access to the server files can read synced data, including notes and shelves.

1. On the owner phone select the person and review the role. Tap **Show one-time QR code** and authenticate if prompted. Show the screen only to the intended reader. Anyone with a copy can claim this access first.
2. On the new phone choose **Cloud Library → Scan invitation**. Scan the owner’s screen, check the account and permissions, name the device and tap **Link this device**.
3. Doxa checks the server key automatically and signs in with the new phone’s own key. No return scan or manual fingerprint check. Once the library opens, [revoke any lost device](#manage-users-and-devices).

**If the connection drops**, keep the new phone’s saved key and retry **Verify access and connect**. Use **Refresh status** on the owner phone to see whether access was granted. Check **People → View people** before creating another invitation. Use **Existing user** if the reader already appears.

## Manage users and devices

- Open **People** on an Owner phone with full access or **My profile** on a linked phone. **My devices** lists phones on your profile. From another connected phone, the owner, a Friend or a Manager can select **Revoke device** for a lost phone. Check the name and fingerprint first. Other linked phones keep working. Existing downloads remain on the removed phone.
- **People → View people** requires an Owner key. Choose a person, then select a phone to review or revoke it. **Change permission** affects every linked device for that person. The owner profile always has Manager permissions.
- To replace a lost phone, open **People → View people**, choose the reader and tap **Add device**. Show a [one-time invitation](#add-a-reader) and scan it on the replacement phone. This keeps the profile, permission and history. Verify the new phone, then select the lost device on the same profile and tap **Revoke device**.
- **Revoke access** blocks the selected person’s devices and open invitations. Check the device count before confirming. Existing downloads and reading history remain. Adding the person again starts a separate profile.
- A change to Guest leaves remote history on the server. Guest activity stays on the phone. If a reply gets lost, refresh the list and use **Review pending change** before retrying. **Forget local retry** cannot undo a server change.

## Pause sharing and switch to personal SFTP

Use a connected owner phone with a verified Owner key. Finish all transfers, stop every other writer and disconnect this phone. Open **Server → Sharing → Review sharing → Review server**. Authenticate with the Owner key and check the account, folder, users and devices.

1. Confirm exclusive access and choose **Pause sharing**. Review the server again. All linked phones lose shared access until you resume it. Profiles and files stay in place.
2. To continue, confirm **Remove Cloud Librarian** separately. This affects every library using the same executable on the SSH account. You can still choose **Resume sharing** instead while the helper is installed.
3. Review the server and choose **Start personal SFTP session**. Only one owner phone may write at a time. Use **Finish personal SFTP session** before switching phones. After an interruption, reconnect the last writing phone first to finish its pending work.
4. To share again, finish the session and choose **Reinstall Cloud Librarian**. Review the users and devices again, then choose **Resume sharing**. Doxa checks the reading key before reconnecting. Revoked devices remain revoked.

If a step loses its reply, use **Review server** to check what finished. A connection failure alone never turns on personal SFTP.

## SFTP only

If you already have an authorized SSH key file, select it with Android’s file picker and enable **Remember this file for personal SFTP** before connecting. Choose personal SFTP and confirm the single-writer warning. Doxa remembers permission to read the original file. Leave it in place. Android Password Manager can save the file’s passphrase and may ask you to select it on reconnect. Removing the preference leaves the file, the password manager entry and server access intact. If you replace the file, select it again.

Personal SFTP does not require hardware protection or edit `authorized_keys`. A separate key per phone lets you revoke just one device. With a shared file, revocation affects every copy. Switching a shared library into temporary Owner fallback still requires its Owner key.

For a personal SFTP account without a helper, check the host fingerprint and sign in through **Set up with SSH** on each phone. Choose **Continue with SFTP** when offered. Confirm **I will use one writing device at a time.** In **Server → Keys on this phone** select **Generate device key**, then **Save public key (.pub)** or **Copy public key line**. Have the server owner [install it](#install-a-public-line) and tap **Verify device access**. Repeat for another phone using the exact same library folder. QR invitations need Cloud Librarian.

The server must confine file access to the intended library and keep SSH authorization files outside the writable area. The forced SFTP command alone does not enforce folder boundaries. For an upgrade in Libre, finish all transfers, stop all other writers, choose **Server → Connection → Disconnect** and open **Server → Sharing → Install Cloud Librarian**. If the first connection is interrupted after registration, use **Finish linking** to verify the new reading key. Follow [activation](#activate-cloud-librarian-and-verify-the-first-device) and retire the old SFTP device lines on the server.

## Troubleshooting

- **Check server is disabled.** Fill in all connection fields. The port must be 1–65535. The folder must start with `/` and cannot be the root directory itself.
- **Authorization expired or cancelled.** Open SSH setup again and authenticate. Full access lasts at most 15 minutes and expires after more than 90 seconds in the background.
- **Cloud Librarian is missing or differs from this build.** Check that you reached the original server, account and folder. Leave any existing gate in place. An active library is bound to the original installation. Copying a fresh binary to the same path cannot restore that identity. Contact the administrator for recovery before reconnecting.
- **First activation interrupted.** Keep the original key and folder. On the first phone try **Finish linking → Resume SSH setup with this key**. If reading already works, keep the pair and retry only the [QR option](#activate-cloud-librarian-and-verify-the-first-device).
- **Owner verification failed.** Check the account home, gate path, grant and fingerprint in the installed line. For a linked phone, check approval and the effective OpenSSH key sources. Keep the phone’s existing key while diagnosing a lost response.
- **SFTP device key missing or rejected.** Check the server account and installed line first. If the key was lost, remove the old line on the server. Use **Forget device key** and **Generate device key** in **Server → Keys on this phone**. Install the replacement line and verify again. Keep the connection profile.
- **Lost phone.** Have the administrator revoke the matching device grant first. Withdraw the corresponding SSH access, including any Owner key line, and close active sessions. Leave the marked section to Cloud Librarian. Review the account if the phone had administrator access. Removing a server line alone does not terminate existing sessions.
- **Forgetting a key is permanent on the phone.** A generated private key cannot be exported. See [removing the Owner key and revoking device access](#forgetting-a-key-and-revoking-access).

[Back to Cloud Library](cloud-library.md)

**Audit references** · [Owner enrollment](owner-enrollment-audit.md) · [Guest, Friend and Manager enrollment](reader-enrollment-audit.md)
