# Local Linux virtual machine

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

An Ubuntu Server guest, administrator access inside it and a VM console you can open independently of the phone. Use a persistent virtual disk. The example uses VirtualBox networking. The same approach works when another hypervisor gives the guest its own reachable address.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../guides/ssh-management.md#sftp-only).

### Open a terminal

Start the VM and open its display in the virtualization application. Log in at the Ubuntu prompt. Keep this console available. All Linux commands below run in the guest. If your virtualization tool only offers SSH, arrange a separate recovery console first.

### Create the library account and folder

Restrict [network access](#network-access) before starting SSH. In the administrator terminal, run these commands on the server. Skip completed steps. If `reader` exists, check who uses it before continuing. Give `reader` a unique password when prompted. Leave the account out of the sudo group.

```sh
sudo apt update
sudo apt install openssh-server nano
sudo adduser reader
sudo -iu reader
```

Run the commands one at a time. Stop unless `id -un` prints `reader`. Only create the folder for a new library. If it exists, check its contents before continuing.

```sh
id -un
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

Use the printed home directory followed by `/Books` in Doxa, usually `/home/reader/Books`. Keep this terminal open.

### Network access

On a trusted LAN, a bridged adapter lets the guest obtain its own network address. Run `hostname -I` inside the guest and use its LAN address. With NAT, use a TCP forwarding rule from the host’s LAN IP on a free port such as `2222` to the guest’s port `22`. In this case use the host IP and `2222` on the phone. A rule bound to `127.0.0.1` is only reachable from the host.

Restrict inbound traffic to the phone’s network in the guest firewall for bridged mode or at the host for forwarding. Keep the router closed. Menu names and bridge support vary across hypervisors and Wi-Fi adapters.

### Who manages the keys

Look for cloud-init, template scripts and guest key agents before enabling QR invitations. Initial keys may go to the image’s default account. If a job rewrites the `reader` key file, it can remove Doxa’s managed section. Restoring an older VM snapshot can also restore revoked keys. Review access after a restore.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Make a setup key pair](../guides/ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

Pause other key edits. Use the `reader` shell from [Create the library account and folder](#create-the-library-account-and-folder). To return to it from the administrator terminal, run `sudo -iu reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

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

In the guest’s display console, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the address and port from [Network access](#network-access) (`22` for bridged or `2222` for the forwarding example), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29. [VirtualBox networking](https://docs.oracle.com/en/virtualization/virtualbox/7.2/user/networkingdetails.html) · [Cloud-init modules](https://docs.cloud-init.io/en/latest/reference/modules.html) · [OpenSSH settings](https://man.openbsd.org/sshd_config)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
