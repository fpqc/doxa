# Doxa on QNAP

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

[QTS 5.2](https://docs.qnap.com/operating-system/qts/5.2.x/en-us/configuring-ssh-connections-928DF42B.html) and [QuTS hero 6](https://docs.qnap.com/operating-system/quts-hero/6.0.x/en-us/configuring-ssh-connections-928DF42B.html) reserve SSH for administrators. QNAP enables SFTP through that SSH service. For [personal SFTP](../ssh-access.md#use-personal-sftp-instead), use a separate confined SFTP service with an ordinary user. FTP and FTPS will not work.

For Cloud Librarian, use an Ubuntu Server virtual machine (VM) on a supported model. The VM needs a persistent disk, SSH command access and SFTP. If your NAS cannot run a VM, use [another Linux host](linux.md). Run all commands below **inside Ubuntu**.

## 2. Open a terminal

In [Virtualization Station](https://www.qnap.com/en/how-to/tutorial/article/how-to-use-virtualization-station), create a Linux VM with the Ubuntu Server installation image and the default virtual display. Open its **Console**.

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

Attach the [virtual network adapter](https://www.qnap.com/en/how-to/tutorial/article/adding-a-virtual-network-interface-controller-nic-in-virtualization-station) to a virtual switch connected to your home network. Leave the NAS SSH service alone.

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

Keep Doxa’s key file inside the guest. QNAP’s SSH access list controls NAS administrators. It cannot provision the guest’s `reader` account. Preservation of a custom Doxa section on QTS itself is unverified. A guest provisioning job that replaces `authorized_keys` can erase that section.

## 9. Sources

Checked 2026-12-29 against documentation. No hardware test.

[QTS SSH access permissions](https://docs.qnap.com/operating-system/qts/5.2.x/en-us/editing-ssh-access-permissions-9E9CFBD6.html) · [QuTS hero SSH and SFTP](https://docs.qnap.com/operating-system/quts-hero/6.0.x/en-us/configuring-ssh-connections-928DF42B.html)

[Ubuntu users](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key fingerprints](https://man.openbsd.org/ssh-keygen.1)
