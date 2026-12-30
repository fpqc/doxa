# Home Linux server or Raspberry Pi

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

A Linux computer that stays on while you read. These commands assume Ubuntu Server or Raspberry Pi OS with a terminal and an administrator account. Keep the phone on the same trusted home network. If you use Windows, follow [Ubuntu on WSL](wsl.md).

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../guides/ssh-management.md#sftp-only).

### Open a terminal

Use the keyboard and display attached to the computer, or an existing trusted console. On Raspberry Pi OS, use `sudo raspi-config` and select the SSH option under the interface settings to enable SSH. For a new headless Pi, Raspberry Pi Imager can also set up public-key sign-in for the first user. Keep that user for administration. Test a local console before relying on the phone.

### Create the library account and folder

Restrict [network access](#network-access) before starting SSH. In the administrator terminal, run these commands on the server. Skip completed steps. If `reader` exists, check who uses it before continuing. Give `reader` a unique password when prompted. Leave the account out of the sudo group.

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

Run `hostname -I` on the Linux machine. Use the LAN address matching the router’s device list, such as `192.168.1.20`. If more than one address appears, ignore internal Docker and VM networks. A DHCP reservation on the router keeps that address stable.

With an active Ubuntu firewall, an administrator can allow the phone’s own address with `sudo ufw allow from 192.168.1.42 to any port 22 proto tcp`. Replace the sample address and check existing rules with `sudo ufw status`. Keep your administrator access. Avoid guest Wi-Fi that isolates devices. Leave router port forwarding off. For travel, use a private VPN.

### Who manages the keys

An ordinary OpenSSH account reads its own `authorized_keys`. Raspberry Pi Imager provisions the initial user. Keep Doxa in the separate `reader` account. Check whether any home-server automation replaces that file before enabling QR invitations. A rewrite can remove the managed section. Back up the home directory before replacing the SD card.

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

Tap **Cloud Library → Set up with SSH**. Enter the Linux computer’s LAN address, the SSH port (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29. [Raspberry Pi SSH and addresses](https://www.raspberrypi.com/documentation/computers/remote-access.html) · [Raspberry Pi Imager](https://www.raspberrypi.com/documentation/computers/imager.html) · [Ubuntu firewall](https://ubuntu.com/os/docs/latest/how-to/security/firewalls/)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
