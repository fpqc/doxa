# Cloud Library on Android

Doxa connects to one primary library in a dedicated folder on an SSH server you control. You can keep reading downloaded books offline. Uploads and downloads move the original files. Editing a title or author in Doxa leaves the file unchanged, so another reader can still show the original metadata.

For a folder of existing books, import them or link the folder locally. Add books to Cloud Library through Doxa. Copying a file into the server directory by hand does not add it to the catalog. Use **Search additional libraries** at the end of search results to query OPDS catalogs. These are read-only sources. Downloading a book from one gives you a local book.

## Connect a library

**Cloud Librarian** checks books and maintains your catalog over SSH. The [Libre build](../../README.md#installing-doxa-on-android) of Doxa includes the Linux installer. It runs when needed. [Watch how Cloud Librarian works (19 seconds)](https://fpqc.github.io/Doxa-Cloud-Librarian.mp4)

Owner and reading keys require hardware-backed Android Keystore, including for Guest access. Only the Owner key also requires a secure screen lock.

[Enroll your first phone](ssh-access.md#how-to-enroll-the-owners-first-device) with an SSH key file or password. [Prepare the server](ssh-server.md) first if you need an account or login. For a lost phone or an interrupted setup, see [access and recovery](ssh-management.md).

**Fallback.** For a file-only account without Cloud Librarian use [personal SFTP](ssh-access.md#use-personal-sftp-instead). Use one writing device at a time. Separate keys let you revoke access to one phone independently. Personal SFTP keys are exempt from the hardware requirement.

Android uses **v4** for both Cloud Librarian and personal SFTP. Use a new, empty directory or reconnect a compatible v4 library. Gated stores created before user-based permissions need offline recovery. Leave older test stores intact and choose a different folder. Keep an independent backup.

### Link another phone

Choose [Invite device](ssh-access.md#how-to-enroll-another-device) to share your own profile and history. The Owner can give another personal device **Full SSH access** or **Library access only**. Friends and Managers can invite their own devices from **My profile**.

### Share with another reader

Choose [Invite person](ssh-access.md#someone-else) to give someone a separate profile. Use **Existing person** for a replacement phone. A Guest keeps reading data on the device. A Friend can sync it. A Manager can also upload, edit metadata and delete books for everyone.

### Manage access

Tap the cloud to see active and recent transfers. Tap a book for its transfer details. Recent transfers stay in memory for this session. Pull down on **Activity** to refresh the catalog.

On a full-access phone, open **People** for invitations and devices. Open **Server** for security status, library health, sharing, **Connection** and **Keys on this phone**. Tap a status light to see what Doxa could verify. Amber means a check is unverified.

On a linked reader phone, **My profile** holds this phone’s connection and keys. Friends and Managers can also add a device to the same profile.

Under **People → View people**, the owner can review each user, change permissions across all linked phones and revoke access. **My devices** shows only devices on your profile. A revoked device keeps previously downloaded copies.

After a permission change, pull down in the library to check your access. Doxa reconnects automatically with the same reading key and shows your current role. Previous transfers and unsent edits stay paused. Start a new upload once the refreshed library shows the upload arrow.

Your **owner profile** keeps your reading history together. Personal SFTP uses it by default. Switching to Cloud Librarian or completing an authorized handoff back to SFTP keeps that same profile. If Cloud Librarian stops responding, Doxa pauses the connection until you restore access or complete the handoff.

- A **reading key** in Android Keystore signs in for everyday use. The gate limits a linked key to the configured library and profile. A plain SFTP key relies on the server to restrict file access.
- An **Owner key** can control everything the SSH account can access, including other keys. We recommend a separate account in an isolated container or VM to limit risk to unrelated files. Keep an independent administrator login. Passwords and passphrases are temporary.
- **Revocation** requires action on the server. For a lost device disable its grant first. Withdraw the corresponding SSH access and close existing sessions. See [credentials and backups](../PRIVACY.md#credentials-and-backups-on-android).

## Read on two devices

Use two devices on the same owner, Friend or Manager profile. A Friend needs an existing cloud book for this example. Upload a book from the first device. On the second, connect to the same library, refresh and tap the down arrow. Read a few pages and leave the book while connected. Open it on the first device. Doxa starts at the local position and can offer to continue from the newer one.

Doxa saves reading data locally first. Opening pulls updates, leaving sends pending changes, and a manual refresh does both. If the app stops before sending, reconnect and refresh. There is no need to leave the library open for periodic polling. A cached listing can be out of date. Check **Last updated** before assuming a missing title has been deleted.

## Understand the transfer controls

| Control | What it means |
| --- | --- |
| Up arrow | Upload a local book. To change a remembered import choice, open **Activity → Transfer preferences → Ask each time**. |
| Down arrow | Download this book to this device. The ring shows transfer progress. |
| Check mark | The book is on this device and verified against the connected library. A completed transfer can still be awaiting verification. |
| Cloud icon | Check transfers or manage the connection. **Upload only on Wi-Fi** and **Verify SFTP uploads automatically on Wi-Fi** are separate choices. |

Cloud Librarian checks size and SHA-256 on the server. Plain SFTP may need to read the whole book back to verify an upload. For a large file that can cost about as much data as downloading it again.

### One Thousand and One Books

Before activating Cloud Librarian for a personal SFTP library, reconnect and refresh. Finish transfers and pending reading or shelf changes, then disconnect and choose **Server → Sharing → Install Cloud Librarian**. The same endpoint, library and owner profile must match. After activation, use the new restricted key.

For SFTP alone, we recommend at most **1,000 live books** and one writing device at a time. Beyond that, a full catalog scan can take minutes. Use Cloud Librarian for a larger collection. The size recommendation comes from scan costs. The single-writer rule applies at every size.

Doxa pauses before uploading a batch that would take you over the limit. Duplicate files already in the library do not count. **Heed the librarian** cancels the proposed additions and keeps the local books. **Press on like the King of Thieves** allows those uploads only. A later batch or a restarted upload can ask again. You can still browse, verify and download existing books.

## Keep the right copy

- **Remove download** frees the managed copy on this device. The library keeps its copy. If the book is open, review **Close and remove**. If verification fails, reconnect and try again. Keep the local original until verification succeeds.
- **Hide** changes visibility. Another phone picks up the change when reading data for that book is refreshed. For permanent cloud deletion use Cloud Librarian. Personal SFTP can remove a verified download or hide a book. To delete a book with Cloud Librarian, long-press it, swipe the action sheet up to **Permanently delete**, then read the scope and confirm. A deletion marker prevents a stale device from bringing the book back. Personal history for the retired copy can remain on the server.
- **Connection → Disconnect** leaves the connection available for later. **Forget device key** removes Doxa’s saved key on this device. It does not revoke server access or delete the original key file. **Connection → Forget connection** leaves local files intact. When forgetting a Doxa-generated Owner key, [remove its SSH line first](ssh-management.md#forgetting-a-key-and-revoking-access).

## When the listing looks wrong

Start with a pull to refresh. If a book still looks wrong, open **Server → Library health**. Managers and reduced-access Owner phones can find **Library health** under **Activity**. Choose **Review issues** for individual problems.

| Action | When to use it |
| --- | --- |
| **Rebuild catalog** | Reconstruct the listing from the stored records and history. An incomplete scan keeps the previous catalog. Checking damaged books can require an extra download. |
| **Verify library** | Check the actual bytes without changing the library. This reads every book. Over SFTP the entire collection crosses the network. |
| **Recover as a new book** | Only when offered after inspection. Read the warning first. This starts a new history for verified bytes. It cannot restore the old notes or progress to that new history. |

If evidence conflicts, keep your local copies and the server files intact. See the [v4 storage and recovery rules](../specs/doxa-remote-v4.md) and the [remaining release checks](../roadmap.md#cloud-library-checkpoints).
