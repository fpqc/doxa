# Ubuntu on Windows Subsystem for Linux

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

A Windows 11 PC running version 22H2 or newer with current WSL 2, Ubuntu, systemd and administrator access to Windows. This path uses mirrored networking and an unused TCP port 22 on a trusted LAN. Keep Windows awake and Ubuntu running during transfers. For managed PCs, ask the administrator before changing networking.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../ssh-management.md#sftp-only).

## 2. Open a terminal

In PowerShell run `wsl --list --verbose`. Use the exact distribution name with `wsl -d Ubuntu`. That command also gives you a recovery shell without SSH. In Ubuntu, check `ps -p 1 -o comm=`. If the result is not `systemd`, follow [Microsoft’s systemd setup](https://learn.microsoft.com/en-us/windows/wsl/systemd) first.

In Windows, edit `%UserProfile%\.wslconfig`. Under `[wsl2]`, set `networkingMode=mirrored`. Preserve existing settings. This changes networking for all WSL 2 distributions. Save work in every distribution before running `wsl --shutdown` from PowerShell. Reopen Ubuntu.

## 3. Create the library account and folder

Check the network limits in step 4 before starting SSH. In Ubuntu, use the Linux home folder so Linux permissions work. Leave the new user out of the sudo group. Choose a local password when prompted.

```sh
sudo apt update
sudo apt install openssh-server nano
sudo systemctl enable --now ssh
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

## 4. Connect from the phone

Use `ipconfig` in Windows to find the PC’s active LAN IPv4 address. If Windows or another distribution already serves SSH on that port, resolve the port conflict before connecting. Use the phone’s Wi-Fi IP from the router as the allowed source. Here `192.168.1.42` is an example **phone** address. Replace it before running this once in administrator PowerShell.

```powershell
New-NetFirewallHyperVRule -Name 'DoxaWSLSSH' -DisplayName 'Doxa WSL SSH' -Direction Inbound -Action Allow -VMCreatorId '{40E0AC32-46A5-438A-A0B2-2B479E8F2E90}' -Protocol TCP -LocalPorts 22 -RemoteAddresses '192.168.1.42'
```

This rule covers WSL, so check other distributions and existing firewall rules. A changed phone address needs a matching rule. Keep the router closed to incoming internet connections. If local policy prevents access, ask the administrator before proceeding.

## 5. Check the server fingerprint

In the Ubuntu terminal opened from Windows, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the PC’s LAN IP, the port from step 4 (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

## 6. Authorize the phone

**Automatic setup.** If `reader` already accepts an [SSH key file or password](../ssh-server.md#2-choose-a-setup-credential), use it once and [let Doxa install the phone’s keys](../ssh-access.md#set-up-cloud-librarian). Skip the manual steps. You can keep SSH password sign-in disabled.

If you need a first login, [make a setup key pair](../ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

**Manual setup.** To skip the setup credential, [generate the Owner key](../ssh-management.md#create-the-owner-key) and [verify its exported public line](../ssh-management.md#install-a-public-line) before adding it. A fully manual setup needs a second line for the reading key.

Pause other key edits. Use the `reader` shell from step 3. To return to it from the administrator terminal, run `sudo -iu reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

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

Append the whole public line on a new line **in the editor**, outside any Doxa section. Preserve existing entries and all options such as `restrict`. Save with Ctrl+O, Enter, then Ctrl+X.

## 7. Verify the key

```sh
ls -ld "$HOME/.ssh" "$HOME/.ssh/authorized_keys"
ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"
```

Check that `reader` owns both entries. Expect `drwx------` and `-rw-------`. Stop on any mismatch.

- **Setup key** — Compare with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. [Finish automatic setup](../ssh-access.md#set-up-cloud-librarian), then [retire the setup credential](../ssh-server.md#after-verification).
- **Phone key** — Compare with **Owner key** on the phone. [Connect and verify the reading key](../ssh-management.md#install-the-reading-key). If Doxa asks for the second public line, repeat the manual steps with that exact line, including its command, and compare against **Reading key**. Verify access before closing the console.

## 8. Who manages the keys

Use `/home/reader/.ssh/authorized_keys` inside Ubuntu. Windows OpenSSH uses separate accounts and files. Confirm you reached Ubuntu in step 5. Keep a backup before replacing the distribution. Check any provisioning scripts for rewrites of the Doxa section. WSL startup, VPNs and enterprise firewall policy vary, so test after a Windows restart.

## 9. Sources

Checked 2026-12-29. [WSL commands](https://learn.microsoft.com/en-us/windows/wsl/basic-commands) · [LAN access and mirrored networking](https://learn.microsoft.com/en-us/windows/wsl/networking) · [Hyper-V rule parameters](https://learn.microsoft.com/en-us/powershell/module/netsecurity/new-netfirewallhypervrule?view=windowsserver2022-ps) · [OpenSSH keys](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
