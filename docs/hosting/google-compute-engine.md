# Google Cloud Compute Engine

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

Use a fresh Ubuntu VM with OpenSSH and the nano text editor. You need administrator access for setup and a phone that can reach the VM over SSH. Cloud Librarian needs both SFTP for files and a shell for commands. Keep a way to sign in without your phone or SSH.

For administration, [add a public key](https://docs.cloud.google.com/compute/docs/connect/add-ssh-keys) to the VM’s metadata at creation if it uses metadata-based SSH. With OS Login, use your Google account’s SSH keys instead. Keep the separate local name `reader` out of both systems. Read [Who manages the keys](#who-manages-the-keys) before creating it.

### Open a terminal

On an internal-only VM, [SSH-in-browser](https://docs.cloud.google.com/compute/docs/connect/ssh-in-browser) can generate a temporary key and open a terminal via [Identity-Aware Proxy](https://docs.cloud.google.com/iap/docs/using-tcp-forwarding) with the right permissions and firewall rules. On an external address, use your computer’s terminal with `ssh ADMIN@HOST` and your own key, replacing both names. Limit access first as in [Network access](#network-access) and verify the host as in [Connect in Doxa](#2-connect-in-doxa). Test [serial console access](https://docs.cloud.google.com/compute/docs/troubleshooting/troubleshooting-using-serial-console) separately. It may require a local password.

### Create the library account and folder

From the administrator terminal, [create the Ubuntu account](https://ubuntu.com/server/docs/how-to/security/user-management/). Choose a unique password when prompted. Leave `reader` out of the administrator group.

```sh
sudo adduser reader
```

If creation fails or the account exists, stop. Otherwise switch accounts with `sudo -iu reader`. Check that `id -un` prints `reader`, then create the empty folder with `mkdir -m 700 "$HOME/Books"`. Leave the terminal open.

### Network access

Use the [VM’s internal IP](https://docs.cloud.google.com/compute/docs/instances/view-network-properties) over a VPN if possible. Browser access alone gives Doxa no route to the VM. Otherwise use the external IP. In the [VPC firewall](https://docs.cloud.google.com/firewall/docs/using-firewalls), allow inbound TCP 22 to this VM from the VPN or your phone network’s public IP with `/32` for one IPv4 address. Check for broader rules such as [default-allow-ssh](https://docs.cloud.google.com/firewall/docs/firewalls). A narrower allow rule alone leaves those in effect. Keep independent admin access.

### Who manages the keys

[OS Login](https://docs.cloud.google.com/compute/docs/oslogin) permits local keys for a separate local account with a distinct name and numeric user ID. Enabling it [can delete existing authorized keys](https://docs.cloud.google.com/compute/docs/instances/ssh). Without OS Login the [guest agent](https://docs.cloud.google.com/compute/docs/images/guest-agent-functions) manages files for accounts in metadata. Changing either can erase Doxa’s section. Keep the local account independent and back up its file before changing policy. If policy requires SSH certificates or central control of this account, stop and use a suitable host.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Make a separate setup credential](../guides/ssh-server.md#add-your-own-public-key). Use the public line from `doxa-setup.pub` in the editor below. Transfer the matching private file to the phone by USB. Keep the administrator key separate.

Pause other key edits. Back in the `reader` terminal, open the [OpenSSH key file](https://ubuntu.com/server/docs/how-to/security/openssh-server/).

```sh
mkdir -p "$HOME/.ssh"
chmod 700 "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 600 "$HOME/.ssh/authorized_keys"
nano "$HOME/.ssh/authorized_keys"
```

Append the setup public line in the editor on its own line outside any Doxa section. Preserve existing entries. Save with Ctrl+O, Enter, then Ctrl+X.

```sh
ls -ld "$HOME" "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns all three paths, only the owner can write the home directory, and the last two modes are `drwx------` and `-rw-------`. Stop on any mismatch.

</details>

## 2. Connect in Doxa

Run this through the trusted VM serial console. Alternatively, use [guest attributes](https://docs.cloud.google.com/solutions/connecting-securely) to authenticate the VM before using your admin shell if host keys were recorded at first boot.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Enter the address in **Cloud Library → Set up with SSH**. Use port `22` unless you changed it, username `reader` and folder `/home/reader/Books`. Tap **Check server**. Stop unless the full SHA256 fingerprint matches one of the results.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29. [Google Cloud SSH keys](https://docs.cloud.google.com/compute/docs/connect/add-ssh-keys) · [OS Login and local accounts](https://docs.cloud.google.com/compute/docs/oslogin) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)
