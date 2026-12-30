package io.github.fpqc.doxa.paginatedreader.data

import androidx.room.Room
import io.github.fpqc.doxa.paginatedreader.Page
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BookCacheDaoTest {

    private lateinit var db: BookCacheDatabase
    private lateinit var dao: BookCacheDao

    @Before
    fun setUp() = runTest {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            BookCacheDatabase::class.java
        ).allowMainThreadQueries().build()
        dao = db.bookCacheDao()
        dao.ensureCurrentBook("book")
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun singleChunkReusesRoomPayloadAndSplitChunksStayOrdered() {
        val bytes = byteArrayOf(3, 2, 1, 0)
        org.junit.Assert.assertSame(bytes, bytes.cacheSlice(0, 4))
        org.junit.Assert.assertSame(bytes, listOf(bytes).joinCacheChunks())
        val parts = listOf(bytes.cacheSlice(0, 3), bytes.cacheSlice(3, 4))
        assertArrayEquals(byteArrayOf(0), parts.last())
        assertArrayEquals(bytes, parts.joinCacheChunks())
        assertEquals(0, emptyList<ByteArray>().joinCacheChunks().size)
    }

    @Test
    fun `processed chapters round trip empty and chunked proto payloads`() = runTest {
        val largePayload = ByteArray(950 * 1024) { index -> (index % 251).toByte() }
        val chapters = listOf(
            ProcessedChapter(
                bookId = "book",
                chapterIndex = 0,
                contentBlocksProto = ByteArray(0),
                estimatedPageCount = 1
            ),
            ProcessedChapter(
                bookId = "book",
                chapterIndex = 1,
                contentBlocksProto = largePayload,
                estimatedPageCount = 12
            )
        )

        dao.insertProcessedChapters(chapters)

        for (chapter in chapters) {
            assertEquals(true, dao.hasProcessedChapter("book", chapter.chapterIndex, chapter.styleConfigHash))
        }
        val empty = dao.getProcessedChapter("book", 0)!!
        val large = dao.getProcessedChapter("book", 1)!!
        assertEquals(1, empty.estimatedPageCount)
        assertEquals(0, empty.contentBlocksProto.size)
        assertEquals(12, large.estimatedPageCount)
        assertArrayEquals(largePayload, large.contentBlocksProto)
    }

    @Test
    fun `processed chapters are isolated by style config hash`() = runTest {
        val firstPayload = ByteArray(950 * 1024) { 1 }
        val secondPayload = byteArrayOf(2, 3, 4)

        dao.insertProcessedChapters(
            listOf(
                ProcessedChapter(
                    bookId = "book",
                    chapterIndex = 0,
                    contentBlocksProto = firstPayload,
                    estimatedPageCount = 10,
                    styleConfigHash = 111
                )
            )
        )
        dao.insertProcessedChapters(
            listOf(
                ProcessedChapter(
                    bookId = "book",
                    chapterIndex = 0,
                    contentBlocksProto = secondPayload,
                    estimatedPageCount = 2,
                    styleConfigHash = 222
                )
            )
        )

        assertEquals(true, dao.hasProcessedChapter("book", 0, 111))
        assertEquals(false, dao.hasProcessedChapter("book", 0, 999))
        assertEquals(false, dao.hasProcessedChapter("other", 0, 111))
        val firstCached = dao.getProcessedChapter("book", 0, 111)!!
        val secondCached = dao.getProcessedChapter("book", 0, 222)!!
        assertEquals(111, firstCached.styleConfigHash)
        assertEquals(222, secondCached.styleConfigHash)
        assertArrayEquals(firstPayload, firstCached.contentBlocksProto)
        assertArrayEquals(secondPayload, secondCached.contentBlocksProto)
    }

    @Test
    fun `delete and clear operations remove book chapters anchors and configuration cache`() = runTest {
        dao.insertProcessedBook(ProcessedBook("book", LATEST_PROCESSING_VERSION, 10))
        dao.insertProcessedChapters(
            listOf(ProcessedChapter("book", 0, byteArrayOf(1, 2, 3), estimatedPageCount = 2))
        )
        dao.insertAnchorIndices(listOf(AnchorIndexEntry("book", "anchor", 0, 99)))
        dao.insertConfigurationCache(ConfigurationCache("book", configHash = 123, chapterPageCounts = "0:2"))
        dao.insertPageCache(
            PageCacheEntry(
                bookId = "book",
                configHash = 123,
                chapterIndex = 0,
                processingVersion = LATEST_PROCESSING_VERSION,
                pageCacheVersion = LATEST_PAGE_CACHE_VERSION,
                contentVersion = 456,
                pageCount = 1,
                pagesProto = byteArrayOf(9, 8, 7)
            ),
            pageIndexEntries = listOf(
                PageIndexEntry(
                    bookId = "book",
                    configHash = 123,
                    chapterIndex = 0,
                    pageInChapter = 0,
                    firstBlockIndex = 1,
                    lastBlockIndex = 2,
                    firstTextBlockIndex = 1,
                    firstTextCharOffset = 0,
                    firstTextEndOffset = 10,
                    firstCfi = "/4/2",
                    anchors = "anchor"
                )
            )
        )

        dao.deleteEntireBookCache("book")

        assertNull(dao.getProcessedBook("book"))
        assertNull(dao.getProcessedChapter("book", 0))
        assertNull(dao.getAnchorIndex("book", "anchor"))
        assertNull(dao.getConfigurationCache("book", 123))
        assertNull(dao.getPageCache("book", 123, 0))
    }

    @Test
    fun `configuration cleanup keeps only the three most recent hashes for a book`() = runTest {
        (1..5).forEach { hash ->
            dao.insertConfigurationCache(ConfigurationCache("book", hash, "0:$hash"))
        }

        dao.cleanupOldConfigurations("book")

        assertNull(dao.getConfigurationCache("book", 1))
        assertNull(dao.getConfigurationCache("book", 2))
        assertEquals("0:3", dao.getConfigurationCache("book", 3)?.chapterPageCounts)
        assertEquals("0:4", dao.getConfigurationCache("book", 4)?.chapterPageCounts)
        assertEquals("0:5", dao.getConfigurationCache("book", 5)?.chapterPageCounts)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `page cache round trips chunked measured pages and page index entries`() = runTest {
        val proto = ProtoBuf
        val pagesProto = proto.encodeToByteArray(listOf(Page(content = emptyList())))
        val largePayload = pagesProto + ByteArray(950 * 1024) { index -> (index % 127).toByte() }
        val entry = PageCacheEntry(
            bookId = "book",
            configHash = 321,
            chapterIndex = 2,
            processingVersion = LATEST_PROCESSING_VERSION,
            pageCacheVersion = LATEST_PAGE_CACHE_VERSION,
            contentVersion = 654,
            pageCount = 1,
            pagesProto = largePayload
        )
        val indexEntry = PageIndexEntry(
            bookId = "book",
            configHash = 321,
            chapterIndex = 2,
            pageInChapter = 0,
            firstBlockIndex = 4,
            lastBlockIndex = 9,
            firstTextBlockIndex = 4,
            firstTextCharOffset = 12,
            firstTextEndOffset = 80,
            firstCfi = "/4/2",
            anchors = "chapter-start"
        )

        dao.insertPageCache(entry, listOf(indexEntry))

        val cached = dao.getPageCache("book", 321, 2)!!
        val cachedIndex = dao.getPageIndexEntries("book", 321, 2)

        assertEquals(LATEST_PAGE_CACHE_VERSION, cached.pageCacheVersion)
        assertEquals(654, cached.contentVersion)
        assertArrayEquals(largePayload, cached.pagesProto)
        assertEquals(listOf(indexEntry), cachedIndex)
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `page cache metadata query returns compatible measured counts without page blobs`() = runTest {
        val proto = ProtoBuf
        val matching = PageCacheEntry(
            bookId = "book",
            configHash = 777,
            chapterIndex = 1,
            processingVersion = LATEST_PROCESSING_VERSION,
            pageCacheVersion = LATEST_PAGE_CACHE_VERSION,
            contentVersion = 100,
            pageCount = 42,
            pagesProto = proto.encodeToByteArray(listOf(Page(content = emptyList())))
        )
        val staleVersion = matching.copy(chapterIndex = 2, pageCacheVersion = LATEST_PAGE_CACHE_VERSION - 1)
        val otherConfig = matching.copy(configHash = 778, chapterIndex = 3)

        dao.insertPageCache(matching, emptyList())
        dao.insertPageCache(staleVersion, emptyList())
        dao.insertPageCache(otherConfig, emptyList())

        val metadata = dao.getPageCacheMetadataForConfig(
            bookId = "book",
            configHash = 777,
            processingVersion = LATEST_PROCESSING_VERSION,
            pageCacheVersion = LATEST_PAGE_CACHE_VERSION
        )

        assertEquals(1, metadata.size)
        assertEquals(1, metadata.single().chapterIndex)
        assertEquals(42, metadata.single().pageCount)
    }

    @Test
    fun staleOrMissingBookRejectsEveryLookupAndReinitializesAtomically() = runTest {
        val chapter = ProcessedChapter("book", 2, byteArrayOf(1), 3, 33)
        val page = PageCacheEntry("book", 33, 2, LATEST_PROCESSING_VERSION, LATEST_PAGE_CACHE_VERSION, 5, 1, byteArrayOf(8))
        val anchor = AnchorIndexEntry("book", "id", 2, 0)
        dao.insertProcessedChapters(listOf(chapter))
        dao.insertAnchorIndices(listOf(anchor))
        dao.insertConfigurationCache(ConfigurationCache("book", 33, "2:1"))
        dao.insertPageCache(page, emptyList())
        assertEquals(chapter, dao.getProcessedChapter("book", 2))
        assertEquals(1, dao.getPageCache("book", 33, 2)?.pageCount)
        for (version in listOf(LATEST_PROCESSING_VERSION - 1, 44, 43, 42, 41, 40, LATEST_PROCESSING_VERSION + 1, null)) {
            if (version == null) dao.deleteBook("book")
            else dao.insertProcessedBook(ProcessedBook("book", version, 0))
            assertNull(dao.getProcessedChapter("book", 2))
            assertNull(dao.getProcessedChapter("book", 2, 33))
            assertEquals(false, dao.hasProcessedChapter("book", 2, 33))
            assertNull(dao.getConfigurationCache("book", 33))
            assertNull(dao.getAnchorIndex("book", "id"))
            assertNull(dao.getPageCache("book", 33, 2))
            assertEquals(0, dao.getPageCacheMetadataForConfig("book", 33, LATEST_PROCESSING_VERSION, LATEST_PAGE_CACHE_VERSION).size)
        }
        assertEquals(true, dao.ensureCurrentBook("book"))
        assertEquals(false, dao.ensureCurrentBook("book"))
        assertNull(dao.getProcessedChapter("book", 2))
        assertNull(dao.getConfigurationCache("book", 33))
        assertNull(dao.getAnchorIndex("book", "id"))
        assertNull(dao.getPageCache("book", 33, 2))
    }

    @Test
    fun lateWorkerCannotRecreateDeletedRowsOrOverwriteCurrentData() = runTest {
        val chapter = ProcessedChapter("book", 0, byteArrayOf(4), 1)
        val anchor = AnchorIndexEntry("book", "id", 0, 1)
        suspend fun publish(generation: Int) =
            dao.publishWorkerBatch("book", generation, listOf(chapter), listOf(anchor), 99)
        assertEquals(false, publish(42))
        assertEquals(false, publish(41))
        assertEquals(false, publish(-1))
        assertNull(dao.getProcessedChapter("book", 0))
        assertNull(dao.getAnchorIndex("book", "id"))
        assertEquals(0, dao.getProcessedBook("book")?.totalPageCountEstimate)
        assertEquals(true, publish(LATEST_PROCESSING_VERSION))
        assertEquals(chapter, dao.getProcessedChapter("book", 0))
        assertEquals(anchor, dao.getAnchorIndex("book", "id"))
        assertEquals(99, dao.getProcessedBook("book")?.totalPageCountEstimate)
        dao.deleteEntireBookCache("book")
        assertEquals(false, publish(LATEST_PROCESSING_VERSION))
        assertNull(dao.getProcessedBook("book"))
    }
}
