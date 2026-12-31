package io.github.fpqc.doxa

import io.github.fpqc.doxa.data.BookMetadata
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.effectiveReadingPositionModifiedTimestamp

internal fun RecentFileItem.withFreshLocalReadingPositionForCloudUpload(
    latestLocal: RecentFileItem?
): RecentFileItem {
    if (latestLocal == null || latestLocal.bookId != bookId) return this
    val latestReadingTimestamp = latestLocal.effectiveReadingPositionModifiedTimestamp()
    val currentReadingTimestamp = effectiveReadingPositionModifiedTimestamp()
    val shouldRefresh = latestLocal.lastModifiedTimestamp > lastModifiedTimestamp ||
        latestReadingTimestamp > currentReadingTimestamp
    if (!shouldRefresh) return this

    return latestLocal.copy(
        fileSize = fileSize.takeIf { it > 0L } ?: latestLocal.fileSize,
        fileContentModifiedTimestamp = maxOf(fileContentModifiedTimestamp, latestLocal.fileContentModifiedTimestamp),
        isAvailable = isAvailable || latestLocal.isAvailable,
        uriString = latestLocal.uriString ?: uriString,
        bookmarksJson = latestLocal.bookmarksJson ?: bookmarksJson,
        highlightsJson = latestLocal.highlightsJson ?: highlightsJson
    )
}

internal fun RecentFileItem.withCloudReadingPosition(remote: BookMetadata): RecentFileItem {
    return copy(
        lastChapterIndex = remote.lastChapterIndex,
        lastPage = remote.lastPage,
        lastPositionCfi = remote.lastPositionCfi,
        locatorBlockIndex = remote.locatorBlockIndex,
        locatorCharOffset = remote.locatorCharOffset,
        progressPercentage = remote.progressPercentage,
        readingPositionModifiedTimestamp = remote.effectiveReadingPositionModifiedTimestamp()
    )
}

internal fun RecentFileItem.withLocalReadingPosition(local: RecentFileItem): RecentFileItem {
    return copy(
        lastChapterIndex = local.lastChapterIndex,
        lastPage = local.lastPage,
        lastPositionCfi = local.lastPositionCfi,
        locatorBlockIndex = local.locatorBlockIndex,
        locatorCharOffset = local.locatorCharOffset,
        progressPercentage = local.progressPercentage,
        readingPositionModifiedTimestamp = local.effectiveReadingPositionModifiedTimestamp()
    )
}

internal fun RecentFileItem.withLocalStorageForCloudMetadata(local: RecentFileItem): RecentFileItem {
    return copy(
        uriString = local.uriString ?: uriString,
        isAvailable = local.isAvailable || isAvailable,
        coverImagePath = local.coverImagePath ?: coverImagePath,
        sourceFolderUri = local.sourceFolderUri ?: sourceFolderUri,
        fileSize = local.fileSize.takeIf { it > 0L } ?: fileSize,
        fileContentModifiedTimestamp = maxOf(local.fileContentModifiedTimestamp, fileContentModifiedTimestamp),
        folderTextMetadataParsed = local.folderTextMetadataParsed || folderTextMetadataParsed,
        folderCoverMetadataParsed = local.folderCoverMetadataParsed || folderCoverMetadataParsed,
        tags = local.tags
    )
}
