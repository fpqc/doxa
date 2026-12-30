# Scaleway Instances

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

An Ubuntu Instance with a reachable IP address. Add your public SSH key to the appropriate Scaleway project before boot. Check its scope, since a project key can authorize more than one Instance. Keep the private file on your computer.

Use a dedicated account with a normal Linux shell, SSH command access and SFTP. Keep a way to open a shell if SSH or the phone fails. If the account only supports file transfer, see [personal SFTP](../ssh-management.md#sftp-only).

## 2. Open a terminal

The standard Instance login is `root`. Scaleway’s serial console requires a Linux password, which a new key-only Instance may lack. Follow [Scaleway’s connection instructions](https://www.scaleway.com/en/docs/instances/how-to/connect-to-instance/) for the initial administrator session. Obtain the host fingerprint independently from a trusted provisioning record or administrator before accepting a new host. If needed, set a local console password from that session and test the serial console before continuing. Leave SSH password login disabled.

## 3. Create the library account and folder

Check the network limits in step 4 before starting SSH. In the root terminal, run these commands on the server. Skip completed steps. If `reader` exists, check who uses it before continuing. Give `reader` a unique password when prompted. Leave the account out of the sudo group.

```sh
apt update
apt install openssh-server nano
adduser reader
su - reader
```

Run the commands one at a time. Stop unless `id -un` prints `reader`. Only create the folder for a new library. If it exists, check its contents before continuing.

```sh
id -un
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

Use the printed home directory followed by `/Books` in Doxa, usually `/home/reader/Books`. Keep this terminal open.

## 4. Connect from the phone

Take the IP from the Instance details. Use a VPN route to the private address if available. Otherwise check the security group attached to the public interface. With a default drop policy, allow inbound TCP 22 from the trusted network’s public IP range. A single IPv4 address uses `/32`. Preserve separate administrator access. Check other allow rules too.

## 5. Check the server fingerprint

In the Instance serial console, run this before signing in from the phone.

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Tap **Cloud Library → Set up with SSH**. Enter the server address, the port from step 4 (usually `22`), username `reader` and the full folder path. Tap **Check server**. Stop unless the entire SHA-256 fingerprint matches one from the console. If the server uses custom host keys, ask its administrator for the active fingerprint.

## 6. Authorize the phone

**Automatic setup.** If `reader` already accepts an [SSH key file or password](../ssh-server.md#2-choose-a-setup-credential), use it once and [let Doxa install the phone’s keys](../ssh-access.md#set-up-cloud-librarian). Skip the manual steps. For key setup, [install a separate public key](../ssh-server.md#add-your-own-public-key) as `reader`. Leave project keys with the administrator.

If you need a first login, [make a setup key pair](../ssh-server.md#add-your-own-public-key) and use the editor below for the public line from `doxa-setup.pub`. Transfer the private file securely to the phone.

**Manual setup.** To skip the setup credential, [generate the Owner key](../ssh-management.md#create-the-owner-key) and [verify its exported public line](../ssh-management.md#install-a-public-line) before adding it. A fully manual setup needs a second line for the reading key.

Pause other key edits. Use the `reader` shell from step 3. To return to it from the administrator terminal, run `su - reader`. Stop if the home or key files belong to someone else, use symlinks or are centrally managed.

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

Scaleway documents images that regenerate `/root/.ssh/authorized_keys` on boot. Never put Doxa’s managed section there. Check that `reader` has a separate local file and that no automation replaces it. Test again after a planned reboot before enabling invitations. If the file is rebuilt, the Doxa section can disappear.

## 9. Sources

Checked 2026-12-29. [Upload SSH keys](https://www.scaleway.com/en/docs/iam/security/create-ssh-key/) · [Key injection and regeneration](https://www.scaleway.com/en/docs/instances/reference-content/add-instance-specific-ssh-keys-using-tags/) · [Serial console](https://www.scaleway.com/en/docs/instances/how-to/use-serial-console/) · [Security groups](https://www.scaleway.com/en/docs/instances/how-to/use-security-groups/)

[Ubuntu accounts](https://ubuntu.com/server/docs/how-to/security/user-management/) · [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [OpenSSH key files](https://man.openbsd.org/sshd.8#AUTHORIZED_KEYS_FILE_FORMAT) · [Fingerprint checks](https://man.openbsd.org/ssh-keygen.1)
