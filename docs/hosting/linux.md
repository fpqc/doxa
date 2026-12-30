# Another Linux account

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

An existing Linux host and permission to use a dedicated account. This example uses Ubuntu with OpenSSH. On a different distribution, have the administrator install the equivalent SSH server, SFTP subsystem, OpenSSH client utilities and a text editor. Cloud Librarian must be able to run from the account’s home directory.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../guides/ssh-management.md#sftp-only).

### Open a terminal

Open the computer’s local terminal or your host’s recovery console. Check that you can administer the machine from there. For a rented account, ask the administrator which username, home directory, SSH port and recovery route apply. If another person controls the shell account, that person can also access your library.

### Create the library account and folder

Restrict [network access](#network-access) before starting SSH. If the host already supplied a regular login, use that account in place of `reader`. Sign in at its terminal and skip the administrator commands. Otherwise an Ubuntu administrator can create the account as follows. Set a local password when prompted. Leave the account out of the sudo group.

```sh
sudo apt update
sudo apt install openssh-server nano
sudo adduser reader
sudo -iu reader
```

Run the commands one at a time. Stop unless `id -un` prints `reader`. Only create the folder for a new library. If it exists, check its contents before continuing.

```sh
id -un
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

Use the printed home directory followed by `/Books` in Doxa, usually `/home/reader/Books`. Keep this terminal open.

### Network access

Ask for the private hostname or IP reachable from the phone and the SSH port. On a LAN, compare `hostname -I` on the server with the address in the router’s device list. Use the server’s configured port, usually `22`. With forwarding, use the externally assigned port. A login portal in a browser is a separate service.

Use a trusted LAN or VPN. Ask the administrator to allow TCP on the SSH port only from that network. If your account is limited to SFTP, check its folder restrictions before [using personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead).

### Who manages the keys

Ask the administrator to confirm which key file OpenSSH reads and whether a directory service, cloud-init or a hosting panel replaces that file. A customized `AuthorizedKeysFile` or centralized key lookup may prevent Cloud Librarian from managing keys. Do not enable QR invitations if any job can overwrite Doxa’s managed section. Keep access to the host independent of Doxa.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Make a setup key pair](../guides/ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

Pause other key edits. Use the `reader` shell from [Create the library account and folder](#create-the-library-account-and-folder). To return to it from the administrator terminal, run `sudo -iu reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

```sh
id -un
ls -ld "$HOME" "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
```

Missing SSH files are normal on first use. In the confirmed `reader` shell, prepare the file and open the editor.

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

Append the whole public line on a new line **in the editor**, outside any Doxa section. Preserve existing entries. Save with Ctrl+O, Enter, then Ctrl+X.

```sh
ls -ld "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns both entries. Expect `drwx------` and `-rw-------`. Stop on any mismatch.

</details>

## 2. Connect in Doxa

In the trusted server console, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the server address, the SSH port (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29. [OpenSSH key lookup and ports](https://man.openbsd.org/sshd_config) · [Ubuntu firewalls](https://ubuntu.com/os/docs/latest/how-to/security/firewalls/) · [Cloud-init modules](https://docs.cloud-init.io/en/latest/reference/modules.html)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
