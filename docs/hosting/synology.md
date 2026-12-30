# Doxa on Synology DSM 7

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

[DSM limits SSH shell logins](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/system_terminal?version=7) to local administrators. Keep the NAS administrator key off the phone.

**Just want file storage?** DSM has a separate [SFTP service](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/file_ftp_sftp?version=7). If the administrator can provide a regular account confined to a writable library folder, its SFTP path and an independently verified server fingerprint, use [personal SFTP](../ssh-access.md#use-personal-sftp-instead). DSM’s guide does not establish those conditions for all models. Otherwise follow the VM steps below.

For Cloud Librarian, use an Ubuntu Server virtual machine (VM) on a supported model. The VM needs a persistent disk, SSH command access and SFTP. If your NAS cannot run a VM, use [another Linux host](linux.md). Run all commands below **inside Ubuntu**.

## 2. Open a terminal

In [Virtual Machine Manager](https://kb.synology.com/en-ca/DSM/help/Virtualization/virtual_machine), create a Linux VM using the Ubuntu Server installation image. Start the VM and choose **Connect** to open its web console.

Install [Ubuntu Server](https://ubuntu.com/server/docs/tutorial/basic-installation/) and sign in with the administrator account you created during installation. Keep this console available for recovery even if the phone is lost or SSH stops working. [Local VM walkthrough](local-vm.md)

## 3. Create the library account and folder

On a fresh guest run each command separately. Give `reader` a unique password when prompted. Leave it out of administrator groups.

```sh
sudo apt install openssh-server nano
sudo adduser reader
sudo -iu reader
id -un
```

Once you see `reader`, run `mkdir -m 700 "$HOME/Books"`. Stay signed in as `reader`. The path in Doxa is `/home/reader/Books`.

## 4. Connect from the phone

Attach the VM to an [external virtual switch](https://kb.synology.com/en-us/DSM/help/Virtualization/network?version=7) on the home network. A private switch only connects guests on that host.

Run `ip -br -4 address` in Ubuntu. Enter the VM’s home network address in Doxa, omitting the slash and following digits. Skip `127.0.0.1`. Use port `22` for a fresh OpenSSH installation. If needed, [allow that TCP port](https://ubuntu.com/server/docs/how-to/security/firewalls/) only from your trusted home network or VPN. Keep router port forwarding off.

## 5. Check the server fingerprint

Use the trusted VM console to list Ubuntu’s public host keys.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

In Doxa choose **Set up with SSH**, enter the VM details and username `reader`, then tap **Check server**. Stop unless the complete fingerprint matches one of the results.

## 6. Authorize the phone

**Automatic setup.** Use [a setup credential](../ssh-server.md#2-choose-a-setup-credential) for `reader`. If SSH already accepts its password, [let Doxa install both keys](../ssh-access.md#set-up-cloud-librarian) and skip the editor below. If you choose a setup key file, install only the public line from `doxa-setup.pub` below. The private file goes only to the phone.

**Manual setup.** Follow [manual enrollment](../ssh-management.md#manual-setup). Install the Owner public line first. Repeat for the reading line when Doxa offers it. Preserve every option on each line.

Before installing a line, [verify the public key](../ssh-management.md#install-a-public-line). Pause other key changes. As `reader`, run these commands on the fresh guest.

```sh
umask 077
mkdir -p "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 700 "$HOME/.ssh"
chmod 600 "$HOME/.ssh/authorized_keys"
ls -ld "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns both paths. Expect `drwx------` for the directory and `-rw-------` for the file. Stop on a mismatch. Run `nano "$HOME/.ssh/authorized_keys"`. Append the complete public line on its own line after existing entries. Save with Ctrl+O, Enter, then Ctrl+X.

## 7. Verify the key

```sh
ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"
```

Match each phone key against its fingerprint in Doxa. For a setup key compare with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer, then [finish enrollment](../ssh-access.md#set-up-cloud-librarian). Verify the login before [retiring a setup credential](../ssh-server.md#after-verification).

## 8. Who manages the keys

The keys live on the guest disk. Leave DSM administrator keys alone. Synology’s RSA instructions cover privileged DSM logins. Persistence of a Doxa-managed section on DSM itself is unverified. Avoid replacing the guest’s key file during restores, which could undo invitations or revocations.

## 9. Sources

Checked 2026-12-29 against documentation. No hardware test.

[DSM terminal access](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/system_terminal?version=7) · [DSM SSH key pairs](https://kb.synology.com/en-us/DSM/tutorial/How_to_log_in_to_DSM_with_key_pairs_as_admin_or_root_permission_via_SSH_on_computers) · [DSM SFTP](https://kb.synology.com/en-us/DSM/help/DSM/AdminCenter/file_ftp_sftp?version=7)

[Ubuntu users](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key fingerprints](https://man.openbsd.org/ssh-keygen.1)
