# Cloud Library on Android

Doxa connects to one primary library in a dedicated folder on an SSH server you control. You can keep reading downloaded books offline. Uploads and downloads move the original files. Editing a title or author in Doxa leaves the file unchanged, so another reader can still show the original metadata.

For a folder of existing books, import them or link the folder locally. Add books to Cloud Library through Doxa. Copying a file into the server directory by hand does not add it to the catalog. Use **Search additional libraries** at the end of search results to query OPDS catalogs. These are read-only sources. Downloading a book from one gives you a local book.

## Connect a test library

The current pre-release build can remember an imported SSH key for routine access. Use a dedicated test account and key. The [release sign-in requirements](specs/doxa-remote-v4.md#key-provisioning) call for a separate restricted device key before 1.0.

1. Create a dedicated directory on the server. For a first test, use an empty directory. Keep a separate backup of any books you care about.
2. Tap the cloud icon and choose **SSH**. Enter the host, port, SSH username and **Absolute folder path** as seen by that account, for example `/home/reader/Books`. **Check server** needs a valid port and a path starting with `/`. The root directory itself is excluded.
3. Compare the fingerprint with a trusted copy from the server before choosing **Trust and connect**. If it differs, stop and check the server and account.
4. Choose **Password** for this session or **SSH key**. For a supported RSA or P-256 key, the app uses the passphrase during import and can keep the key in Android Keystore. Keep your original key file. [Credential and backup details](../PRIVACY.md#credentials-and-backups-on-android).
5. Review each request to create a library or install the helper. Libre can install the bundled `doxa-remote` helper with your approval. It runs over SSH when needed. In SFTP-only mode, use one writing device at a time, including when saving reading data. Installing the helper later keeps the same v3 books and history.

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

The helper checks size and SHA-256 on the server. Plain SFTP may need to read the whole book back to verify an upload. For a large file that can cost about as much data as downloading it again.

## Keep the right copy

- **Remove download** frees the managed copy on this device. The library keeps its copy. If the book is open, review **Close and remove**. If verification fails, reconnect and try again. Keep the local original until verification succeeds.
- **Hide** changes visibility. To delete a book, long-press it, swipe the action sheet up to **Permanently delete**, then read the scope and confirm. A deletion marker can remain so a stale device cannot bring the book back.
- **Disconnect and keep profile** leaves the connection available for later. **Delete saved SSH key** removes Doxa’s saved key on this device. It does not revoke server access or delete the original key file. **Forget connection and keep files** leaves local files intact.

## When the listing looks wrong

Start with a pull to refresh. If a book still looks wrong, open **Library details**.

| Action | When to use it |
| --- | --- |
| **Rebuild catalog** | Reconstruct the listing from the stored records and history. An incomplete scan keeps the previous catalog. Checking damaged books can require an extra download. |
| **Verify library** | Check the actual bytes without changing the library. This reads every book. Over SFTP the entire collection crosses the network. |
| **Recover as a new book** | Only when offered after inspection. Read the warning first. This starts a new history for verified bytes. It cannot restore the old notes or progress to that new history. |

If evidence conflicts, keep your local copies and the server files intact. See the [recovery evidence](../tools/doxa-remote/STAGE-4.md) and [v3 contract](specs/doxa-remote.md). Old v1 and v2 upgrade instructions do not apply. Sharing and separate reader profiles are planned for [1.1](roadmap.md).
