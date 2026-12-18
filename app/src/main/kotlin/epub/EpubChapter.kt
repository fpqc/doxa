package io.github.fpqc.doxa.epub

import io.github.fpqc.doxa.shared.reader.MobileEpubChapter
import io.github.fpqc.doxa.shared.reader.plainTextCharacterCount as sharedPlainTextCharacterCount

typealias EpubChapter = MobileEpubChapter

fun EpubChapter.plainTextCharacterCount(): Int =
    sharedPlainTextCharacterCount()
