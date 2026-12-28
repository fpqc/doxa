# Set up SSH access for Cloud Library

**First library?** Start with [the first phone](#first-phone). **Already reading from this library?** Skip to [another phone](#another-phone). You can add a phone without copying a private key, installing Cloud Librarian again or giving that phone administrator access.

These steps use Doxa Libre, a v3 library and OpenSSH. You need someone who already has trusted access to the server. If that’s you, keep that connection open until you have tested the new sign-in.

| Key | What it does | Where it belongs |
| --- | --- | --- |
| Server host key | Identifies the server to Doxa | Compare its SHA-256 fingerprint with a trusted copy |
| Full-access key | Sets up the folder and installs or updates Cloud Librarian. It can run commands as the SSH account. | Only on a phone you trust to administer the account |
| Device key | Signs in for everyday reading, uploads and downloads | One new key for each phone, with its own line on the server |

A device key can change library data, including deleting books. Use this guide for your own devices. Keep a separate backup and an independent way to sign in to the server.

## First phone

### Prepare the server

Use a dedicated, unprivileged SSH account. These examples assume its name is `reader`, its home is `/home/reader` and the library folder is `/home/reader/Books`. Substitute your actual values. Use a new empty directory for the first library. An existing collection of EPUBs is not a Doxa library.

From a trusted server terminal as the library account, check the home directory and create the new folder if needed.

```sh
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

If the directory already exists, inspect it before proceeding. Leave existing files in place. Use a different empty folder if needed. For Cloud Librarian choose an absolute path with letters, digits, dots, underscores and hyphens in the folder names.

Ask the server owner for the SSH host fingerprint over a trusted channel. On a typical Linux server the owner can print the public host key fingerprints with this command.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

### Create the Full-access key

1. Tap the cloud icon, then **SSH**. Enter the server address, SSH port, username and **Absolute folder path**. Use the path as seen by the SSH account.
2. Tap **Check server**. Compare the complete displayed fingerprint with the server’s host fingerprint. Stop if it differs.
3. Select **Set up server** → **SSH key** → **Generate and save Full-access key**. Confirm with Android’s secure screen lock or strong biometrics.
4. Under **Full-access key**, tap **Copy public key line**. [Install that line on the server](#install-a-public-line). Generating the key on the phone does not give it access yet.
5. Leave **Use saved Full-access key** checked. Tap **Connect** or **Trust and connect**. If the dialog closed, go through **Manage access** → **SSH setup and Cloud Librarian**.
6. Check the account and folder before approving creation. Review **Install Cloud Librarian** if offered. For a server restricted to SFTP, follow [SFTP only](#sftp-only).
7. In **Manage access**, tap **Generate device key**. Under **Device key**, copy and [install the new public line](#install-a-public-line). This is a second line. Tap **Verify device access**. Check that the library opens and refreshes.

Doxa closes the privileged setup connection before ordinary transfers begin. You can use **Lock full access** to end an active setup session. If you only want everyday access on this phone, first verify that the device key works and that you have another administrator login. Then revoke the Full-access line on the server and choose **Forget Full-access key** on the phone.

**Already have a setup login?** You can instead use **Password** or **SSH key** → **Choose private key** with an existing RSA or P-256 private key. Enter its passphrase if needed. Saving the import requires **Save this Full-access key in Android Keystore**. Keep the original file safe. Doxa does not save the passphrase. Continue with the device-key step even if your setup login worked.

## Install a public line

The server owner does this once per key. Exchange only the **public** line through a trusted channel. Before installing the line, compare its SHA-256 fingerprint with the value displayed by Doxa. For example, save only that line in a temporary text file such as `phone.pub` and run `ssh-keygen -E sha256 -lf phone.pub`. Check the account, the restrictions and the final key label before authorizing access.

| Label at the end | Check the start of the line |
| --- | --- |
| `doxa-full-…` | `restrict` with no forced command. Only approve this for administration. |
| `doxa-device-…` with Cloud Librarian | `restrict,command="…/doxa-remote --root …"` with the expected executable and library paths |
| `doxa-device-…` with SFTP only | `restrict,command="internal-sftp"` on a server-confined account |

For a typical OpenSSH account using the default file, run these commands **as the library account**. If the server manages keys centrally, use its normal key management tool instead.

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

Append the entire copied line on its own line in the editor, preserving the existing entries. Keep the quotes, command, restrictions and label intact. Save and exit. With nano use Ctrl+O, Enter, then Ctrl+X. Check the installed fingerprints with `ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"`. Never paste a key line into a shell prompt.

OpenSSH’s [authorized_keys format](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) explains the restrictions. The [ssh-keygen manual](https://man.openbsd.org/ssh-keygen.1) covers fingerprint checks.

## Another phone

On the first phone, open **Manage access** and look at the working **Device key**. The command in its public line gives you the exact installed executable path before ` --root ` and the library directory after it. The executable path includes a version directory. Use the full absolute path ending in `/doxa-remote`. Leave out the quotes, the `--root` argument and everything after it. Do not copy the first phone’s key to the new phone.

Get the library ID from the server’s `library.json`. For example, as the library account, run the following read-only command with your library path.

```sh
python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["libraryId"])' "$HOME/Books/library.json"
```

1. On the new phone, choose **SSH**, enter the same connection details and check the host fingerprint.
2. Choose **Link device**. Enter **Library ID** and **Absolute path to doxa-remote**. For plain SFTP tick **SFTP-only account without Cloud Librarian** instead.
3. Tap **Trust and generate device key**. Copy this phone’s new **Device key** line. Have the server owner [append it](#install-a-public-line) alongside the first phone’s line.
4. Tap **Verify device access**. Confirm that the expected books appear. If Doxa offers to create a new library, cancel and recheck the account, folder and ID.

## SFTP only

Select **Continue with SFTP** during setup if Cloud Librarian is unavailable or you decline installation. On another phone, select **SFTP-only account without Cloud Librarian** when linking. Acknowledge the single-writer warning and use only one writing device at a time.

The server must confine file access to the intended library and keep SSH authorization files outside the writable area. The forced SFTP command alone does not enforce folder boundaries. Ask the server owner to install the line and supply the library ID if you have file access only.

## Troubleshooting

- **Check server is disabled.** Fill in all connection fields. The port must be 1–65535. The folder must start with `/` and cannot be the root directory itself.
- **Authorization expired or cancelled.** Open SSH setup again and authenticate. Full access lasts at most 15 minutes and expires after more than 90 seconds in the background.
- **Device key missing or rejected.** Check the server account and installed line first. If the key was lost, remove the old line on the server. Use **Forget device key** and **Generate device key** in **Manage access**. Install the replacement line and verify again. Keep the connection profile.
- **Lost phone.** Remove every line for that phone, including any Full-access line, and close its active SSH sessions. Review the account if the phone had administrator access. Removing a server line alone does not terminate existing sessions.
- **Forgetting a key is permanent on the phone.** It does not remove the server entry. A generated private key cannot be exported to another phone.

[Back to Cloud Library](cloud-library.md)
