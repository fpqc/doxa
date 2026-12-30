# Doxa on a DigitalOcean Droplet

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

Use a standard Ubuntu Droplet with a public IP, an administrator login and both SSH command access and SFTP file transfers reachable from the phone. Review [Network access](#network-access) when you create the Droplet.

On the [Droplet creation page](https://docs.digitalocean.com/products/droplets/how-to/create/), select **SSH Keys → Add SSH Key** and paste your public key from the `.pub` file. You can also select a [team key](https://docs.digitalocean.com/platform/teams/how-to/upload-ssh-keys/). Keep the matching private key on your computer. DigitalOcean documents [generating your own pair](https://docs.digitalocean.com/products/droplets/how-to/add-ssh-keys/). On Ubuntu the initial login is usually `root`. Set up a separate account for Doxa below.

### Open a terminal

Select the Droplet by name in the control panel and click **Web Console**. The [Droplet Console](https://docs.digitalocean.com/products/droplets/how-to/connect-with-console/) uses the Droplet agent and working SSH. If a restricted firewall blocks the web terminal, [connect from your permitted computer](https://docs.digitalocean.com/products/droplets/how-to/connect-with-ssh/) after checking the host fingerprint through a trusted console.

Test access to the separate [Recovery Console](https://docs.digitalocean.com/products/droplets/how-to/recovery/recovery-console/), which works even when SSH fails. It requires a local administrator password. If you only have keys, follow DigitalOcean’s recovery instructions before proceeding. Leave SSH password sign-in disabled.

### Create the library account and folder

In the administrator terminal run these commands one at a time. Use a fresh account. If `reader` already exists, stop and check who uses it. [Ubuntu user accounts](https://ubuntu.com/server/docs/how-to/security/user-management/)

```sh
sudo adduser reader
sudo -u reader mkdir -m 700 /home/reader/Books
```

Follow the prompts for a local password. Leave `reader` out of the sudo group. SSH password sign-in can stay disabled. Leave `Books` empty. Keep the administrator terminal open.

### Network access

Copy the Droplet’s [public IP address](https://docs.digitalocean.com/products/droplets/how-to/connect-with-ssh/) from the control panel. Use port `22` for standard SSH and SFTP.

Attach a [Cloud Firewall](https://docs.digitalocean.com/products/networking/firewalls/getting-started/quickstart/) by Droplet name or tag. Replace the suggested unrestricted SSH source with your trusted home public IP or VPN range and your administrator computer’s public IP. Check all [attached rules](https://docs.digitalocean.com/products/networking/firewalls/how-to/view-rules-for-droplet/) for broader access, including IPv6. Keep required outbound traffic, including agent access to metadata. Test a second login before closing the first.

### Who manages the keys

[Team keys apply at creation](https://docs.digitalocean.com/products/droplets/how-to/add-ssh-keys/to-existing-droplet/). Changes to the team list do not edit a running Droplet’s login file. Revoke access on the Droplet itself. Check any startup scripts and [cloud-init](https://docs.cloud-init.io/en/latest/reference/modules.html) settings before provisioning a replacement. Rewriting `reader`’s file can remove Doxa’s managed section. [Leave invitations off](../guides/ssh-server.md#enable-qr-invitations-on-the-server) if another tool controls the file.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Create a separate setup key pair](../guides/ssh-server.md#add-your-own-public-key) on your computer. Transfer the private file to the phone securely. Copy the **public** line from `doxa-setup.pub` for the editor below.

Run this in the administrator terminal for the fresh account. If `nano` is missing, install it first with `sudo apt install nano`.

```sh
sudo -u reader mkdir -p -m 700 /home/reader/.ssh
sudo -u reader touch /home/reader/.ssh/authorized_keys
sudo -u reader chmod 600 /home/reader/.ssh/authorized_keys
sudo -u reader nano /home/reader/.ssh/authorized_keys
```

Paste one complete public line at the end, outside any Doxa section. Keep existing lines. Press Ctrl+O, Enter, then Ctrl+X.

```sh
sudo stat -c '%U %a %n' /home/reader/.ssh /home/reader/.ssh/authorized_keys
```

Expect owner `reader` on both, directory mode `700` and file mode `600`. Stop on any discrepancy.

</details>

## 2. Connect in Doxa

Use the trusted DigitalOcean console to run this command. If you cannot verify your initial SSH connection independently, use the Recovery Console.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

In **Cloud Library → Set up with SSH**, enter the host and port from [Network access](#network-access), username `reader` and folder `/home/reader/Books`. Tap **Check server**. Stop unless its full SHA-256 fingerprint matches one of the server fingerprints.

Choose **SSH key file** or **SSH password** for the library account. Finish on the phone.

- **[Cloud Librarian](../guides/ssh-access.md#set-up-cloud-librarian)** — Approve setup. Doxa installs and verifies the phone’s keys.
- **[Personal SFTP](../guides/ssh-access.md#use-personal-sftp-instead)** — Once the library opens, you’re done.

## Sources

Checked 2026-12-29 against [DigitalOcean SSH keys](https://docs.digitalocean.com/products/droplets/how-to/add-ssh-keys/), [existing Droplet keys](https://docs.digitalocean.com/products/droplets/how-to/add-ssh-keys/to-existing-droplet/) and the [OpenSSH fingerprint reference](https://man.openbsd.org/ssh-keygen.1).
