package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.RemoteProvider

/** A connected app session always has a bound reader, including a guest.
 * The internal SFTP transport handles shared records only. */
interface ProfileProvider : RemoteProvider {
    val profileReader: ProfileReader
}
