# Vultr Cloud Compute

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a fresh Ubuntu VM with OpenSSH and the nano text editor. You need administrator access for setup and a phone that can reach the VM over SSH. Cloud Librarian needs both SFTP for files and a shell for commands. Keep a way to sign in without your phone or SSH.

[Generate an administrator key pair](https://docs.vultr.com/support/products/orchestration/ssh-keys/how-do-i-generate-an-ssh-key) on your computer. Upload the public key to Vultr and select it at deployment. With [Limited User Login](https://docs.vultr.com/support/products/orchestration/ssh-keys/how-do-i-use-an-ssh-key-with-a-non-root-user-on-a-vultr-instance) Vultr installs it for the assigned non-root user. Check the actual administrator username and keep the private key separate.

## 2. Open a terminal

On your instance, use [View Console](https://docs.vultr.com/vultr-web-console-faq) and sign in with the Linux username and password. For a standard deployment check the [instance credentials](https://docs.vultr.com/support/products/compute/instances/what-should-i-do-if-i-lost-the-ssh-key-for-my-vultr-instance). Check that you can use this console independently of SSH. If logged in as `root`, omit `sudo` in section 3 and switch accounts with `su - reader`.

## 3. Create the library account and folder

From the administrator terminal, [create the Ubuntu account](https://ubuntu.com/server/docs/how-to/security/user-management/). Choose a unique password when prompted. Leave `reader` out of the administrator group.

```sh
sudo adduser reader
```

If creation fails or the account exists, stop. Otherwise switch accounts with `sudo -iu reader`. Check that `id -un` prints `reader`, then create the empty folder with `mkdir -m 700 "$HOME/Books"`. Leave the terminal open.

## 4. Connect from the phone

Use a VPN address if available. Otherwise use the instance’s public IP from the [Vultr Console](https://docs.vultr.com/products/compute/instances/cloud-compute/connection/openssh). Attach a [firewall group](https://docs.vultr.com/products/network/firewall-groups/provisioning). In its [rules](https://docs.vultr.com/products/network/firewall-groups/management/rules) select TCP 22 and a custom source for your VPN or trusted network. Use the phone network’s public IPv4 address with `/32` for one address. Preserve your admin route and check IPv6 separately.

Enter the address in **Cloud Library → Set up with SSH**. Use port `22` unless you changed it, username `reader` and folder `/home/reader/Books`.

## 5. Check the server fingerprint

Run this in the trusted Vultr web console. To paste long lines in section 6 you can then [connect by SSH](https://docs.vultr.com/products/compute/instances/cloud-compute/connection/openssh) from your computer with `ssh -i KEY ADMIN@HOST`. Substitute the private key path, administrator name and server address. Match the fingerprint, then switch back to `reader`.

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

Vultr documents [key installation during deployment](https://docs.vultr.com/product-overviews/ssh-keys). The deployment guide gives no guarantee that later account changes update a separate local user. Manage `reader` directly on the VM and keep its key file out of provisioning scripts. Back it up before any reinstall. Replacing the file would lose Doxa’s section. After verifying independent recovery and key access, [review password sign-in](../ssh-server.md#after-verification).

## 9. Sources

Checked 2026-12-29. [Vultr SSH keys](https://docs.vultr.com/product-overviews/ssh-keys) · [SSH sign-in](https://docs.vultr.com/products/compute/instances/cloud-compute/connection/openssh) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)
