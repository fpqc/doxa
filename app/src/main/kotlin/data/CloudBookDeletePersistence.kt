package io.github.fpqc.doxa.data

import androidx.room.Entity
import androidx.room.Index

/** Retained for Room schema compatibility only. No worker reads this table. */
@Entity(
    tableName = "cloud_book_delete_intents",
    primaryKeys = ["accountId", "bookId"],
    indices = [
        Index(value = ["accountId", "state", "requestedAt"]),
    ],
)
data class CloudBookDeleteIntentEntity(
    val accountId: String,
    val bookId: String,
    val type: String?,
    val requestedAt: Long,
    val state: String = "PENDING",
    val lastError: String? = null,
    val localClaimed: Boolean = false,
    val claimedLocalLastModifiedTimestamp: Long? = null,
    val claimedLocalTimestamp: Long? = null,
    val claimedLocalFileContentModifiedTimestamp: Long? = null,
    val claimedLocalFileSize: Long? = null,
    val claimedLocalUriString: String? = null,
)
