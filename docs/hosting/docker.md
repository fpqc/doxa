# Docker Engine on Linux

[Hosting guides](README.md) · [First device](../ssh-access.md#how-to-enroll-the-owners-first-device)

## 1. What you need

Use a Linux computer running [Docker Engine](https://docs.docker.com/engine/install/) on a trusted private network. You need a local administrator terminal independent of SSH and a stable LAN or VPN address your phone can reach. This example builds an Ubuntu container with OpenSSH for shell commands and SFTP. Doxa uses the unprivileged `reader` account inside it.

## 2. Open a terminal

Open a shell on the **host** computer. Run `sudo docker ps -a` and `sudo docker volume ls`. Use fresh names if `doxa`, `doxa-home` or `doxa-ssh` already exist. Keep Docker administration on the host. The library needs no Docker socket or privileged container.

## 3. Create the library account and folder

Paste this entire block into the host terminal. It [builds from standard input](https://docs.docker.com/build/concepts/context/#empty-context). The image discards the installation’s temporary host keys. Each new SSH volume gets its own server identity at first start.

```sh
sudo docker build --pull -t doxa-ssh:local - <<'DOCKERFILE'
FROM ubuntu:24.04
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends openssh-server nano \
    && rm -f /etc/ssh/ssh_host_*_key /etc/ssh/ssh_host_*_key.pub \
    && useradd -m -U -u 2000 -s /bin/bash reader \
    && install -d -o reader -g reader -m 700 /home/reader/Books
CMD ["/bin/sh", "-c", "mkdir -p /run/sshd && ssh-keygen -A && exec /usr/sbin/sshd -D -e -o AuthenticationMethods=publickey -o PermitRootLogin=no"]
DOCKERFILE
```

## 4. Connect from the phone

Replace `192.168.1.20` below with the **host’s** private IPv4 address from its network settings. Use your network settings or the router’s list of connected devices to find it. Reserve a free host port such as `2222`. Limit access to the phone’s trusted network or VPN using upstream or Docker-aware firewall rules before starting. Keep the router closed. [Published ports can bypass UFW](https://docs.docker.com/engine/network/packet-filtering-firewalls/#docker-and-ufw). Binding to one address alone does not filter clients.

```sh
sudo docker run -d --name doxa --restart unless-stopped \
  --publish 192.168.1.20:2222:22 \
  --mount type=volume,src=doxa-home,dst=/home \
  --mount type=volume,src=doxa-ssh,dst=/etc/ssh \
  doxa-ssh:local
sudo docker ps
```

Check that `doxa` stays running and lists the [port mapping](https://docs.docker.com/engine/network/port-publishing/). In Doxa use the host’s private address and `2222`. The container listens on `22`. If startup fails, inspect `sudo docker logs doxa` before continuing.

## 5. Check the server fingerprint

Run this on the host to identify the container’s SSH server.

```sh
sudo docker exec doxa sh -c 'for key in /etc/ssh/ssh_host_*_key.pub
do
    ssh-keygen -E sha256 -lf "$key"
done'
```

In Doxa, open **Cloud Library → Set up with SSH**. Use the host and port from step 4, username `reader` and folder `/home/reader/Books`. Tap **Check server**. Stop unless its full SHA-256 fingerprint matches one listed above.

## 6. Authorize the phone

**Automatic setup** — [Make a setup key pair](../ssh-server.md#add-your-own-public-key) on your computer. Send the private file securely to the phone. Use the public line from `doxa-setup.pub` below.

**Manual setup** — [Generate the Owner key on the phone](../ssh-management.md#create-the-owner-key). Check the exported public file against the phone and copy its entire line, including `restrict`. A fully manual install requires a second public line later.

Pause other key changes. From the host, open a [container shell](https://docs.docker.com/reference/cli/docker/container/exec/) as the library account.

```sh
sudo docker exec -it -u reader -w /home/reader -e HOME=/home/reader doxa /bin/bash
```

Inside the container, check that the first two commands print `reader` and `/home/reader`. On a fresh account continue with the remaining commands. If you find existing files, [check ownership first](../ssh-server.md#enable-qr-invitations-on-the-server).

```sh
id -un
pwd
mkdir -p .ssh
chmod 700 .ssh
touch .ssh/authorized_keys
chmod 600 .ssh/authorized_keys
nano .ssh/authorized_keys
```

In the editor append one complete public line at the end, outside any Doxa section. Preserve all existing lines. Press Ctrl+O, Enter and Ctrl+X.

## 7. Verify the key

In the same container shell run the following.

```sh
stat -c '%U %a %n' .ssh .ssh/authorized_keys
ssh-keygen -E sha256 -lf .ssh/authorized_keys
```

Both entries must belong to `reader`, with directory mode `700` and file mode `600`. Stop on any mismatch.

- **Automatic** — Compare the login fingerprint with `ssh-keygen -E sha256 -lf doxa-setup.pub` on your computer. [Complete setup](../ssh-access.md#check-the-server) using the private file. Doxa installs and verifies the phone’s two public lines.
- **Manual** — Compare with **Owner key** on the phone. [Continue with the reading key](../ssh-management.md#install-the-reading-key). If Doxa asks for a second public line, append that line with its full command in the same file. Compare its fingerprint with **Reading key** and verify access. Keep both lines.

Type `exit` to return to the host after successful verification.

## 8. Who manages the keys

The [named volumes](https://docs.docker.com/engine/storage/volumes/) start with the image’s files. `doxa-home` keeps the library, helper and authorized keys. `doxa-ssh` keeps the server keys and SSH configuration. Protect and back up both. Reattach both to the **same instance only** after replacement. Keep the reader UID stable and review persisted SSH settings after image upgrades.

This image uses local keys. An entrypoint that replaces `authorized_keys` on restart can erase Doxa’s managed section. Leave QR invitations off if another tool rewrites it.

## 9. Sources

Checked 2026-12-29. [Docker run](https://docs.docker.com/reference/cli/docker/container/run/) · [Docker exec](https://docs.docker.com/reference/cli/docker/container/exec/) · [Docker volumes](https://docs.docker.com/engine/storage/volumes/) · [OpenSSH server options](https://man.openbsd.org/sshd_config) · [Key generation and fingerprints](https://man.openbsd.org/ssh-keygen.1)
