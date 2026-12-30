# Oracle Cloud Infrastructure Compute

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a fresh Ubuntu VM with OpenSSH and the nano text editor. You need administrator access for setup and a phone that can reach the VM over SSH. Cloud Librarian needs both SFTP for files and a shell for commands. Keep a way to sign in without your phone or SSH.

When [creating an instance](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/launchinginstance.htm), paste your public key, upload its `.pub` file, or let Oracle generate a pair and save the private key securely. On Oracle’s Ubuntu image the initial user is `ubuntu`. Keep that login for administration.

## 2. Open a terminal

After limiting access as in section 4, [connect from your computer](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/connect-to-linux-instance.htm) with `ssh -i KEY ubuntu@HOST`. Replace `KEY` with the private key path and `HOST` with the instance address. Check the fingerprint as in section 5 before accepting. Also test a [serial console connection through Cloud Shell](https://docs.oracle.com/en-us/iaas/Content/Compute/References/serialconsole.htm) for recovery. The console connection itself does not sign you in to Ubuntu.

## 3. Create the library account and folder

From the administrator terminal, [create the Ubuntu account](https://ubuntu.com/server/docs/how-to/security/user-management/). Choose a unique password when prompted. Leave `reader` out of the administrator group.

```sh
sudo adduser reader
```

If creation fails or the account exists, stop. Otherwise switch accounts with `sudo -iu reader`. Check that `id -un` prints `reader`, then create the empty folder with `mkdir -m 700 "$HOME/Books"`. Leave the terminal open.

## 4. Connect from the phone

Find the assigned address on the instance details page. Use the private IP over a VPN if possible. For a public IP, review both [subnet security lists](https://docs.oracle.com/en-us/iaas/Content/Network/Concepts/securitylists.htm) and network security groups. [Restrict inbound SSH](https://docs.oracle.com/en-us/iaas/Content/Security/Reference/configuration_tasks.htm) on TCP 22 to your VPN or phone network’s public address (`/32` for one IPv4 address). Preserve admin access. A broad default allowance can still admit traffic even with a narrower rule in another list.

Enter the address in **Cloud Library → Set up with SSH**. Use port `22` unless you changed it, username `reader` and folder `/home/reader/Books`.

## 5. Check the server fingerprint

Use the trusted serial console or, if already enabled and authorized, [Compute Instance Run Command](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/runningcommands.htm) on the Ubuntu instance. Use the VM’s host fingerprints. The serial console service has a separate identity.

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

Oracle documents [local keys for additional users](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/addingusers.htm). Keep the library account out of [cloud-init user data](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/gettingmetadata.htm) and any configuration job that replaces its key file. Back the file up before rebuilding. Recreating the instance with the original launch key alone will lose Doxa’s section.

## 9. Sources

Checked 2026-12-29. [Oracle Linux instance key pairs](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/managingkeypairs.htm) · [Add a user](https://docs.oracle.com/en-us/iaas/Content/Compute/Tasks/addingusers.htm) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)
