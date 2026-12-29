package io.github.fpqc.doxa.cloudlibrary.v3

const val SFTP_BOOK_LIMIT = 1_000

/** Count live content identities, never local rows, historical generations or retries. */
fun needsSftpSizeWarning(mode: Mode, liveHashes: Set<String>, pendingHashes: Collection<String>): Boolean {
    if (mode != Mode.SFTP) return false
    val added = mutableSetOf<String>()
    for (hash in pendingHashes) {
        if (hash !in liveHashes && added.add(hash) && added.size > SFTP_BOOK_LIMIT - liveHashes.size)
            return true
    }
    return false
}

class SftpSizeWarning : java.io.IOException(
    "Adding these books would exceed the SFTP-only recommendation of 1,000 books. Review the upload or install Cloud Librarian."
)
