# Hetzner Cloud

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

A Cloud Server running Ubuntu with a public IP or a private network reachable through your VPN. At creation, add or select your **public** SSH key. Keep the matching private file on your computer. The initial login for Hetzner’s standard Ubuntu image is `root`.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../guides/ssh-management.md#sftp-only).

### Open a terminal

Open the server’s VNC console in Hetzner Console. It needs a local login password. For a key-only installation, Hetzner documents a root password reset in its [console instructions](https://docs.hetzner.com/cloud/servers/getting-started/vnc-console/). Test console access before depending on it. For routine administration you can use `ssh root@SERVER_IP` from your computer after checking the host fingerprint through the console. Keep this administrator login separate from Doxa.

### Create the library account and folder

Restrict [network access](#network-access) before starting SSH. In the root terminal, run these commands on the server. Skip completed steps. If `reader` exists, check who uses it before continuing. Give `reader` a unique password when prompted. Leave the account out of the sudo group.

```sh
apt update
apt install openssh-server nano
adduser reader
su - reader
```

Run the commands one at a time. Stop unless `id -un` prints `reader`. Only create the folder for a new library. If it exists, check its contents before continuing.

```sh
id -un
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

Use the printed home directory followed by `/Books` in Doxa, usually `/home/reader/Books`. Keep this terminal open.

### Network access

Find the server’s IP in Hetzner Console. With a Cloud Firewall attached, allow inbound TCP on port 22 from the phone’s VPN or trusted public network and preserve your administrator’s route. Check the firewall actually applies to this server and review any broader IPv4 and IPv6 rules. A home address like `192.168.1.20` is private and will not be the source address on the public internet.

### Who manages the keys

Hetzner Console can select the server key during creation. Adding a key to the project later does not install it on this server. Check any cloud-init or provisioning scripts you supplied. If a job rewrites `reader`’s file, it can erase the Doxa section. Leave invitations off until you control that file.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Make a setup key pair](../guides/ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

Pause other key edits. Use the `reader` shell from [Create the library account and folder](#create-the-library-account-and-folder). To return to it from the administrator terminal, run `su - reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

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

Checked 2026-12-29. [Server creation and SSH keys](https://docs.hetzner.com/cloud/servers/getting-started/creating-a-server/) · [Connecting](https://docs.hetzner.com/cloud/servers/getting-started/connecting-to-the-server/) · [Cloud Firewalls](https://docs.hetzner.com/cloud/firewalls/faq/) · [VNC console](https://docs.hetzner.com/cloud/servers/getting-started/vnc-console/)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
