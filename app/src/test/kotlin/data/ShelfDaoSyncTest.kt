package io.github.fpqc.doxa.data

import androidx.room.Room
import io.github.fpqc.doxa.FileType
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ShelfDaoSyncTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: ShelfDao

    private val membershipReads = AtomicInteger()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java
        ).allowMainThreadQueries().setQueryCallback({ sql, _ ->
            if (sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                sql.contains("book_shelf_cross_ref", ignoreCase = true)) membershipReads.incrementAndGet()
        }, Executor { it.run() }).build()
        dao = db.shelfDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `sync shelf query includes manual tombstones but excludes smart shelves`() = runTest {
        dao.insertShelf(ShelfEntity("manual", "Manual", createdAt = 1L, updatedAt = 1L))
        dao.insertShelf(ShelfEntity("deleted", "Deleted", createdAt = 2L, updatedAt = 2L, isDeleted = true))
        dao.insertShelf(ShelfEntity("smart", "Smart", isSmart = true, createdAt = 3L, updatedAt = 3L))

        assertEquals(listOf("deleted", "manual"), dao.getAllUserShelvesForSync().map { it.id }.sorted())
    }

    @Test
    fun `touch shelf advances the timestamp used by shelf sync`() = runTest {
        dao.insertShelf(ShelfEntity("manual", "Manual", createdAt = 1L, updatedAt = 1L))

        dao.touchShelf("manual", 9L)

        assertEquals(9L, dao.getShelfById("manual")!!.updatedAt)
    }

    @Test fun batchedMembershipPreservesEmptyAndRetiredShelvesAndExcludesSmartShelves() = runTest {
        val book = RecentFileItem("b", null, FileType.EPUB, "book.epub", 1L, isAvailable = false)
        db.recentFileDao().insertOrUpdateFile(book.toRecentFileEntity())
        repeat(100) { n ->
            dao.insertShelf(ShelfEntity("s$n", "Books $n", isSmart = n == 99,
                createdAt = 1L, updatedAt = 1L, isDeleted = n == 98))
        }
        dao.insertBookShelfCrossRefs((1..99).map { BookShelfCrossRef("b", "s$it", 1L) })
        val baseline = membershipReads.get()
        val before = dao.manualShelfSnapshot()
        assertEquals(1, membershipReads.get() - baseline)
        assertEquals(99, before.rows.size)
        assertEquals(before.rows.keys, before.members.keys)
        assertEquals(emptySet<String>(), before.members["s0"])
        assertEquals(setOf("b"), before.members["s98"])
        assertEquals(null, before.members["s99"])
        dao.removeBooksFromShelf("s1", listOf("b"))
        val after = dao.manualShelfSnapshot()
        assertEquals(2, membershipReads.get() - baseline)
        assertEquals(emptySet<String>(), after.members["s1"])
        assertEquals(setOf("b"), before.members["s1"])
    }
}
