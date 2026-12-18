package io.github.fpqc.doxa.desktop

import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.reader.SharedEpubBook
import io.github.fpqc.doxa.shared.reader.SharedJvmBookLoader
import java.io.File

object DesktopEpubLoader {
    fun load(file: File): SharedEpubBook {
        return SharedJvmBookLoader.load(file, FileType.EPUB)
    }
}
