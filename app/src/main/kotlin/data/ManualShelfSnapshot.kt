package io.github.fpqc.doxa.data

internal data class ManualShelfSnapshot(
    val rows: Map<String, ShelfEntity>,
    val members: Map<String, Set<String>>,
)

/** Call inside the caller's Room transaction so membership and shelf rows agree. */
internal suspend fun ShelfDao.manualShelfSnapshot(): ManualShelfSnapshot {
    val rows = getAllUserShelvesForSync().associateBy { it.id }
    val members = if (rows.isEmpty()) emptyMap() else getUserShelfMembers()
    return ManualShelfSnapshot(rows, rows.keys.associateWith { members[it].orEmpty() })
}
