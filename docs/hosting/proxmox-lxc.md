# Proxmox VE or a standalone LXC container

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

A running, unprivileged Ubuntu system container with a persistent home directory and a network interface reachable from the phone. Use a separate guest for the library. In Proxmox, the SSH public key supplied during container creation is for the container’s root account. Keep that account for administration.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../guides/ssh-management.md#sftp-only).

### Open a terminal

On the Proxmox host, use its local console. At the host terminal, run `pct list` to find the container ID, then `pct enter 101` using your actual ID. With standalone LXC, run `sudo lxc-attach -n books` on the host, replacing `books` with the running container’s name. Check `hostname` and `id -un` inside. Continue only in the correct guest as root. Keep access to the host console for recovery.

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

Use the container’s own address from `hostname -I`. On Proxmox, attach the container interface to your trusted LAN bridge and use DHCP or an assigned address. Confirm the bridge with the host administrator before selecting it. A standalone LXC bridge may be private to the host. If so, arrange a private VPN route or a LAN bridge before continuing.

Limit TCP 22 to the phone’s LAN or VPN at the host and guest firewalls. The Proxmox management port and the host’s SSH port lead to the wrong service. No router forwarding is needed on a LAN.

### Who manages the keys

The Proxmox creation key goes to root. Check that template scripts and host automation leave `/home/reader/.ssh/authorized_keys` alone. A regenerated file can discard Doxa’s managed section. Edit as `reader` inside the container to preserve the guest’s user mapping. Check keys again after restoring a container backup.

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

In the container shell opened through the host, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the container IP, the SSH port (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29. [Proxmox container setup, keys and network](https://github.com/proxmox/pve-docs/blob/master/pct.adoc) · [Proxmox pct commands](https://github.com/proxmox/pve-docs/blob/master/generated/pct.1-synopsis.adoc) · [LXC attach](https://linuxcontainers.org/lxc/manpages/man1/lxc-attach.1.html)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
