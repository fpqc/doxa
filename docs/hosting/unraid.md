# Doxa on Unraid

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

[Unraid share users](https://docs.unraid.net/unraid-os/system-administration/secure-your-server/user-management/) cannot use SSH. The host’s SSH key grants root access. Keep that key off the phone. For [personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead), use a separate confined service. A share login for SMB or FTP will not work.

For Cloud Librarian, use an Ubuntu Server virtual machine (VM) on a supported model. The VM needs a persistent disk, SSH command access and SFTP. If your NAS cannot run a VM, use [another Linux host](linux.md). Run all commands below **inside Ubuntu**.

### Open a terminal

In the [Unraid VM manager](https://docs.unraid.net/unraid-os/using-unraid-to/create-virtual-machines/vm-setup/), choose **Add VM**. Use the Ubuntu Server installation image from the `isos` share, a virtual disk and a password-protected VNC display. Start the VM and open its VNC console from the web interface.

Install [Ubuntu Server](https://ubuntu.com/server/docs/tutorial/basic-installation/) and sign in with the administrator account you created during installation. Keep this console available for recovery even if the phone is lost or SSH stops working. [Local VM walkthrough](local-vm.md)

### Create the library account and folder

On a fresh guest run each command separately. Give `reader` a unique password when prompted. Leave it out of administrator groups.

```sh
sudo apt install openssh-server nano
sudo adduser reader
sudo -iu reader
id -un
```

Once you see `reader`, run `mkdir -m 700 "$HOME/Books"`. Stay signed in as `reader`. The path in Doxa is `/home/reader/Books`.

### Network access

Use the [public bridge](https://docs.unraid.net/unraid-os/using-unraid-to/create-virtual-machines/overview-and-system-prep/) on your trusted LAN (usually `br0`). This lets the VM have its own LAN address. The private `virbr0` network normally prevents the phone reaching it.

Run `ip -br -4 address` in Ubuntu. Enter the VM’s home network address in Doxa, omitting the slash and following digits. Skip `127.0.0.1`. Use port `22` for a fresh OpenSSH installation. If needed, [allow that TCP port](https://ubuntu.com/server/docs/how-to/security/firewalls/) only from your trusted home network or VPN. Keep router port forwarding off.

### Who manages the keys

Unraid manages root SSH keys separately from guest accounts. Keep the library and key file on the VM’s persistent disk. Never paste Doxa’s public lines into Unraid’s root settings. If you restore an older guest image, check key access and revocations before reconnecting the VM.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Make a setup key pair](../guides/ssh-server.md#add-your-own-public-key). Use the public line from `doxa-setup.pub` below. Transfer the private file securely to the phone.

Pause other key changes. As `reader`, run these commands on the fresh guest.

```sh
umask 077
mkdir -p "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 700 "$HOME/.ssh"
chmod 600 "$HOME/.ssh/authorized_keys"
ls -ld "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns both paths. Expect `drwx------` for the directory and `-rw-------` for the file. Stop on a mismatch. Run `nano "$HOME/.ssh/authorized_keys"`. Append the complete public line on its own line after existing entries. Save with Ctrl+O, Enter, then Ctrl+X.



</details>

## 2. Connect in Doxa

Use the trusted VM console to list Ubuntu’s public host keys.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

In Doxa choose **Set up with SSH**, enter the VM details and username `reader`, then tap **Check server**. Stop unless the complete fingerprint matches one of the results.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29 against documentation. No hardware test.

[Unraid user management](https://docs.unraid.net/unraid-os/system-administration/secure-your-server/user-management/) · [Unraid SSH keys](https://docs.unraid.net/unraid-os/system-administration/advanced-tools/command-line-interface/) · [Unraid VM setup](https://docs.unraid.net/unraid-os/using-unraid-to/create-virtual-machines/vm-setup/)

[Ubuntu users](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key fingerprints](https://man.openbsd.org/ssh-keygen.1)
