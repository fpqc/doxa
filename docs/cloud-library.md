# Cloud Library on Android

Doxa connects to one primary library in a dedicated folder on an SSH server you control. You can keep reading downloaded books offline. Uploads and downloads move the original files. Editing a title or author in Doxa leaves the file unchanged, so another reader can still show the original metadata.

For a folder of existing books, import them or link the folder locally. Add books to Cloud Library through Doxa. Copying a file into the server directory by hand does not add it to the catalog. Use **Search additional libraries** at the end of search results to query OPDS catalogs. These are read-only sources. Downloading a book from one gives you a local book.

## Connect a library

For step-by-step instructions, see [Set up the first Full-access key](ssh-access.md#first-phone) or [Link another phone](ssh-access.md#another-phone).

**Cloud Librarian** is the optional program that checks books and maintains your catalog over SSH. Libre includes it under the executable name `doxa-remote`. It runs when needed. Ordinary reading uses a device key. Setup uses separate credentials.

1. Tap the cloud icon and choose **SSH**. Enter host, port, SSH username and the **Absolute folder path** as seen by the account, for example `/home/reader/Books`. Use a dedicated account and an existing folder. Keep an independent backup. The root directory itself is excluded.
2. Tap **Check server**. Compare the fingerprint with a trusted copy from the server. If it differs, stop and check the server and account.
3. **Existing library** — choose **Link device**. Enter the library UUID from `library.json` and the full installed path ending in `/doxa-remote`, or select the SFTP-only option for a dedicated SFTP account. Use **Trust and generate device key**. If you need Doxa to inspect the installation, use **Set up server** instead.
4. **New library** — choose **Set up server** with an empty folder. Authenticate using Android’s secure screen lock or strong biometrics and provide a setup password or Full-access key. Review the creation and installation request. Choose **Continue with SFTP** if offered and wanted. After setup, select **Generate device key** in **Manage access**.
5. Copy the entire public line. Have the server owner review it and add it as one line to the correct SSH account’s `authorized_keys`. Keep the restrictions and command intact. Tap **Verify device access**. The device signs in again using its own key before the library starts transferring books.

A Cloud Librarian device line limits commands to the specified library. On plain SFTP the account controls file access. Use an account restricted to the intended files by the server, with its SSH authorization configuration outside the writable area. Use one writing device at a time. If switching from SFTP to Cloud Librarian, replace the old SFTP grant. Doxa will not silently fall back to that key.

### Manage access

- **Device key** is generated in Android Keystore. After verification Doxa uses it to reconnect without asking for a password. For an older installation, forget the disabled imported key and link a new device key. Keep a separate way to administer the account.
- **Full-access key** can control everything the SSH account can access, including other keys. Generate and save a dedicated key or provide an RSA or P-256 file. A generated key needs its own public line installed before use. Saving an import requires explicit consent. Keep the original key file safe. Passwords and passphrases are temporary.
- **Revocation** requires removing the correct public line on the server and closing existing sessions. Forgetting a key on the phone permanently removes the local copy. It cannot remove keys from another device. See [credentials and backups](../PRIVACY.md#credentials-and-backups-on-android).

## Read on two devices

Upload a book from the first device. On the second, connect to the same library, refresh and tap the down arrow. Read a few pages and leave the book while connected. Open it on the first device. Doxa starts at the local position and can offer to continue from the newer one.

Doxa saves reading data locally first. Opening pulls updates, leaving sends pending changes, and a manual refresh does both. If the app stops before sending, reconnect and refresh. There is no need to leave the library open for periodic polling. A cached listing can be out of date. Check **Last updated** before assuming a missing title has been deleted.

## Understand the transfer controls

| Control | What it means |
| --- | --- |
| Up arrow | Upload a local book. To change a remembered import choice, open **Library details → Ask again when adding books**. |
| Down arrow | Download this book to this device. The ring shows transfer progress. |
| Check mark | The book is on this device and verified against the connected library. A completed transfer can still be awaiting verification. |
| Cloud icon | Check transfers or manage the connection. **Upload only on Wi-Fi** and **Verify SFTP uploads automatically on Wi-Fi** are separate choices. |

Cloud Librarian checks size and SHA-256 on the server. Plain SFTP may need to read the whole book back to verify an upload. For a large file that can cost about as much data as downloading it again.

### One Thousand and One Books

For SFTP alone, we recommend at most **1,000 live books** and one writing device at a time. Beyond that, a full catalog scan can take minutes. Use Cloud Librarian for a larger collection. The size recommendation comes from scan costs. The single-writer rule applies at every size.

Doxa pauses before uploading a batch that would take you over the limit. Duplicate files already in the library do not count. **Heed the librarian** cancels the proposed additions and keeps the local books. **Press on like the King of Thieves** allows those uploads only. A later batch or a restarted upload can ask again. You can still browse, verify and download existing books.

## Keep the right copy

- **Remove download** frees the managed copy on this device. The library keeps its copy. If the book is open, review **Close and remove**. If verification fails, reconnect and try again. Keep the local original until verification succeeds.
- **Hide** changes visibility. To delete a book, long-press it, swipe the action sheet up to **Permanently delete**, then read the scope and confirm. A deletion marker can remain so a stale device cannot bring the book back.
- **Disconnect and keep profile** leaves the connection available for later. **Forget device key** removes Doxa’s saved key on this device. It does not revoke server access or delete the original key file. **Forget connection and keep files** leaves local files intact.

## When the listing looks wrong

Start with a pull to refresh. If a book still looks wrong, open **Library details**.

| Action | When to use it |
| --- | --- |
| **Rebuild catalog** | Reconstruct the listing from the stored records and history. An incomplete scan keeps the previous catalog. Checking damaged books can require an extra download. |
| **Verify library** | Check the actual bytes without changing the library. This reads every book. Over SFTP the entire collection crosses the network. |
| **Recover as a new book** | Only when offered after inspection. Read the warning first. This starts a new history for verified bytes. It cannot restore the old notes or progress to that new history. |

If evidence conflicts, keep your local copies and the server files intact. See the [recovery evidence](../tools/doxa-remote/STAGE-4.md) and [v3 contract](specs/doxa-remote.md). Old v1 and v2 upgrade instructions do not apply. Sharing and separate reader profiles are planned for [1.0](roadmap.md#cloud-library-checkpoints).
