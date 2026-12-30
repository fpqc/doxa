# Microsoft Azure virtual machines

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a fresh Ubuntu VM with OpenSSH and the nano text editor. You need administrator access for setup and a phone that can reach the VM over SSH. Cloud Librarian needs both SFTP for files and a shell for commands. Keep a way to sign in without your phone or SSH.

For the VM administrator, [upload an existing public key](https://learn.microsoft.com/en-us/azure/virtual-machines/ssh-keys-portal) and select the stored key during VM creation. Or [generate a key pair during creation](https://learn.microsoft.com/en-us/azure/virtual-machines/linux/quick-create-portal?tabs=ubuntu) and save the private `.pem` securely. Keep this login for administration.

## 2. Open a terminal

With [Azure Bastion](https://learn.microsoft.com/en-us/azure/bastion/bastion-connect-vm-ssh) configured, open an SSH session from the portal using the administrator username and key. Alternatively [connect from your computer](https://learn.microsoft.com/en-us/azure/virtual-machines/linux-vm-connect) with `ssh -i KEY ADMIN@HOST`, replacing the private key path, username and VM address. Apply section 4 first and check the fingerprint in section 5. Test [Azure Serial Console](https://learn.microsoft.com/en-us/azure/virtual-machines/troubleshooting/serial-console-linux) independently. A Linux password login is required there.

## 3. Create the library account and folder

From the administrator terminal, [create the Ubuntu account](https://ubuntu.com/server/docs/how-to/security/user-management/). Choose a unique password when prompted. Leave `reader` out of the administrator group.

```sh
sudo adduser reader
```

If creation fails or the account exists, stop. Otherwise switch accounts with `sudo -iu reader`. Check that `id -un` prints `reader`, then create the empty folder with `mkdir -m 700 "$HOME/Books"`. Leave the terminal open.

## 4. Connect from the phone

Bastion access alone gives Doxa no route to the VM. Use the VM’s private IP through a VPN, or the public IP from the VM overview. Check the [network security groups](https://learn.microsoft.com/en-us/azure/virtual-network/manage-network-security-group) on both the network interface and subnet. Allow inbound TCP 22 from the VPN or the phone network’s public IP (`/32` for one IPv4 address). Keep your admin route and remove any broad SSH allowance for this VM.

Enter the address in **Cloud Library → Set up with SSH**. Use port `22` unless you changed it, username `reader` and folder `/home/reader/Books`.

## 5. Check the server fingerprint

Use [Run Command in the Azure portal](https://learn.microsoft.com/en-us/azure/virtual-machines/linux-vm-connect) on the correct VM or its trusted serial console.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Check server**. Stop unless the full SHA256 fingerprint matches one of the results.

## 6. Authorize the phone

Choose one route.

**Automatic setup.** [Make a separate setup credential](../ssh-server.md#add-your-own-public-key). Use the public line from `doxa-setup.pub` in the editor below. Transfer the matching private file to the phone by USB. Keep the administrator key separate.

**Manual setup.** Instead, [generate the phone’s Owner key](../ssh-management.md#create-the-owner-key). Use its complete exported public line, including `restrict`. [Check its fingerprint and options](../ssh-management.md#install-a-public-line) before installing.

Pause other key edits. Back in the `reader` terminal, open the [OpenSSH key file](https://ubuntu.com/server/docs/how-to/security/openssh-server/).

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

Append the chosen public line in the editor on its own line outside any Doxa section. Preserve existing entries. Save with Ctrl+O, Enter, then Ctrl+X.

## 7. Verify the key

```sh
ls -ld "$HOME" "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns all three paths, only the owner can write the home directory, and the last two modes are `drwx------` and `-rw-------`. Stop on any mismatch.

- **Automatic** — Match the installed fingerprint to `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. Choose **SSH key file**, select the private setup file, tap [Set up Owner key](../ssh-access.md#set-up-cloud-librarian) and wait for **Owner key verified** before [retiring the setup credential](../ssh-server.md#after-verification).
- **Manual** — Match the fingerprint to **Owner key** on the phone. [Install the reading key](../ssh-management.md#install-the-reading-key) as the second line if needed. A fully manual setup needs both public lines. Keep the reading key’s command intact and check its fingerprint against **Reading key**.

## 8. Who manages the keys

Azure sets up the administrator at deployment. [Cloud-init](https://learn.microsoft.com/en-us/azure/virtual-machines/linux/cloudinit-add-user) can add other users’ keys. [VMAccess](https://learn.microsoft.com/en-us/azure/virtual-machines/extensions/vmaccess-linux) can append admin keys, so adding a replacement does not revoke an old key. Leave `reader` under local management. Exclude its key file from provisioning scripts and account resets that could replace Doxa’s section. Back it up before reprovisioning.

## 9. Sources

Checked 2026-12-29. [Azure SSH key management](https://learn.microsoft.com/en-us/azure/virtual-machines/ssh-keys-portal) · [Linux VM access](https://learn.microsoft.com/en-us/azure/virtual-machines/linux-vm-connect) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)
