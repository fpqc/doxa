package io.github.fpqc.doxa.shared

fun cloudFolderOutboxOperationId(
    operation: CloudFolderSyncOperation,
    accountId: String,
    rootId: String,
): String {
    val material = listOf(
        accountId,
        rootId,
        operation.nodeId,
        operation.kind.name,
        operation.direction.name,
        operation.relativePath,
        operation.previousRelativePath.orEmpty(),
        operation.revision.toString(),
        operation.sourceNodeId.orEmpty(),
    ).joinToString("\u0000")
    return "folder_op_${localFolderSyncSha256Hex(material).take(32)}"
}

/**
 * Port of `CloudFolderSyncRepository.reconcileConflicts`
 * (app/.../data/CloudFolderSyncRepository.kt:880-939): existing choices
 * survive only when the exact conflict payload and revision triple still
 * match; changed bytes reset the decision to DEFER. An empty plan clears.
 */
fun reconcileCloudFolderConflicts(
    plan: CloudFolderSyncPlan,
    stored: List<CloudFolderConflictRecord>,
    nowMillis: Long,
): List<CloudFolderConflictRecord> {
    if (plan.conflicts.isEmpty()) return emptyList()
    val existing = stored.associateBy(CloudFolderConflictRecord::conflictId)
    return plan.conflicts.distinctBy(CloudFolderConflict::conflictId).map { conflict ->
        val old = existing[conflict.conflictId]
        val sameSnapshot = old != null &&
            old.baseRevision == plan.baseRevision &&
            old.localRevision == plan.localRevision &&
            old.remoteRevision == plan.remoteRevision &&
            old.conflict == conflict
        CloudFolderConflictRecord(
            conflict = conflict,
            baseRevision = plan.baseRevision,
            localRevision = plan.localRevision,
            remoteRevision = plan.remoteRevision,
            resolution = if (sameSnapshot) old!!.resolution else CloudFolderConflictResolution.DEFER,
            createdAt = if (sameSnapshot) old!!.createdAt else nowMillis,
            updatedAt = if (sameSnapshot) old!!.updatedAt else nowMillis,
        )
    }
}

/**
 * Port of the worker's resolution pick
 * (app/.../CloudFolderSyncWorker.kt:1532-1538): a stored non-DEFER choice
 * wins, otherwise the deterministic type default applies. Sync never stalls
 * waiting on a manual choice.
 */
fun cloudFolderResolutionsForPlan(
    plan: CloudFolderSyncPlan,
    stored: List<CloudFolderConflictRecord>,
): Map<String, CloudFolderConflictResolution> {
    val byId = stored.associateBy(CloudFolderConflictRecord::conflictId)
    return plan.conflicts.associate { conflict ->
        val kept = byId[conflict.conflictId]?.resolution
            ?.takeUnless { it == CloudFolderConflictResolution.DEFER }
        conflict.conflictId to (kept ?: conflict.type.defaultResolution())
    }
}

fun shouldPullCloudFolderRoot(
    isDeleted: Boolean,
    isIncluded: Boolean,
    hasBinding: Boolean,
): Boolean = !isDeleted && isIncluded && hasBinding

fun isValidCloudFolderManifest(manifest: CloudFolderManifest): Boolean =
    manifest.validationIssues().isEmpty()

/** Publish-safety compare: only logical root metadata, never revisions/stats. */
fun cloudFolderRootsEquivalentForPublish(
    first: CloudFolderRoot,
    second: CloudFolderRoot,
): Boolean = first.rootId == second.rootId &&
    first.name.trim() == second.name.trim() &&
    first.isDeleted == second.isDeleted &&
    first.createdAt == second.createdAt &&
    first.createdByDeviceId == second.createdByDeviceId

fun shouldQueueCloudFolderPullAfterRemoteChange(
    hasCloudToLocalOperations: Boolean,
    isSelected: Boolean,
    hasBinding: Boolean,
    isSignedIn: Boolean,
    syncEnabled: Boolean,
): Boolean = hasCloudToLocalOperations && isSelected && hasBinding && isSignedIn && syncEnabled

/**
 * Whether a pull result can honestly satisfy an in-flight materialization.
 * Port of Android `CloudFolderSyncWorker.resumePendingMaterialization`
 * (app/src/main/kotlin/CloudFolderSyncWorker.kt:906-935): the
 * remote manifest must be at or beyond the pending revision, and at the same
 * revision both payloads must hash identically so a rewritten history is not
 * mistaken for the transfer that was interrupted.
 */
fun canResumeCloudFolderMaterialization(
    remote: CloudFolderManifest?,
    pending: CloudFolderManifest,
): Boolean {
    if (remote == null) return false
    if (remote.revision < pending.revision) return false
    if (remote.revision != pending.revision) return true
    return cloudFolderManifestSha256Hex(encodeCloudFolderManifest(remote)) ==
        cloudFolderManifestSha256Hex(encodeCloudFolderManifest(pending))
}
