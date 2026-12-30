# Ubuntu in systemd-nspawn

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a Linux host with `machinectl`, an administrator terminal independent of SSH and a **persistent Ubuntu container** booting systemd. The example uses an existing, stopped container named `doxa` and a wired LAN bridge named `br0`. The container needs a normal shell, SSH, SFTP and its own address on a trusted network reachable from your phone.

If you need an image first, see [systemd’s Ubuntu example](https://www.freedesktop.org/software/systemd/man/latest/machinectl.html) and [OS directory setup](https://www.freedesktop.org/software/systemd/man/latest/systemd-nspawn.html). Use a fresh writable image with unique host keys. Ephemeral containers discard changes.

## 2. Open a terminal

On the **host**, run `sudo machinectl list-images` and `ip link show br0`. Substitute your actual machine and bridge names throughout. If you lack a LAN bridge, [configure one locally](https://netplan.readthedocs.io/en/stable/examples/) first or use the [home Linux guide](home-linux.md). Changing the host network remotely can cut off your session.

For a new container without a network configuration, open its [persistent settings](https://www.freedesktop.org/software/systemd/man/latest/systemd.nspawn.html) on the host.

```sh
sudo mkdir -p /etc/systemd/nspawn
sudo nano /etc/systemd/nspawn/doxa.nspawn
```

Add the following in the editor. Preserve any existing settings. If the container already has a reachable address, leave its network alone.

```ini
[Network]
Bridge=br0
```

Save with Ctrl+O, Enter and Ctrl+X. Start the machine and enter its shell.

```sh
sudo machinectl start doxa
sudo machinectl shell root@doxa /bin/bash
```

## 3. Create the library account and folder

Inside the **container**, run [`systemd-detect-virt --container`](https://www.freedesktop.org/software/systemd/man/latest/systemd-detect-virt.html) and confirm `systemd-nspawn`. Restrict inbound SSH to your trusted LAN or VPN at the network firewall before installing SSH. Run these commands individually for a new account, stopping at any error.

```sh
apt update
apt install openssh-server nano iproute2
adduser reader
install -d -m 700 -o reader -g reader /home/reader/Books
```

Follow the prompts for a unique local password. Leave `reader` out of the sudo group. Keep `Books` empty. Use an SSH key for setup.

## 4. Connect from the phone

In the container run `ip -4 address show host0`. Use the address after `inet`, without the slash or anything following it. For a bridged container this is the **container’s** LAN address. If it has no address, check the bridge and guest DHCP configuration before continuing. The network must let the phone reach that address. Keep the internet router closed.

Run `ss -ltn` and look for port `22` listening beyond localhost. Ubuntu may [start SSH on demand](https://discourse.ubuntu.com/t/sshd-now-uses-socket-based-activation-ubuntu-22-10-and-later/30189). If nothing listens, check `systemctl status ssh.socket ssh.service` and the [Ubuntu OpenSSH instructions](https://ubuntu.com/server/docs/service-openssh/).

## 5. Check the server fingerprint

In the same container shell, display the public host key fingerprints, then return to the host.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
exit
```

In Doxa, open **Cloud Library → Set up with SSH**. Use the host and port from step 4, username `reader` and folder `/home/reader/Books`. Tap **Check server**. Stop unless its full SHA-256 fingerprint matches one listed above.

## 6. Authorize the phone

**Automatic setup** — [Make a setup key pair](../ssh-server.md#add-your-own-public-key) on your computer. Send the private file securely to the phone. Use the public line from `doxa-setup.pub` below.

**Manual setup** — [Generate the Owner key on the phone](../ssh-management.md#create-the-owner-key). Check the exported public file against the phone and copy its entire line, including `restrict`. A fully manual install requires a second public line later.

Pause other key changes. From the host terminal, open the library account’s shell. Run the second command inside it.

```sh
sudo machinectl shell reader@doxa /bin/bash
cd /home/reader
```

Inside the container, check that the first two commands print `reader` and `/home/reader`. On a fresh account continue with the remaining commands. If you find existing files, [check ownership first](../ssh-server.md#enable-qr-invitations-on-the-server).

```sh
id -un
pwd
mkdir -p .ssh
chmod 700 .ssh
touch .ssh/authorized_keys
chmod 600 .ssh/authorized_keys
nano .ssh/authorized_keys
```

In the editor append one complete public line at the end, outside any Doxa section. Preserve all existing lines. Press Ctrl+O, Enter and Ctrl+X.

## 7. Verify the key

In the same container shell run the following.

```sh
stat -c '%U %a %n' .ssh .ssh/authorized_keys
ssh-keygen -E sha256 -lf .ssh/authorized_keys
```

Both entries must belong to `reader`, with directory mode `700` and file mode `600`. Stop on any mismatch.

- **Automatic** — Compare the login fingerprint with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. [Complete setup](../ssh-access.md#check-the-server) using the private file. Doxa installs and verifies the phone’s two public lines.
- **Manual** — Compare with **Owner key** on the phone. [Continue with the reading key](../ssh-management.md#install-the-reading-key). If Doxa asks for a second public line, append that line with its full command in the same file. Compare its fingerprint with **Reading key** and verify access. Keep both lines.

Type `exit` to return to the host after successful verification.

## 8. Who manages the keys

The Ubuntu guest uses its own `/home/reader/.ssh/authorized_keys`. Check for bind mounts, cloud-init or startup jobs that replace that file. A replacement can lose Doxa’s managed section. [Leave invitations off](../ssh-server.md#enable-qr-invitations-on-the-server) if the file has another manager.

On the host, `sudo machinectl enable doxa` starts the container at boot. Keep the writable image and back up the library, home directory and server SSH keys securely. A snapshot restore may bring back revoked keys. Review access before reconnecting.

## 9. Sources

Checked 2026-12-29. [machinectl](https://www.freedesktop.org/software/systemd/man/latest/machinectl.html) · [systemd-nspawn](https://www.freedesktop.org/software/systemd/man/latest/systemd-nspawn.html) · [Persistent container settings](https://www.freedesktop.org/software/systemd/man/latest/systemd.nspawn.html) · [Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprints](https://man.openbsd.org/ssh-keygen.1)
