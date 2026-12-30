# Prepare a server for Doxa

You need an account the phone can reach and one working way to sign in to that account. Doxa creates the library when you connect. You do not need to install Cloud Librarian yourself.

[How to host on your own PC at home](hosting/home-pc.md) covers Ubuntu and Windows. [Find your hosting guide](hosting/README.md) for commands and account limits specific to your server.

**Creating a new cloud server?** You can [add your public key during creation](#add-your-own-public-key) before you ever open a terminal. Check which account will receive it. If you already have a working login, skip key generation.

## 1. Create an account the phone can reach

Cloud Librarian needs a Linux account that can run commands over SSH and transfer files over SFTP. A dedicated, unprivileged account protects unrelated files. An isolated VM or container gives you a further boundary. Both are optional. An Owner key can run commands as the entire account.

On a **fresh Ubuntu server**, open a trusted administrator terminal. Install the SSH server if missing, then create a regular user called `reader` if needed. Skip steps already done. Leave the account out of the administrators group. [Ubuntu OpenSSH](https://ubuntu.com/server/docs/how-to/security/openssh-server/) · [Ubuntu user management](https://ubuntu.com/server/docs/how-to/security/user-management/)

```sh
sudo apt install openssh-server
sudo adduser reader
sudo -iu reader
```

The last command switches the terminal to the library account. Keep a way to reach an administrator shell even if SSH stops working. Test the local console or your provider’s recovery console before changing SSH access. Make sure you can sign in without the phone you are enrolling. Run these commands **as the library account**.

```sh
id -un
printf '%s\n' "$HOME"
mkdir -m 700 "$HOME/Books"
```

If the directory exists, leave its contents alone. For a new library make a different empty folder. Use letters, digits, dots, underscores and hyphens in folder names. Add books through Doxa. To reconnect an existing compatible library, use its original folder.

| Field in Doxa | Example | Where to look |
| --- | --- | --- |
| Host | `192.168.1.20` | The computer’s network settings, router, VPN or provider console. Use an address reachable from the phone. |
| Port | `22` | The SSH port. For WSL, a VM or a container, use the address and port exposed to the phone. |
| Username | `reader` | The output of `id -un` |
| Absolute folder path | `/home/reader/Books` | The printed home directory followed by `/Books`. Enter the whole path without `~`. |

Prefer your home network or a private VPN. If a firewall or security group needs a rule, allow TCP on the SSH port only from the phone’s trusted network or VPN. Avoid opening it to the whole internet.

### Get the server fingerprint

Use the provider console, a local terminal or another trusted channel. On a typical OpenSSH server, display the public host key fingerprints with the following command. [OpenSSH fingerprint options](https://man.openbsd.org/ssh-keygen.1)

```sh
for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done
```

Save the results. The full fingerprint in **Check server** must match one of these. A fingerprint for your personal login key identifies a different thing. A mismatch is a reason to stop and check the address and host with the administrator.

## 2. Choose a setup credential

Choose **one** method that signs in to the library account. A setup credential lets Doxa sign in to install this phone’s own Owner key. The phone generates its own Owner key. Only the public half of your setup key belongs in a provider’s SSH key field. For a phone-generated Owner key, use the [manual instructions](ssh-management.md#manual-setup) to preserve the complete public line, including its options.

### Add your own public key

If you already have an RSA or P-256 key pair that both Doxa and the host accept, you can use it. Check the provider’s supported key types and sizes first. To make a separate setup pair, run this in a private folder **on your own computer** with OpenSSH installed. Give it a passphrase. Choose a fresh filename if the files already exist. [OpenSSH key generation](https://man.openbsd.org/ssh-keygen.1)

```sh
ssh-keygen -t rsa -b 4096 -m PEM -f doxa-setup
```

- **`doxa-setup.pub`** is the public key. Upload this file or paste its single line into the provider’s SSH key field.
- **`doxa-setup`** is the private key. Transfer it to the phone over a trusted route such as USB. Never paste it into a provider’s public key field.

| New server | How to install your public key |
| --- | --- |
| [AWS EC2](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/create-key-pairs.html) | Import your public key, then select that key pair at launch. On Linux, EC2 [places the selected key in the initial account’s authorized keys](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/ec2-key-pairs.html). |
| [AWS Lightsail](https://docs.aws.amazon.com/lightsail/latest/userguide/understanding-ssh-in-amazon-lightsail.html) | Use **Upload key** for a Linux or Unix instance and select that key for the instance. |
| [DigitalOcean](https://docs.digitalocean.com/products/droplets/how-to/create/) | Under **SSH Keys**, add your public key or select an existing team key when creating the Droplet. |

**Check the username.** A key installed for `ubuntu` or `root` does not authorize `reader`. If the provider only provisions an administrator account, keep that login for administration. Use the terminal to authorize a separate setup public key for `reader`. Adding a key to a provider account alone does not necessarily change an existing server.

On an ordinary OpenSSH server, sign in as `reader` and [open its authorized keys file](ssh-management.md#editor-alternative). Append the entire public line from `doxa-setup.pub` on its own line. Verify the fingerprint against the original public file using `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer and `ssh-keygen -E sha256 -lf "$HOME/.ssh/authorized_keys"` on the server. Keep existing lines intact. If the provider manages the file centrally, follow its key-management instructions instead.

### Use a provider-generated key pair

If the provider offers key generation, choose a compatible key such as RSA in PEM format. Select that key when creating the server. Save the private file securely when offered. Confirm which account accepts it, then transfer a copy to the phone. Keep an independent recovery login. [EC2 key pairs](https://docs.aws.amazon.com/AWSEC2/latest/UserGuide/create-key-pairs.html) · [Lightsail key pairs](https://docs.aws.amazon.com/lightsail/latest/userguide/understanding-ssh-in-amazon-lightsail.html)

### Use an SSH password

If the account already accepts password sign-in over SSH, use that password. The password for the hosting website is separate. You do not need to enable password sign-in to use Doxa. **Fill with Android** and **Offer to save with Android after sign-in** use Android’s password manager. Doxa does not store the password. A different host name, port, account or server key needs a separate entry.

**No suitable setup credential?** If you have a trusted server terminal, you can [install the phone’s public lines by hand](ssh-management.md#manual-setup).

[Return to the first device](ssh-access.md#check-the-server)

## What Doxa installs

With your approval Doxa uses the verified SSH key utility to add the Owner public line. It can reuse a matching Cloud Librarian. Otherwise it transfers a verified copy over SFTP to `~/.local/lib/doxa-key-setup/` and leaves it there for reuse. This step does not enable sharing or replace an existing Cloud Librarian. Unsupported processors or blocked execution require manual key installation. Cloud Librarian itself still needs a supported Linux server that can run the program.

Cloud Librarian runs from `~/.local/lib/doxa-remote/gate`. The first phone’s everyday reading key uses a restricted command. Doxa tries to register it even with invitations off. Automatic setup requires the usual OpenSSH key file and two simultaneous SSH command channels.

## After verification

- Test your independent login before retiring anything. Keep the original public entry if a computer or another phone still depends on it. **Revoke SSH access** removes only the matching server entry. It affects future logins from every copy of that key. Existing sessions stay open.
- Doxa derives the public key from the private file. If the entry is missing, duplicated, restricted or changed, Doxa leaves it alone. If a reply is lost, check the file through your independent login before retrying. Provider-managed keys may be restored automatically. Check the provider’s key settings too.
- Remove unneeded copies of the **private** setup file from Downloads, transfer history or transfer logs that retain files, synced folders and trash. Preserve any recovery copy you still need. Keep a file you selected for ongoing personal SFTP in place.
- For an internet-facing server, strongly prefer disabling password sign-in after verifying key access and an independent recovery login. Keep the console open. Ask the administrator to check [PasswordAuthentication](https://man.openbsd.org/sshd_config#PasswordAuthentication), keyboard-interactive authentication and any two-factor requirements. Validate changes with `sudo sshd -t` before reloading the service and test a fresh login. Doxa never changes `sshd`.

## Enable QR invitations on the server

**Optional.** For one phone you can skip this step. If OpenSSH already accepts keys from the account’s [usual key file](https://man.openbsd.org/sshd_config#AuthorizedKeysFile), you can enable invitations without root access, a second key file or an sshd configuration change.

1. As the library account, check that you own your home and no other account can write there. Use a real `~/.ssh` directory (mode `0700`) and an existing regular `~/.ssh/authorized_keys` file (mode `0600`), both owned by the account. The file must have exactly one hard link. Do not use symlinks. If the file is absent, [prepare it](ssh-management.md#install-a-public-line) before enabling invitations. Leave room for new keys. The **entire file**, including existing entries and the Doxa section, must fit in 65,536 bytes.
2. Keep an independent sign-in open. Stop other writers before setup. Keep editors, key managers and provisioning jobs from changing the file during any Doxa key update. Doxa cannot lock out external tools. If you cannot prevent overlapping writes, leave QR invitations off.
3. On the first phone, check **Enable QR invitations** during [activation](ssh-access.md#set-up-cloud-librarian). Cloud Librarian adds a section at the top of the file between `# BEGIN DOXA MANAGED KEYS v1 …` and `# END DOXA MANAGED KEYS v1 …`. It preserves every byte outside that section. Leave the markers and their contents to Doxa.

Owner keys, the first reading key and any independent recovery login stay **outside the section**. This applies to both automatic and manual installation. Revoking a device in Doxa leaves those entries in place. Keep Doxa’s linked keys out of every other login source. Malformed markers, duplicate keys or conflicting changes can stop linking. If that happens, preserve the file and check it against a trusted copy before retrying.

To enable invitations later, disconnect while keeping the profile. Reopen **Server → Connection → Set up with SSH** on the original device. Review **Manage Cloud Librarian** and enable invitations.

[Return to enrollment](ssh-access.md)
