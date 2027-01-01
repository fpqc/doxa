package io.github.fpqc.doxa.shared

/** Stable identity for locally registered folders, including restored preferences. */
fun cloudFolderRootId(stableSeed: String): String =
    "folder_root_${localFolderSyncSha256Hex(stableSeed.trim()).take(32)}"
