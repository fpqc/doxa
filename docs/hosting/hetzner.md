# Hetzner Cloud

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

A Cloud Server running Ubuntu with a public IP or a private network reachable through your VPN. At creation, add or select your **public** SSH key. Keep the matching private file on your computer. The initial login for Hetzner’s standard Ubuntu image is `root`.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../ssh-management.md#sftp-only).

## 2. Open a terminal

Open the server’s VNC console in Hetzner Console. It needs a local login password. For a key-only installation, Hetzner documents a root password reset in its [console instructions](https://docs.hetzner.com/cloud/servers/getting-started/vnc-console/). Test console access before depending on it. For routine administration you can use `ssh root@SERVER_IP` from your computer after checking the host fingerprint through the console. Keep this administrator login separate from Doxa.

## 3. Create the library account and folder

Check the network limits in step 4 before starting SSH. In the root terminal, run these commands on the server. Skip completed steps. If `reader` exists, check who uses it before continuing. Give `reader` a unique password when prompted. Leave the account out of the sudo group.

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

## 4. Connect from the phone

Find the server’s IP in Hetzner Console. With a Cloud Firewall attached, allow inbound TCP on port 22 from the phone’s VPN or trusted public network and preserve your administrator’s route. Check the firewall actually applies to this server and review any broader IPv4 and IPv6 rules. A home address like `192.168.1.20` is private and will not be the source address on the public internet.

## 5. Check the server fingerprint

In the trusted server console, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the server address, the port from step 4 (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

## 6. Authorize the phone

**Automatic setup.** If `reader` already accepts an [SSH key file or password](../ssh-server.md#2-choose-a-setup-credential), use it once and [let Doxa install the phone’s keys](../ssh-access.md#set-up-cloud-librarian). Skip the manual steps. Hetzner’s launch key belongs to the initial account. For key setup, [add a separate setup public key](../ssh-server.md#add-your-own-public-key) to `reader` first.

If you need a first login, [make a setup key pair](../ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

**Manual setup.** To skip the setup credential, [generate the Owner key](../ssh-management.md#create-the-owner-key) and [verify its exported public line](../ssh-management.md#install-a-public-line) before adding it. A fully manual setup needs a second line for the reading key.

Pause other key edits. Use the `reader` shell from step 3. To return to it from the administrator terminal, run `su - reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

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

Append the whole public line on a new line **in the editor**, outside any Doxa section. Preserve existing entries and all options such as `restrict`. Save with Ctrl+O, Enter, then Ctrl+X.

## 7. Verify the key

```sh
ls -ld "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns both entries. Expect `drwx------` and `-rw-------`. Stop on any mismatch.

- **Setup key** — Compare with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. [Finish automatic setup](../ssh-access.md#set-up-cloud-librarian), then [retire the setup credential](../ssh-server.md#after-verification).
- **Phone key** — Compare with **Owner key** on the phone. [Connect and verify the reading key](../ssh-management.md#install-the-reading-key). If Doxa asks for the second public line, repeat the manual steps with that exact line, including its command, and compare against **Reading key**. Verify access before closing the console.

## 8. Who manages the keys

Hetzner Console can select the server key during creation. Adding a key to the project later does not install it on this server. Check any cloud-init or provisioning scripts you supplied. If a job rewrites `reader`’s file, it can erase the Doxa section. Leave invitations off until you control that file.

## 9. Sources

Checked 2026-12-29. [Server creation and SSH keys](https://docs.hetzner.com/cloud/servers/getting-started/creating-a-server/) · [Connecting](https://docs.hetzner.com/cloud/servers/getting-started/connecting-to-the-server/) · [Cloud Firewalls](https://docs.hetzner.com/cloud/firewalls/faq/) · [VNC console](https://docs.hetzner.com/cloud/servers/getting-started/vnc-console/)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
