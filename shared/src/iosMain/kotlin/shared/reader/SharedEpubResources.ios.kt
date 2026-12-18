package io.github.fpqc.doxa.shared.reader

import io.github.fpqc.doxa.shared.ios.IosEpubResourceStore

internal actual fun resolveSharedEpubResourceBytes(source: String): ByteArray? {
    val reference = parseSharedEpubResourceUrl(source) ?: return null
    return IosEpubResourceStore.bytesFor(reference.bookId, reference.entryPath)
}
