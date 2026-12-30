# Where will your library live?

**[How to host on your own PC at home](home-pc.md)**

Start here with a Windows or Linux PC and your home Wi-Fi. No rented server required.

Choose the computer that will store your books. Each guide ends at the same [first device setup](../guides/ssh-access.md#how-to-enroll-the-owners-first-device). If another Owner phone already works, [invite the new device](../guides/ssh-access.md#how-to-enroll-another-device) instead.

**Before you start**, test a way to reach the server without the phone or SSH. A local keyboard, a VM display or a provider’s recovery console can work. A browser window that connects over SSH still depends on SSH.

## If this is your first time using SSH

SSH lets the phone sign in to your server. SFTP moves files over that connection. You need the server address, its SSH port, your Linux username and a folder for the books.

- Run the commands one at a time in the terminal named in the guide. When a command asks for a password, typing can be invisible. Press Enter when finished.
- Check the **server fingerprint** in a trusted console before signing in. This tells you which computer answered.
- Keep the administrator terminal open until the library works. Stop if a command fails or a fingerprint differs.

## Cloud servers

| Host | Start here |
| --- | --- |
| Amazon Web Services | [EC2](aws-ec2.md) or [Lightsail](aws-lightsail.md) |
| DigitalOcean | [Droplets](digitalocean.md) |
| Google Cloud | [Compute Engine](google-compute-engine.md) |
| Microsoft Azure | [Virtual machines](azure.md) |
| Akamai | [Linode](linode.md) |
| Vultr | [Cloud Compute](vultr.md) |
| Hetzner | [Cloud Servers](hetzner.md) |
| OVHcloud | [VPS](ovhcloud.md) |
| Oracle Cloud | [Compute instances](oracle-cloud.md) |
| Scaleway | [Instances](scaleway.md) |

**Which key goes where?** If the provider asks for an SSH key, paste your **public** key. If the provider generates a pair, keep the downloaded **private** file safe. Check the Linux username that received the key. The login that creates the server often has administrator privileges. Use a separate account such as `reader` for your library.

Each guide covers two tasks. Make the account reachable, then [connect in Doxa](../guides/ssh-access.md#check-the-server). If your provider already installed a working login for the library account, skip the optional key editor. Doxa handles the device keys once you approve Cloud Librarian.

## At home

| Where you keep your books | Guide |
| --- | --- |
| Linux PC, home server or Raspberry Pi | [Home Linux](home-linux.md) |
| Windows PC running Ubuntu | [WSL 2](wsl.md) |
| Local Ubuntu virtual machine | [VM networking and setup](local-vm.md) |
| Persistent Linux container | [Docker](docker.md), [systemd-nspawn](systemd-nspawn.md) or [Proxmox VE and LXC](proxmox-lxc.md) |

## Home NAS

Check the account limits first. If SSH would give the phone administrative control of the NAS, use a small Linux VM on a supported model. A confined [personal SFTP](../guides/ssh-management.md#sftp-only) account is another option where the host supports it.

[Synology](synology.md) · [QNAP](qnap.md) · [TrueNAS](truenas.md) · [Unraid](unraid.md)

## Another host

Use [another Linux account](linux.md) if your host is missing from the list. Ask the administrator who controls the account’s SSH keys before enabling invitations.
