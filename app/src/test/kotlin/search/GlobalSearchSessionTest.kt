package io.github.fpqc.doxa.search

import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.search.SharedSearchChunkIndexer
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchCoordinator
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchPersistedBookIndex
import io.github.fpqc.doxa.shared.search.SharedGlobalSearchStorage
import io.github.fpqc.doxa.shared.search.SharedSearchChunk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GlobalSearchSessionTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun session(): GlobalSearchSession {
        // Pre-index one book straight through a writer-side coordinator.
        val storage = GlobalSearchFileStorage.fromFilesDir(temp.root)
        SharedGlobalSearchCoordinator(storage).upsertBookChunks(
            "indexed",
            "10:20",
            listOf(SharedSearchChunk(chunkIndex = 0, text = "the harvest festival")),
        )
        return GlobalSearchSession(temp.root, storage)
    }

    private fun entries() = listOf(
        GlobalSearchSession.Entry("indexed", "10:20"),
        GlobalSearchSession.Entry("missing", "1:2"),
    )

    @Test
    fun `old PDF page numbers disappear during rebuild and other formats stay fresh`() = runTest {
        val session = session()
        val old = GlobalSearchSession.Entry("indexed", "10:20")
        assertEquals(old.contentHash, GlobalSearchIndexer.contentHashFor(FileType.EPUB, 10, 20))
        assertEquals(1, session.query(listOf(old), "harvest").size)

        val hash = GlobalSearchIndexer.contentHashFor(FileType.PDF, 10, 20)
        assertEquals(hash, GlobalSearchIndexer.versionedHash(FileType.PDF, old.contentHash))
        assertEquals(hash, GlobalSearchIndexer.versionedHash(FileType.PDF, hash))
        val entries = listOf(old.copy(contentHash = hash))
        assertEquals(entries, session.syncLibrary(entries))
        assertTrue(session.query(entries, "harvest").isEmpty())

        val pages = listOf("", "preface", null, "  ", "harvest festival")
        val chunks = SharedSearchChunkIndexer.fromPdfPages(pages.size) { pages[it] }
        assertEquals(listOf(0, 1), chunks.map { it.chunkIndex })
        val writer = SharedGlobalSearchCoordinator(GlobalSearchFileStorage.fromFilesDir(temp.root))
        writer.upsertBookChunks(old.bookId, hash, chunks)
        assertTrue(session.syncLibrary(entries).isEmpty())
        assertEquals(4, session.query(entries, "harvest").single().hits.single().pageIndex)
    }

    @Test
    fun `sync reports only books without a fresh payload`() = runTest {
        assertEquals(listOf(GlobalSearchSession.Entry("missing", "1:2")), session().syncLibrary(entries()))
    }

    @Test
    fun `changed hash needs work even with a payload on disk`() = runTest {
        val missing = session().syncLibrary(listOf(GlobalSearchSession.Entry("indexed", "10:21")))
        assertEquals(listOf(GlobalSearchSession.Entry("indexed", "10:21")), missing)
    }

    @Test
    fun `query finds indexed book and ignores blank queries`() = runTest {
        val s = session()
        val hits = s.query(entries(), "harvest")
        assertEquals(listOf("indexed"), hits.map { it.bookId })
        // Snippets travel with the hit so library rows can preview the match.
        val snippet = hits.single().hits.single()
        assertTrue(snippet.snippet.contains("harvest"))
        assertTrue(snippet.matchRanges.isNotEmpty())
        assertTrue(s.query(entries(), "").isEmpty())
        assertTrue(s.query(entries(), "absent-term").isEmpty())
    }

    @Test
    fun `query never surfaces a book that left the library`() = runTest {
        val s = session()
        // "indexed" exists on disk but is not in the entries passed in.
        val results = s.query(listOf(GlobalSearchSession.Entry("missing", "1:2")), "harvest")
        assertTrue(results.isEmpty())
    }

    @Test
    fun `sync reads freshness headers and query loads only the payloads it scans`() = runTest {
        val delegate = GlobalSearchFileStorage.fromFilesDir(temp.root)
        SharedGlobalSearchCoordinator(delegate).upsertBookChunks(
            "indexed",
            "10:20",
            listOf(SharedSearchChunk(chunkIndex = 0, text = "the harvest festival")),
        )
        val counting = CountingGlobalSearchStorage(delegate)
        val s = GlobalSearchSession(temp.root, counting)

        // Reconciliation used to decode every persisted index just to compare
        // hashes, which OOMed on a nearly-full heap (docs/crashlytics-triage.md#179).
        assertEquals(listOf(GlobalSearchSession.Entry("missing", "1:2")), s.syncLibrary(entries()))
        assertTrue(s.isFresh(entries().first()))
        assertEquals(0, counting.loadBookCalls)

        // Only books the query actually scans pay a payload read.
        val indexedOnly = listOf(GlobalSearchSession.Entry("indexed", "10:20"))
        assertEquals(listOf("indexed"), s.query(indexedOnly, "harvest").map { it.bookId })
        assertEquals(1, counting.loadBookCalls)
    }

    @Test
    fun `remove rediscovers the payload until its file is deleted`() = runTest {
        val storage = GlobalSearchFileStorage.fromFilesDir(temp.root)
        SharedGlobalSearchCoordinator(storage).upsertBookChunks(
            "indexed",
            "10:20",
            listOf(SharedSearchChunk(chunkIndex = 0, text = "the harvest festival")),
        )
        val s = GlobalSearchSession(temp.root, storage)
        // First sync loads the payload; only the unindexed book needs work.
        assertEquals(listOf(GlobalSearchSession.Entry("missing", "1:2")), s.syncLibrary(entries()))
        // Forgetting memory alone re-discovers the file on next sync.
        s.remove("indexed")
        assertEquals(listOf(GlobalSearchSession.Entry("missing", "1:2")), s.syncLibrary(entries()))
        // The delete path (file + memory) needs work again.
        storage.deleteBook("indexed")
        s.remove("indexed")
        assertEquals(entries(), s.syncLibrary(entries()))
    }
}

private class CountingGlobalSearchStorage(
    private val delegate: SharedGlobalSearchStorage,
) : SharedGlobalSearchStorage by delegate {
    var loadBookCalls = 0

    override fun loadBook(bookId: String): SharedGlobalSearchPersistedBookIndex? {
        loadBookCalls++
        return delegate.loadBook(bookId)
    }
}
