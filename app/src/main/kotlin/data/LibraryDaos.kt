package io.github.fpqc.doxa.data

import androidx.room.Dao
import androidx.room.MapColumn
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ShelfDao {
    // SQLite REPLACE deletes the parent and cascades through its memberships.
    @Upsert
    suspend fun insertShelf(shelf: ShelfEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookShelfCrossRefs(crossRefs: List<BookShelfCrossRef>)

    @Query("SELECT * FROM shelves WHERE isDeleted = 0 ORDER BY name ASC")
    fun getAllActiveShelves(): Flow<List<ShelfEntity>>

    @Query("SELECT * FROM shelves WHERE isSmart = 0")
    suspend fun getAllUserShelvesForSync(): List<ShelfEntity>

    // Read only IDs. A manual shelf can be empty or retired, so load its row separately.
    @Query("""
        SELECT refs.shelfId, refs.bookId FROM book_shelf_cross_ref AS refs
        JOIN shelves ON shelves.id = refs.shelfId
        WHERE shelves.isSmart = 0
        ORDER BY refs.rowid
    """)
    suspend fun getUserShelfMembers(): Map<@MapColumn(columnName = "shelfId") String,
        Set<@MapColumn(columnName = "bookId") String>>

    @Query("SELECT * FROM book_shelf_cross_ref")
    fun getAllBookShelfCrossRefs(): Flow<List<BookShelfCrossRef>>

    @Query("DELETE FROM book_shelf_cross_ref WHERE shelfId = :shelfId AND bookId IN (:bookIds)")
    suspend fun removeBooksFromShelf(shelfId: String, bookIds: List<String>)

    @Query("DELETE FROM book_shelf_cross_ref WHERE bookId IN (:bookIds)")
    suspend fun removeBooksFromAllShelves(bookIds: List<String>)

    @Query("UPDATE shelves SET updatedAt = :timestamp WHERE id = :shelfId")
    suspend fun touchShelf(shelfId: String, timestamp: Long)

    @Query("UPDATE shelves SET isDeleted = 1, updatedAt = :timestamp WHERE id = :shelfId")
    suspend fun markShelfAsDeleted(shelfId: String, timestamp: Long)

    @Query("UPDATE shelves SET name = :newName, updatedAt = :timestamp WHERE id = :shelfId")
    suspend fun updateShelfName(shelfId: String, newName: String, timestamp: Long)

    @Query("SELECT * FROM shelves WHERE id = :shelfId")
    suspend fun getShelfById(shelfId: String): ShelfEntity?

    @Query("DELETE FROM book_shelf_cross_ref WHERE shelfId = :shelfId")
    suspend fun clearBooksFromShelf(shelfId: String)

    @Query("SELECT * FROM book_shelf_cross_ref WHERE shelfId = :shelfId")
    suspend fun getCrossRefsForShelf(shelfId: String): List<BookShelfCrossRef>

    @Query("DELETE FROM book_shelf_cross_ref")
    suspend fun clearAllBookShelfCrossRefs()

    @Query("DELETE FROM shelves")
    suspend fun clearAll()
}

@Dao
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: TagEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTags(tags: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertBookTagCrossRefs(crossRefs: List<BookTagCrossRef>)

    @Query("SELECT id FROM tags WHERE id = :tagId")
    suspend fun getTagId(tagId: String): String?

    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun getAllTags(): Flow<List<TagEntity>>

    /** Snapshot for name lookups (tag dedupe); kept separate from the observed flow. */
    @Query("SELECT * FROM tags")
    suspend fun getAllTagsOnce(): List<TagEntity>

    @Query("SELECT * FROM book_tag_cross_ref")
    fun getAllBookTagCrossRefs(): Flow<List<BookTagCrossRef>>

    @Query("SELECT COUNT(*) FROM tags")
    suspend fun getTagCount(): Int

    @Query("DELETE FROM book_tag_cross_ref WHERE tagId = :tagId AND bookId = :bookId")
    suspend fun removeTagFromBook(tagId: String, bookId: String)

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun deleteTag(tagId: String)

    @Query("DELETE FROM book_tag_cross_ref")
    suspend fun clearAllBookTagCrossRefs()

    @Query("DELETE FROM tags")
    suspend fun clearAll()
}
