# Doxa privacy policy

Updated December 29, 2026

[Doxa](https://github.com/fpqc/doxa) is a reader you can use without a Doxa account. You can open and read local books offline. The project does not operate a central library, sell reading data, serve ads, or receive automatic usage analytics or crash reports from the reader.

This policy covers the Doxa builds from this repository. Features vary by platform and edition. The Android details below apply to Libre and OSS.

## What stays on your device

Doxa keeps the files you import or download, library records, covers, shelves, tags, reading and listening positions, bookmarks, highlights, notes, and preferences. It can also store search indexes, page layouts, extracted text, generated speech, and AI results. These records can reveal what you read and include text from your books.

When you link a folder, Doxa can scan it again in the background. With folder metadata saving enabled, it writes reading data alongside the books in `DoxaSyncData` or an existing `EpistemeSyncData` folder. Anyone who can read that folder may see those records. A folder provider may copy them to another device or service.

## When information leaves your device

- **Cloud Library.** When you connect your own SSH/SFTP server, it receives connection and authentication requests. Uploading sends the original file, its name and metadata, and any cover. If you remember an upload choice, later imports can upload automatically. Opening, leaving or refreshing a cloud book can exchange reading positions, bookmarks, annotations, visibility, shelf names and membership, metadata edits, and identifiers for the library, profile, book, events and app installation. Pending changes can retry later. With your approval Doxa can install Cloud Librarian at `~/.local/lib/doxa-remote/gate` on that account. Anyone with access to the underlying server files can read the books and records, including reading data.
- **Catalogs and downloads.** Browsing or searching an OPDS catalog can send queries, login details, and requests for listings, covers, and books to the catalog and its download hosts. Examples include Project Gutenberg and Standard Ebooks. Downloading fonts or the speech bubble detection model contacts Google Fonts or Hugging Face.
- **Read Aloud.** Your selected speech engine receives text to speak. It may use a network service. Online voices can send passages, voice settings, and authentication details to providers such as Google Gemini or Fish Audio. Preparing audio ahead of playback can send text you have not heard yet.
- **AI features.** Dictionary, summary, and recap requests can send selected text, surrounding passages, chapter content, or page images with the prompt and your API credentials to the selected provider, such as Google Gemini or Groq.
- **Other apps and websites.** Looking up, translating, copying, sharing, or exporting can make selected text, images, or files available to the clipboard, another app, a website, or a location you choose. Opening a link, including this policy, contacts its host.

Network services can see your IP address and request details. Their operators control their own logs, retention, and use of the information they receive. For offline reading, use local files and an offline speech engine, and leave online services disconnected.

## Credentials and backups on Android

When you scan a Cloud Library code, Doxa asks for camera access. It processes the frames on your device without saving or sending images.

**Linking your own phones.** The one-time device invitation contains the SSH address, account, server fingerprint, folder and library identifiers, and a temporary one-use SSH private key. Show it only to a device you control. Doxa contacts your server after you request a link. The new device shares the same reading history and user permissions. Friends and Managers can link more devices. Managers can delete shared books. Each phone keeps its own permanent private key.

**Adding a reader.** The owner phone sends the selected name, profile, role and temporary public key to the server. A reader invitation includes the connection details, profile identifiers, role and a temporary one-use private key. Anyone who obtains the code can claim it first. Show it only to the intended reader. On joining, the phone sends its device name and permanent public key to the server. Doxa does not save the scannable code or transfer the permanent private key.

Guest reading data stays on the device. Friends and Managers can sync reading data to a separate profile. A Manager can also change shared book information or delete books for everyone. An administrator with access to the server files can read synced personal data.

With QR linking enabled, Cloud Librarian manages temporary and linked public keys in a marked section of `~/.ssh/authorized_keys` on your server. The server stores reader names, roles and access revisions, the device name you choose, public keys and fingerprints, invitation and grant identifiers, profile, approval state and operation times. Unused codes expire after ten minutes. Cloud Librarian removes expired temporary keys on the next enrollment operation. Receipts can remain after an invitation expires or a device loses access. Closing the QR screen or forgetting a request locally does not cancel a server invitation.

Doxa stores a Cloud Library connection profile and generates a device key in Android Keystore for routine SSH sign-in. The server receives the public key, which identifies an installation. Android generates a separate hardware-backed Owner key for each enrolled owner phone. For Owner enrollment a selected or pasted SSH key and its passphrase are temporary setup credentials. Doxa can use that login once to register the phone’s new public key. It does not save the setup key or passphrase. The original file stays unchanged. You may separately approve removal of the matching public entry from the server. Copying a public key line places that line on the system clipboard. **Save public key (.pub)** writes the public line to the document provider you choose. A restricted line can include server paths, profile and device identifiers.

**Owner access.** Owner invitation and request codes can include the server address, account, host fingerprint, folder, library and profile identifiers, device labels, grant identifiers, public keys, times and signatures. These codes contain no private key. With your approval, Doxa can add an Owner public key outside the managed section on the server. This allows commands as the SSH account. Revoking a reading grant alone leaves SSH access in place.

**SSH passwords.** Doxa does not keep your setup password. If you ask Android to save it, the selected password manager receives the password and an identifier containing the SSH username, host, port and server key fingerprint. **Fill with Android** requests a password for that same identifier. To remove a saved password, use your password manager. **Personal SFTP only.** If you choose to remember a key file, Doxa keeps permission to read it, its document reference, a file digest and the connection it belongs to. It reopens the original on reconnect. Doxa does not save the private key or passphrase. For a passphrase, Android Password Manager receives the passphrase and a separate identifier derived from the connection and file digest. Removing the preference does not delete the file, remove the password manager entry or edit SSH access on the server.

Forgetting a Doxa-generated Owner key removes its exact public line from the server with your approval, or asks you to confirm you already checked its absence. Doxa then deletes the local key and its paired reading key. Other logins, existing sessions and device grants are separate. For a Cloud Librarian device, disable its grant on the server first. Withdraw the corresponding SSH access and close active sessions. Copies already downloaded to a device remain there. See [SSH access and lost devices](docs/ssh-access.md#troubleshooting).

On Android, Doxa encrypts saved AI provider keys, OPDS catalogs (including login details and addresses), and OPDS stream page templates with keys in Android Keystore. Doxa decrypts those details in memory when needed. Use trusted catalogs over HTTPS and avoid secrets in URLs. Stream page templates stay in device-local storage excluded from backup. The library still stores book identifiers supplied by catalogs, which can themselves be URLs. You may need to reconnect after restoring a backup.

Earlier Android versions of Doxa saved catalogs in plain text and stream page templates in the library database. Doxa migrates them on startup and retries on access. If migration fails, the old values can remain on the device. Updating Doxa cannot remove earlier copies from existing backups.

If Android backup is enabled, your backup provider may receive the library database, reading history, annotations, selected preferences, custom fonts, and textures. Doxa excludes its private book and audiobook directories, Cloud Library credentials, AI key preferences, and OPDS catalog preferences from Android cloud backup. Android device-to-device transfer can also copy private books, audiobooks, and metadata backups.

## Removing data and getting help

**Remove download** keeps the remote book. Hiding a book keeps its data. To delete a cloud book, review the scope shown under **Permanently delete** and confirm it. Remote transaction records, deletion markers and personal history for the retired book can remain. Disconnecting a server does not erase it.

Clearing app storage or uninstalling removes app-private data on that device. Separately manage linked folders, exports, remote copies, and backups. Keep copies of important books, reading data, and original keys before clearing storage.

For questions, contact the Doxa maintainers through [fpqc/doxa on GitHub](https://github.com/fpqc/doxa/issues). **Issues are public.** Review logs, screenshots, and diagnostics before sharing them. Remove credentials, private paths, server details, book content, and identifying information. Describe sensitive problems without posting the data itself.
