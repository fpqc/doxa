# Cloud Library glossary

## Your library

| Term | What it means |
| --- | --- |
| Cloud Library | Your collection on an SSH server you control. You can keep reading downloaded books offline. |
| Cloud Librarian | The program Doxa runs on your server to check transfers, manage the catalog and control access. |
| Personal SFTP | File transfers without Cloud Librarian. Use one writing device at a time. Sharing and QR enrollment require Cloud Librarian. |
| Profile | One reader’s positions, notes, bookmarks, hidden books and shelves. Devices on the same profile share a history. |
| Verified | Doxa confirmed that the managed copy matches the remote book. A finished transfer can still be waiting for verification. |

## People and devices

| Term | What it means |
| --- | --- |
| Owner | The person who controls the SSH account. Full SSH access lets a phone change that account’s access as well as manage books. |
| Library access only | An Owner’s additional phone can manage the books and use the owner profile without full SSH access. |
| Manager | A reader who can also upload, edit shared metadata and permanently delete books for everyone. |
| Friend | A reader with a private reading history shared across personal devices. |
| Guest | A reader who can download books. Reading data stays on the device. |
| Permission | The role assigned to a person. Changing it affects every linked device for that person. |
| Grant | One device’s authorization for a profile. Revoking it stops that device’s reading access. |

## Signing in

| Term | What it means |
| --- | --- |
| Setup credential | The temporary way into setup. An existing SSH key file or password can remain valid outside Doxa. |
| Owner key | A key generated on this phone for full access to the server account. Revoking a reading grant leaves this access in place. |
| Reading key | A separate phone-generated key used for everyday library access. The server restricts it to a library and profile. |
| SSH key utility | The program Doxa can install with approval to make a reviewed change to the account’s authorized public keys. |
| Invitation | A short-lived QR exchange. A reading invitation needs one scan. Full SSH access needs a return scan and approval. |

## Removing access or books

**Disconnect** pauses access while keeping the connection. **Forget connection** removes the saved connection from the phone. **Revoke** withdraws access on the server. Revocation cannot erase a downloaded book. If an Owner device is lost, also [withdraw its SSH access](../guides/ssh-management.md).

**Remove download** frees the local copy. **Hide** changes what you see. **Permanently delete** retires the book for everyone. Review the scope before confirming.

[Set up a phone](../guides/ssh-access.md) · [Use Cloud Library](../guides/cloud-library.md) · [Manage access](../guides/ssh-management.md)
