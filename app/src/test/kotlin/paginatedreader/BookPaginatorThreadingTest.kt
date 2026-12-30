package io.github.fpqc.doxa.paginatedreader

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Guards the main-thread responsiveness contract of chapter processing.
 *
 * ANR traces showed the jsoup/semantic parsing pipeline running inside Choreographer frames
 * when pagination was triggered from UI-dispatcher coroutines. The parse pipeline must be
 * pinned to [kotlinx.coroutines.Dispatchers.Default] inside [BookPaginator.getSpineBlocks]
 * so the caller's dispatcher cannot make it run on the main thread.
 */
class BookPaginatorThreadingTest {

    @Test
    fun `chapter parse pipeline is pinned to the default dispatcher`() {
        val source = sourceFile("paginatedreader/BookPaginator.kt").readText()
        val getBlocksBody = source.substringAfter("private suspend fun getSpineBlocks")
            .substringBefore("internal suspend fun getFlowBlocksForSpineItem")

        assertTrue(
            "getSpineBlocks must pin its parse work with withContext(Dispatchers.Default)",
            getBlocksBody.contains("withContext(Dispatchers.Default)")
        )
        assertTrue(
            "the jsoup parse must run inside the default-dispatcher block",
            getBlocksBody.indexOf("withContext(Dispatchers.Default)") <
                getBlocksBody.indexOf("parseBookHtml(htmlToParse, chapter.absPath)")
        )
    }

    @Test
    fun `pagination is pinned off the caller's dispatcher`() {
        // Pagination lays out every block and, for a table with an overrunning row, re-lays out
        // cell text in a split search. The TTS/media-overlay entry points are launched from
        // `rememberCoroutineScope()`, so an unpinned path put whole-chapter layout inside a
        // Choreographer frame (that is where docs/crashlytics-triage.md#97 lost its allocation).
        val source = sourceFile("paginatedreader/BookPaginator.kt").readText()

        val ensureBody = source.substringAfter("internal suspend fun ensureSpineItemPaginated")
            .substringBefore("private suspend fun getCachedSpineBlocks")
        assertTrue(
            "ensureSpineItemPaginated must pin pagination with withContext(Dispatchers.IO)",
            ensureBody.contains("withContext(Dispatchers.IO)")
        )
        assertTrue(
            "paginateSpineItem must run inside the pinned block",
            ensureBody.indexOf("withContext(Dispatchers.IO)") < ensureBody.indexOf("paginateSpineItem(spineIndex)")
        )

        assertTrue(source.contains("prepareSourceBook(): IndexedBook? = withContext(Dispatchers.IO)"))
        val assembler = sourceFile("epubreader/BookUtterances.kt").readText()
        assertTrue(assembler.substringAfter("suspend fun assemble(").substringBefore("{")
            .contains("withContext(Dispatchers.IO)"))
    }

    @Test
    fun `page cache load is pinned off the caller's dispatcher`() {
        // The init coroutine (`paginatorScope.launch` in `init`) inherits the reader's
        // `rememberCoroutineScope()`, so an unpinned cache load resumed on
        // `AndroidUiDispatcher.Main` and decoded a whole chapter's pages plus rebuilt its runtime
        // indexes inside a frame (docs/crashlytics-triage.md#139).
        val source = sourceFile("paginatedreader/BookPaginator.kt").readText()
        val loadBody = source.substringAfter("private suspend fun loadCachedSpinePages")
            .substringBefore("private suspend fun savePageCache")
        val pin = loadBody.indexOf("withContext(Dispatchers.IO)")

        assertTrue(
            "loadCachedSpinePages must pin its whole body with withContext(Dispatchers.IO)",
            pin >= 0
        )
        listOf(
            "chapterContentVersion(chapter, extractionBasePath)", // CRCs the chapter's backing file
            "pageProto.decodeFromByteArray",
            "applyPageRuntimeIndexes(spineIndex, pages)",
        ).forEach { work ->
            val at = loadBody.indexOf(work)
            assertTrue("expected $work in loadCachedSpinePages", at >= 0)
            assertTrue("$work must run inside the pinned block", pin < at)
        }
    }

    @Test
    fun `opening validates cached chapter files off Main and observes cancellation between them`() {
        val body = sourceFile("paginatedreader/BookPaginator.kt").readText()
            .substringAfter("private suspend fun applyCachedMeasuredPageCounts()")
            .substringBefore("if (measuredCounts.isEmpty())")
        val io = body.indexOf("withContext(Dispatchers.IO)")
        val loop = body.indexOf("pageMetadata.forEach")
        val check = body.indexOf("coroutineContext.ensureActive()")
        val read = body.indexOf("chapterContentVersion(chapter, extractionBasePath)")
        assertTrue(io >= 0 && io < loop && loop < check && check < read)
    }

    @Test
    fun `fresh and restored pages enter the cache before the reader sees a new generation`() {
        val source = sourceFile("paginatedreader/BookPaginator.kt").readText()
        for (name in listOf("loadCachedSpinePages", "paginateSpineItem")) {
            val path = source.substringAfter("private suspend fun $name(").substringBefore("\n    private ")
            assertTrue("$name must publish on Main", path.contains("publishSpinePagesOnMain(spineIndex, pages)"))
        }
        val body = source.substringAfter("private suspend fun publishSpinePagesOnMain(")
            .substringBefore("\n    }")
        val main = body.indexOf("withContext(Dispatchers.Main)")
        val publish = body.indexOf("pageCache.put(spineIndex, pages)")
        val notify = body.indexOf("generation++")
        assertTrue(main >= 0 && main < publish && publish < notify)
    }

    @Test
    fun `binding uses live pages on IO without a shadow measurement`() {
        val source = sourceFile("paginatedreader/BookPaginator.kt").readText()
        val body = source.substringAfter("internal suspend fun prepareSourceBook()")
            .substringBefore("private suspend fun getSpineBlocks")
        val pin = body.indexOf("withContext(Dispatchers.IO)")
        assertTrue(pin >= 0 && pin < body.indexOf("store.complete("))
        assertTrue(body.contains("ensureSpineItemPaginated(file.index)"))
        assertTrue(body.contains("verifyLayout = true"))
        assertFalse(body.contains("measurementProvider()"))
    }

    @Test
    fun `trace preview truncates before escaping to stay allocation bounded`() {
        // getSpineBlocks logs a preview of the full chapter HTML. Escaping first copies
        // multi-MB inputs several times for a 220-char preview and OOMs (see
        // docs/crashlytics-triage.md#15); every copy must take(maxLength) before replacing.
        listOf(
            "paginatedreader/BookPaginator.kt",
        ).forEach { path ->
            val body = sourceFile(path).readText()
                .substringAfter("fun String.txtFormatTracePreview")
                .substringBefore("\n}")
            assertTrue(
                "$path must take(maxLength) before the first escaping replace",
                body.indexOf("take(maxLength)") in 0 until body.indexOf(".replace(")
            )
        }
    }

    private fun sourceFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/kotlin/$relativePath"),
            File("app/src/main/kotlin/$relativePath")
        )
        return candidates.firstOrNull(File::isFile)
            ?: error("Unable to locate $relativePath from ${File(".").absolutePath}")
    }
}
