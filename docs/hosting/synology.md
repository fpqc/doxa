# Doxa on Synology DSM 7

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

[DSM limits SSH shell logins](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/system_terminal?version=7) to local administrators. Keep the NAS administrator key off the phone.

**Just want file storage?** DSM has a separate [SFTP service](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/file_ftp_sftp?version=7). If the administrator can provide a regular account confined to a writable library folder, its SFTP path and an independently verified server fingerprint, use [personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead). DSM’s guide does not establish those conditions for all models. Otherwise follow the VM steps below.

For Cloud Librarian, use an Ubuntu Server virtual machine (VM) on a supported model. The VM needs a persistent disk, SSH command access and SFTP. If your NAS cannot run a VM, use [another Linux host](linux.md). Run all commands below **inside Ubuntu**.

### Open a terminal

In [Virtual Machine Manager](https://kb.synology.com/en-ca/DSM/help/Virtualization/virtual_machine), create a Linux VM using the Ubuntu Server installation image. Start the VM and choose **Connect** to open its web console.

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

Attach the VM to an [external virtual switch](https://kb.synology.com/en-us/DSM/help/Virtualization/network?version=7) on the home network. A private switch only connects guests on that host.

Run `ip -br -4 address` in Ubuntu. Enter the VM’s home network address in Doxa, omitting the slash and following digits. Skip `127.0.0.1`. Use port `22` for a fresh OpenSSH installation. If needed, [allow that TCP port](https://ubuntu.com/server/docs/how-to/security/firewalls/) only from your trusted home network or VPN. Keep router port forwarding off.

### Who manages the keys

The keys live on the guest disk. Leave DSM administrator keys alone. Synology’s RSA instructions cover privileged DSM logins. Persistence of a Doxa-managed section on DSM itself is unverified. Avoid replacing the guest’s key file during restores, which could undo invitations or revocations.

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

[DSM terminal access](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/system_terminal?version=7) · [DSM SSH key pairs](https://kb.synology.com/en-us/DSM/tutorial/How_to_log_in_to_DSM_with_key_pairs_as_admin_or_root_permission_via_SSH_on_computers) · [DSM SFTP](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/file_ftp_sftp?version=7)

[Ubuntu users](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key fingerprints](https://man.openbsd.org/ssh-keygen.1)
