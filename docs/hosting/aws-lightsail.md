# Doxa on Amazon Lightsail

[Hosting guides](README.md) · [First device](../guides/ssh-access.md#how-to-enroll-the-owners-first-device)

**Already have a dedicated login?** If the phone can reach this account over SSH and you have its key file or password, [connect in Doxa](#2-connect-in-doxa).

## 1. Make the library account reachable

Use a [Lightsail instance](https://docs.aws.amazon.com/lightsail/latest/userguide/getting-started.html) with the plain Ubuntu image, administrator access and an address your phone can reach. Doxa uses SSH commands and SFTP file transfers. Check the firewall in [Network access](#network-access) as soon as the instance starts.

When creating an instance, [choose an SSH key](https://docs.aws.amazon.com/lightsail/latest/userguide/understanding-ssh-in-amazon-lightsail.html).

- **Upload key** installs your own public key. Upload only the `.pub` file and choose that key for the instance.
- **Create custom key** lets Lightsail generate a pair. Download the private file at creation and keep it safe. Lightsail also offers a default key shared across instances that select it in the same Region.

This signs you into the [Ubuntu administrator account](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-ssh-using-terminal.html). Keep that key for administration. The library gets its own account below.

### Open a terminal

Select the instance in Lightsail and open **Connect → Connect using SSH**. The [browser terminal](https://docs.aws.amazon.com/lightsail/latest/userguide/lightsail-how-to-connect-to-your-instance-virtual-private-server.html) uses its own SSH key. Use its clipboard icon when pasting a public line.

**Plan for loss of SSH.** The browser terminal still depends on SSH. The linked AWS instructions do not establish a built-in Lightsail shell that works with SSH down. Test independent administrator access before proceeding. A [known-good snapshot](https://docs.aws.amazon.com/lightsail/latest/userguide/lightsail-how-to-create-instance-from-snapshot.html) can restore a replacement instance, but changes since the snapshot may be lost. Check its firewall again. If you need a documented independent shell, [EC2 with Session Manager](aws-ec2.md#open-a-terminal) provides one.

### Create the library account and folder

In the administrator terminal run these commands one at a time. Use a fresh account. If `reader` already exists, stop and check who uses it. [Ubuntu user accounts](https://ubuntu.com/server/docs/how-to/security/user-management/)

```sh
sudo adduser reader
sudo -u reader mkdir -m 700 /home/reader/Books
```

Follow the prompts for a local password. Leave `reader` out of the sudo group. SSH password sign-in can stay disabled. Leave `Books` empty. Keep the administrator terminal open.

### Network access

On the instance’s [Networking tab](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-editing-firewall-rules.html), copy its public IP for **Host**. Use port `22` for standard SSH and SFTP.

Check **both** IPv4 and IPv6. [Ubuntu defaults](https://docs.aws.amazon.com/lightsail/latest/userguide/understanding-firewall-and-port-mappings-in-amazon-lightsail.html) can allow SSH from everywhere. For SSH on TCP 22, use **Restrict to IP address** with your home’s public address or trusted VPN exit address. Keep **Allow Lightsail browser SSH/RDP** enabled if you use the browser terminal. Include your administrator computer’s address. Replace any broader SSH rule and test another terminal before closing the first.

### Who manages the keys

Lightsail documents [local public key edits](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-remove-ssh-key-on-instance.html) for running instances. Keep the administrator’s keys separate. Preserve `reader`’s file when using [cloud-init](https://docs.cloud-init.io/en/latest/reference/modules.html) or launch scripts. Replacing it can erase Doxa’s managed section. [Leave invitations off](../guides/ssh-server.md#enable-qr-invitations-on-the-server) if another tool rewrites that file.

<details>
<summary>No working login for the library account? Add a setup key</summary>

[Create a separate setup key pair](../guides/ssh-server.md#add-your-own-public-key) on your computer. Transfer the private file to the phone securely. Copy the **public** line from `doxa-setup.pub` for the editor below.

You can also use a **separate** AWS-generated RSA key for setup. Keep your administrator key off the phone. If you only have a private file named `doxa-setup.pem`, [get the public line](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/describe-keys.html) on your computer with `ssh-keygen -y -f doxa-setup.pem` and save the output as plain text in a new file named `doxa-setup.pub`.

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

Run this in the trusted Lightsail browser terminal.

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

Checked 2026-12-29 against [Lightsail key pair options](https://docs.aws.amazon.com/lightsail/latest/userguide/understanding-ssh-in-amazon-lightsail.html), [AWS key management](https://docs.aws.amazon.com/lightsail/latest/userguide/amazon-lightsail-remove-ssh-key-on-instance.html) and the [OpenSSH fingerprint reference](https://man.openbsd.org/ssh-keygen.1).
