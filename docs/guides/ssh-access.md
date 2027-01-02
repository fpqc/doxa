# Enroll a device in Cloud Library

[First device](#how-to-enroll-the-owners-first-device) · [Another device](#how-to-enroll-another-device) · [Owner recovery](ssh-management.md#recover-the-owner-profile)

## How to enroll the owner’s first device

Already have a dedicated Linux account the phone can reach? Have its SSH address, port, username and server fingerprint handy. Otherwise, start with [your home PC](../hosting/home-pc.md) or [your host](../hosting/README.md), including [AWS](../hosting/aws-ec2.md), [Azure](../hosting/azure.md) and [DigitalOcean](../hosting/digitalocean.md).

Keep an independent way to reach the server if you lose the phone. Test it before changing access. Doxa cannot recover lost private keys.

### Check the server

**1. Enter your login.** Tap the cloud icon → **Set up with SSH**. Enter **Host**, **Port**, **Username**. Use the default `~/Library` or select a custom folder for an existing library. Tap **Check server**. Compare the server fingerprint with the [trusted console](ssh-server.md#get-the-server-fingerprint). Stop if it differs.

Select an [SSH key file or password](ssh-server.md#2-choose-a-setup-credential) for that account. A provider-generated private key works if the account accepts it.

**2. Choose how to connect.** Use Cloud Librarian for sharing and automatic key setup, or [personal SFTP](#use-personal-sftp-instead) for file-only access.

### Set up Cloud Librarian

Cloud Librarian requires hardware-backed Android Keystore on every phone. Set a screen lock on the Owner phone.

Tap **Set up or restore owner access**. Check the account and make sure nobody else is editing SSH keys. Approve the [SSH key utility](ssh-server.md#what-doxa-installs) if prompted and authenticate with Android. Doxa creates a hardware-backed Owner key and tests a separate login. Anyone who can use this key controls the entire SSH account.

Wait for **Owner key verified**. If verification fails, keep your setup credential and [retry with the saved key](ssh-management.md#troubleshooting). If offered, **Keep key** preserves the original login. Choose **Remove key** only for a temporary key after testing another login. Revocation affects every copy of that key. [Delete temporary private files separately](ssh-server.md#after-verification).

Connect with **Use saved Owner key**. Review the account and folder, pause other writers and approve **Install Cloud Librarian** or **Manage Cloud Librarian**. To share, [check the account](ssh-server.md#enable-qr-invitations-on-the-server) and select **Enable QR invitations**. Doxa handles the restricted reading key and verifies access. An empty library is normal.

### Use personal SFTP instead

To reuse a selected key, enable **Remember this file for personal SFTP** before connecting and leave the file in place. On an account without Cloud Librarian, tap **Connect** or **Trust and connect**, then **Continue with personal SFTP** when offered. Confirm that only one device will write at a time.

Once the library opens, setup is complete. Sign in separately on each phone. Personal SFTP has no QR invitations. [See sign-in options and how to switch modes](ssh-management.md#sftp-only).

## How to enroll another device

Use Cloud Librarian with [QR invitations enabled](ssh-server.md#enable-qr-invitations-on-the-server). Open Cloud Library on both phones. Show codes only to the intended recipient. Anyone with a copy of a one-time invitation can claim it first.

### Owner

On the current Owner phone choose **People → Invite device**. Both choices share your profile and reading history.

- **Library access only** lets you manage books, including permanent deletion. Tap **Show invitation** and [join with one scan](#join-with-one-scan).
- **Full SSH access** gives the new phone control of the whole SSH account. Only use this for a device you trust with that power. Use the two scans below.

1. **Current phone** — Show the full SSH access invitation.
2. **New phone** — Tap **Scan invitation**, scan the code, check the account and name the phone. Tap **Confirm account and generate Owner key**. Authenticate and show the reply.
3. **Current phone** — Tap **Scan key request** and scan the reply. Check the device name, pause other SSH key edits, tap **Authorize full SSH access** and authenticate.
4. **New phone** — Tap **Verify access and connect**. Doxa verifies its new Owner key and sets up its reading key automatically. If approval may have succeeded, retry verification first. Cancelling does not revoke approved access.

Already joined with library access only? [Request full SSH access on the linked phone](ssh-management.md#add-an-owner-key).

### Someone else

On the Owner phone choose **People → Invite person**. Choose **Existing person** to keep a profile, or **New person** to enter a name and choose a permission. Tap **Show invitation** and authenticate if asked.

| Permission | What the person can do |
| --- | --- |
| Guest | Browse and download. Reading data stays on each phone. |
| Friend | Also sync personal reading data and shelves across devices. |
| Manager | Also upload, edit shared metadata, verify, repair and permanently delete books for everyone. |

Friends and Managers can add their own devices through **My profile → Invite device → Show invitation**. Guests need an invitation from the Owner.

### Join with one scan

On the new phone tap **Scan invitation**. Scan the other screen, check the library and permission, enter a device name and tap **Join library**. The phone creates its reading key and tests it. The invitation is single-use. No return scan is needed.

If the claim failed and the invitation was used up, make a new one. If the reply was lost, [check whether the device joined](ssh-management.md#invitations) before retrying.
