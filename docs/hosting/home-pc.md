# How to host on your own PC at home

Your PC can hold the books and your phone can fetch them over home Wi-Fi. The PC can use an Ethernet cable. You can try this without renting a server, buying a domain or opening a port on your router.

**What happens when I close my laptop?** Books already downloaded stay readable. To fetch a new book or send changes back, wake the PC and make sure its Linux environment is running.

## 1. What you need

- A PC with space for your books, a separate backup and a phone on the same trusted home network. Avoid guest Wi-Fi that blocks connections between devices.
- Doxa on an Android phone with a secure screen lock and hardware-backed Android Keystore. The [Libre build](../../README.md#installing-doxa-on-android) includes the Cloud Librarian installer.
- An administrator login on the PC that works without the phone. Keep it separate from the account you give Doxa.

Cloud Librarian runs on Linux. SSH lets the phone run commands as the library account. SFTP carries files over that same connection. This walkthrough uses Ubuntu, either directly or inside Windows. If you prefer a separate [Linux virtual machine](local-vm.md), follow that guide instead.

## 2. Open a terminal

**Ubuntu PC.** Open Terminal and sign in as your usual administrator. You can return here to fix access even if SSH stops working.

**Windows 11 PC.** Use Windows Subsystem for Linux (WSL 2). If you already have Ubuntu, open it. For a fresh installation, open PowerShell as administrator and run the command below. Restart when prompted.

```powershell
wsl --install -d Ubuntu
```

Open Ubuntu from Start. Choose a Linux administrator name other than `reader` and a password. Keep both somewhere safe. These credentials are separate from your Windows login. Complete [the WSL networking preparation](wsl.md#2-open-a-terminal) before step 3. It uses mirrored networking on Windows 11 version 22H2 or later. Keep the Ubuntu window open while testing.

## 3. Create the library account and folder

Run the following **in Ubuntu**. The account `reader` is for the library alone. If that name is taken, stop and choose another unused name throughout the guide. Leave it out of the administrators group.

```sh
sudo apt update
sudo apt install openssh-server nano
sudo systemctl enable --now ssh
sudo adduser reader
sudo -u reader mkdir -m 700 /home/reader/Books
```

Run one command at a time. For `sudo`, enter your Linux administrator password. When `adduser` asks for a new password, choose a separate one for `reader`. Press Enter to skip optional personal details. Leave the folder empty. Add books through Doxa.

## 4. Connect from the phone

On Ubuntu run `hostname -I`. On Windows run `ipconfig` in PowerShell and look for the IPv4 address of the active Ethernet or Wi-Fi adapter. Match it to your PC in the router’s connected-device list. A DHCP reservation keeps the PC at the same address after a restart.

| Doxa field | What to enter |
| --- | --- |
| Host | Your PC’s home network address, for example `192.168.1.20`. On the phone, `localhost` means the phone itself. |
| Port | `22` for this setup |
| Username | `reader` |
| Absolute folder path | `/home/reader/Books` |

Allow the phone through the **PC’s firewall**. Use the [Ubuntu firewall example](home-linux.md#4-connect-from-the-phone) or [Windows WSL firewall example](wsl.md#4-connect-from-the-phone). The allowed source is the phone’s Wi-Fi address. The destination is the PC. Leave internet port forwarding off.

## 5. Check the server fingerprint

In Ubuntu on the PC, run this block to display the server’s public fingerprints.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

On the phone tap **Cloud Library → Set up with SSH**. Enter the four values above and tap **Check server**. Match the entire SHA-256 fingerprint to one on the PC. Stop if none match. On Windows check whether Windows itself is answering on port 22 instead of Ubuntu.

If the connection times out, check the PC is awake, Ubuntu is running, the IP address is current and the phone is on home Wi-Fi. Opening a port on the router will not fix a local connection.

## 6. Authorize the phone

**If SSH accepts the password for `reader`**, select **SSH password** in Doxa. Follow [Set up Cloud Librarian](../ssh-access.md#set-up-cloud-librarian). The phone makes its own Owner key and Doxa installs both keys for you. Skip the editor steps. Leave password sign-in disabled if it is already off.

**If you prefer a setup key**, [create a key pair on your PC](../ssh-server.md#add-your-own-public-key). Transfer the private file securely to the phone. Use the public line from `doxa-setup.pub` in the editor below.

**For fully manual setup**, [generate an Owner key on the phone](../ssh-management.md#create-the-owner-key) and [verify the exported public line](../ssh-management.md#install-a-public-line). Copy the whole line, including `restrict`. You will need a second public line for the reading key.

For either public line, pause other edits and run these commands in Ubuntu for the fresh account.

```sh
sudo -u reader mkdir -p -m 700 /home/reader/.ssh
sudo -u reader touch /home/reader/.ssh/authorized_keys
sudo -u reader chmod 600 /home/reader/.ssh/authorized_keys
sudo -u reader nano /home/reader/.ssh/authorized_keys
```

Paste the public line **into the editor**, on a new line at the end. Leave existing entries and any Doxa section intact. Save with Ctrl+O, Enter and Ctrl+X.

## 7. Verify the key

```sh
sudo ls -ld /home/reader/.ssh /home/reader/.ssh/authorized_keys
sudo -u reader ssh-keygen -E sha256 -lf /home/reader/.ssh/authorized_keys
```

Both entries should belong to `reader`. Expect `drwx------` on the directory and `-rw-------` on the file. Stop if the permissions or fingerprints differ.

- For a setup key, compare with `ssh-keygen -E sha256 -lf doxa-setup.pub` in the folder where you made it. [Finish setup in Doxa](../ssh-access.md#set-up-cloud-librarian) with the matching private file.
- For an Owner key, compare with **Owner key** on the phone. [Connect and check the reading key](../ssh-management.md#install-the-reading-key). If prompted, repeat the editor and verification steps with the complete reading line, including its command. Compare with **Reading key**.

Reopen Doxa and refresh the library. An empty library is expected. Try uploading one book and check that it finishes. Keep your local administrator login. [Retire any temporary setup credential](../ssh-server.md#after-verification) only after verification.

## 8. Who manages the keys

Ubuntu normally reads the file in `/home/reader/.ssh`. Leave the Doxa section to Cloud Librarian. A tool that replaces the file can remove device access. In WSL the Linux home directory lives inside the distribution. Back it up before replacing Ubuntu. After a PC restart, start Ubuntu again and check that the phone can reconnect.

## 9. Sources

Checked 2026-12-29. [Install WSL](https://learn.microsoft.com/en-us/windows/wsl/install) · [Ubuntu on Windows](https://learn.microsoft.com/en-us/windows/wsl/setup/environment) · [WSL networking](https://learn.microsoft.com/en-us/windows/wsl/networking) · [Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH fingerprints](https://man.openbsd.org/ssh-keygen.1)

**Optional · Connecting from outside your home**

A private VPN is the simplest way to keep SSH off the public internet. If you choose direct IPv4 access instead, first test key sign-in, [disable SSH password access safely](../ssh-server.md#after-verification) and limit incoming connections to trusted source addresses. A port-forwarding rule maps an outside TCP port to the PC’s reserved home IP and SSH port. It can expose the account to the internet. Never put the PC in the router’s DMZ.

If your ISP shares one public address among customers, a rule on your router alone cannot provide inbound access. Check [double NAT and carrier-grade NAT](https://help.ui.com/hc/en-us/articles/235723207-UniFi-Gateway-Port-Forwarding) before changing anything.

For illustrated NAT and port-forwarding steps, [choose your router manufacturer and model on Port Forward](https://portforward.com/router.htm).
