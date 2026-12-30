# Doxa on Amazon EC2

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use an [EC2 instance](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/EC2_GetStarted.html) with Ubuntu Server, administrator access and a network route from your phone. Doxa needs both SSH commands and SFTP file transfers. Apply the network rule in step 4 at launch.

For a new instance, select a login key in the same AWS Region. [EC2 offers two options](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/create-key-pairs.html).

- **Key Pairs → Import key pair** lets you paste your own OpenSSH public key or upload its `.pub` file. Select the imported key at launch.
- **Create key pair** lets AWS generate the pair. Choose RSA and PEM for OpenSSH. Save the downloaded private file securely and select the pair at launch.

On first boot EC2 adds the selected public key to the [initial account](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-key-pairs.html), usually `ubuntu` for Ubuntu. Keep that key for administration. Give Doxa a separate login below.

## 2. Open a terminal

For a shell independent of SSH, [set up AWS Systems Manager](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/connect-with-systems-manager-session-manager.html). The instance must be managed by Systems Manager and have the required permissions. In the EC2 console select **Instances**, select your instance, then **Connect → Session Manager → Connect**. Check that you can run `sudo whoami` and see `root`. Keep this recovery route available without your phone.

## 3. Create the library account and folder

In the administrator terminal run these commands one at a time. Use a fresh account. If `reader` already exists, stop and check who uses it. [Ubuntu user accounts](https://ubuntu.com/server/docs/how-to/security/user-management/)

```sh
sudo adduser reader
sudo -u reader mkdir -m 700 /home/reader/Books
```

Follow the prompts for a local password. Leave `reader` out of the sudo group. SSH password sign-in can stay disabled. Leave `Books` empty. Keep the administrator terminal open.

## 4. Connect from the phone

In the EC2 console select the instance. Use **Public IPv4 DNS** under **Details** as the host, or its private address over a connected VPN. Use TCP port `22` for standard SSH and SFTP.

In the instance’s [security group](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/security-group-rules-reference.html), allow inbound SSH only from your trusted public IP address or VPN range. For a single home IPv4 address append `/32` and use the phone on home Wi-Fi. Check all attached groups for broader SSH rules, including IPv6. Keep access for your administrator computer.

## 5. Check the server fingerprint

In the EC2 console use **Actions → Monitor and troubleshoot → Get system log** and look for [BEGIN SSH HOST KEY FINGERPRINTS](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/connection-prereqs-general.html). If the log lacks current SHA-256 fingerprints, run this in the trusted Session Manager terminal.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

In **Cloud Library → Set up with SSH**, enter the host and port from step 4, username `reader` and folder `/home/reader/Books`. Tap **Check server**. Stop unless its full SHA-256 fingerprint matches one of the server fingerprints.

## 6. Authorize the phone

Choose one route. Keep Doxa and any other key editors idle while editing.

- **Automatic setup** — [Create a separate setup key pair](../ssh-server.md#add-your-own-public-key) on your computer. Transfer the private file to the phone securely. Copy the **public** line from `doxa-setup.pub` for the editor below.
- **Manual setup** — [Generate the Owner key on the phone](../ssh-management.md#create-the-owner-key). [Check the exported file against the phone](../ssh-management.md#install-the-owner-public-line) before authorizing it. Copy its entire public line, including `restrict`. A fully manual install also needs the reading key later.

You can also use a **separate** AWS-generated RSA key for automatic setup. Keep your administrator key off the phone. If you only have a private file named `doxa-setup.pem`, [get the public line](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/describe-keys.html) on your computer with `ssh-keygen -y -f doxa-setup.pem` and save the output as plain text in a new file named `doxa-setup.pub`.

Run this in the administrator terminal for the fresh account. If `nano` is missing, install it first with `sudo apt install nano`.

```sh
sudo -u reader mkdir -p -m 700 /home/reader/.ssh
sudo -u reader touch /home/reader/.ssh/authorized_keys
sudo -u reader chmod 600 /home/reader/.ssh/authorized_keys
sudo -u reader nano /home/reader/.ssh/authorized_keys
```

Paste one complete public line at the end, outside any Doxa section. Keep existing lines. Press Ctrl+O, Enter, then Ctrl+X.

## 7. Verify the key

```sh
sudo stat -c '%U %a %n' /home/reader/.ssh /home/reader/.ssh/authorized_keys
sudo -u reader ssh-keygen -E sha256 -lf /home/reader/.ssh/authorized_keys
```

Expect owner `reader` on both, directory mode `700` and file mode `600`. This fingerprint identifies a login key. Stop on any discrepancy.

- **Automatic** — Compare with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. [Finish enrollment](../ssh-access.md#check-the-server) with the matching private file. Doxa installs and verifies the phone’s Owner and reading keys. [Retire the setup credential](../ssh-server.md#after-verification) only after testing independent access.
- **Manual** — Compare with **Owner key** on the phone. [Continue with the reading key](../ssh-management.md#install-the-reading-key). If prompted to install it yourself, repeat steps 6–7 with the full `restrict,command=…` line and compare with **Reading key**. Keep both entries.

## 8. Who manages the keys

The launch key applies to the initial login. [EC2 Instance Connect](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-instance-connect-tutorial.html) can also supply a temporary login key from metadata for 60 seconds. A browser connection alone therefore cannot prove Doxa’s lines work.

Keep `reader`’s local file enabled. Check [cloud-init](https://docs.cloud-init.io/en/latest/reference/modules.html) and any provisioning scripts before rebuilding a machine. A replacement file can erase Doxa’s managed section. [Leave invitations off](../ssh-server.md#enable-qr-invitations-on-the-server) if another tool controls the file.

## 9. Sources

Checked 2026-12-29 against [EC2 key pairs](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/create-key-pairs.html), [AWS Linux user accounts](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/managing-users.html) and the [OpenSSH fingerprint reference](https://man.openbsd.org/ssh-keygen.1).
