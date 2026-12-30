# Linode on Akamai Cloud

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a fresh Ubuntu VM with OpenSSH and the nano text editor. You need administrator access for setup and a phone that can reach the VM over SSH. Cloud Librarian needs both SFTP for files and a shell for commands. Keep a way to sign in without your phone or SSH.

[Add your administrator public key](https://techdocs.akamai.com/cloud-computing/docs/manage-ssh-keys) to Cloud Manager and select it during deployment. It goes to `root` on a standard Linode. Keep its private half on your computer. For a new host, also follow [Akamai’s setup guide](https://techdocs.akamai.com/cloud-computing/docs/set-up-and-secure-a-compute-instance) for a separate administrator.

## 2. Open a terminal

Select the Linode in Cloud Manager and use [Launch LISH Console](https://techdocs.akamai.com/cloud-computing/docs/access-your-system-console-using-lish). Test this route independently of SSH. Weblish needs a root password set, even on a keys-only deployment. Follow Akamai’s linked password instructions if needed. Sign in as `root` or an administrator. As `root`, omit `sudo` in section 3 and use `su - reader` to switch accounts.

## 3. Create the library account and folder

From the administrator terminal, [create the Ubuntu account](https://ubuntu.com/server/docs/how-to/security/user-management/). Choose a unique password when prompted. Leave `reader` out of the administrator group.

```sh
sudo adduser reader
```

If creation fails or the account exists, stop. Otherwise switch accounts with `sudo -iu reader`. Check that `id -un` prints `reader`, then create the empty folder with `mkdir -m 700 "$HOME/Books"`. Leave the terminal open.

## 4. Connect from the phone

In the Linode’s [Network tab](https://techdocs.akamai.com/cloud-computing/docs/managing-ip-addresses-on-a-compute-instance), choose an IP reachable over your VPN if possible, otherwise the public IP. Attach a [Cloud Firewall](https://techdocs.akamai.com/cloud-computing/docs/getting-started-with-cloud-firewalls) with a default inbound drop policy. [Allow TCP 22](https://techdocs.akamai.com/cloud-computing/docs/manage-firewall-rules) only from your VPN or trusted networks. Use the phone network’s public IPv4 address with `/32` for a single address. Preserve admin access and check IPv6 rules too.

Enter the address in **Cloud Library → Set up with SSH**. Use port `22` unless you changed it, username `reader` and folder `/home/reader/Books`.

## 5. Check the server fingerprint

Run this in the trusted Lish console before your first SSH connection. If pasting a public key in section 6 is difficult there, use a terminal on your computer with `ssh ADMIN@HOST`, substituting your admin username and server address. Check the prompt against this list and switch back to `reader` as in section 3.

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

[Deleting a key in Cloud Manager](https://techdocs.akamai.com/cloud-computing/docs/manage-ssh-keys) leaves existing Linodes unchanged. Change access on the server itself. Check [cloud-config](https://techdocs.akamai.com/cloud-computing/docs/using-cloud-config-files-to-configure-a-server) and deployment scripts before rebuilding. Keep `reader` locally managed and back up its key file. Replacing it from a template would erase Doxa’s section.

## 9. Sources

Checked 2026-12-29. [Akamai SSH keys](https://techdocs.akamai.com/cloud-computing/docs/manage-ssh-keys) · [Secure a Linode](https://techdocs.akamai.com/cloud-computing/docs/set-up-and-secure-a-compute-instance) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)
