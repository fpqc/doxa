package io.github.fpqc.doxa

import io.github.fpqc.doxa.shared.calculateSharedTtsAudiobookProgress
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.AudiobookImporter
import io.github.fpqc.doxa.shared.sharedAudiobookResumePosition
import io.github.fpqc.doxa.shared.formatSharedAudiobookSleepTimer
import io.github.fpqc.doxa.audiobook.shouldRestartListenForVoiceChange
import io.github.fpqc.doxa.audiobook.toSharedTtsPlaybackSnapshot
import io.github.fpqc.doxa.shared.SharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedTtsListenSavedProgress
import io.github.fpqc.doxa.shared.toSharedBookTtsListenState
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class UnifiedLibraryScreenTest {
    @Test
    fun listenAndHomeRespectStrictFilteringAndStillValidateAudioNames() {
        for (listen in listOf(true, false)) {
            assertEquals(listOf("*/*"), libraryImportMimeTypes(false, listen).toList())
            val strict = libraryImportMimeTypes(true, listen)
            assertTrue(strict.toList().containsAll(listOf("audio/*", "video/mp4", "application/mp4", "application/octet-stream")))
            assertFalse("*/*" in strict)
            assertEquals(!listen, "application/pdf" in strict)
        }
        assertTrue(AudiobookImporter.isSupportedAudiobookFileName("A book with artwork.M4B"))
        assertFalse(AudiobookImporter.isSupportedAudiobookFileName("Movie.mp4"))
        assertFalse(AudiobookImporter.isSupportedAudiobookFileName("Book.m4b.pdf"))
    }

    private fun book(name: String, progress: Float?, timestamp: Long = 1L) = RecentFileItem(
        bookId = name,
        uriString = null,
        type = FileType.EPUB,
        displayName = name,
        timestamp = timestamp,
        progressPercentage = progress
    )

    @Test
    fun selectAllInFolderKeepsDirectDisplayOrderAndExcludesChildren() {
        val first = book("first", null)
        val second = book("second", null)
        val child = book("child", null)
        val rows = listOf(first, child, second)
        val direct = listOf(second, first)
        val shelf = Shelf("folder", "Folder", ShelfType.FOLDER, rows, directBooks = direct)
        val projected = ReaderScreenState(shelves = listOf(shelf), rawLibraryFiles = rows, allRecentFiles = rows)
        val selected = ReaderScreenState(contextualActionItems = setOf(first))
        val visible = projected.visibleShelfBooks("folder")
        val all = replaceBookSelectionWithVisibleBooks(selected, projected, visible)
        assertEquals(direct, all.contextualActionItems.toList())
        val cleared = replaceBookSelectionWithVisibleBooks(all, projected, visible)
        assertTrue(cleared.contextualActionItems.isEmpty())
        assertTrue(projected.visibleShelfBooks(null).isEmpty())
        assertTrue(projected.visibleShelfBooks("retired").isEmpty())
    }

    @Test
    fun tagSelectionUsesOnlyTheSortedRowsShownAndTogglesThemOff() {
        val tag = io.github.fpqc.doxa.data.TagEntity("fiction", "Fiction", null, 1L)
        val first = book("first", null, timestamp = 1L).copy(tags = listOf(tag))
        val second = book("second", null, timestamp = 2L).copy(tags = listOf(tag))
        val outside = book("outside", null, timestamp = 3L)
        val rows = listOf(first, outside, second)
        val projected = ReaderScreenState(allTags = listOf(tag), rawLibraryFiles = rows, allRecentFiles = rows)
        val detail = visibleTagShelf(tag.id, projected.allTags, rows, SortOrder.RECENT)
        val displayed = requireNotNull(detail.value)
        assertSame(displayed, detail.value)
        val selected = ReaderScreenState(contextualActionItems = setOf(first))
        val all = replaceBookSelectionWithVisibleBooks(selected, projected, displayed.directBooks)
        assertEquals(listOf(second, first), all.contextualActionItems.toList())
        val cleared = replaceBookSelectionWithVisibleBooks(all, projected, displayed.directBooks)
        assertTrue(cleared.contextualActionItems.isEmpty())
    }

    @Test
    fun emptyRetiredAndUnopenedTagsNeverSelectTheWholeLibrary() {
        val tag = io.github.fpqc.doxa.data.TagEntity("fiction", "Fiction", null, 1L)
        val rows = listOf(book("outside", null))
        val projected = ReaderScreenState(rawLibraryFiles = rows, allRecentFiles = rows)
        val empty = visibleTagShelf(tag.id, listOf(tag), rows, SortOrder.RECENT).value
        val retired = visibleTagShelf(tag.id, emptyList(), rows, SortOrder.RECENT).value
        val unopened = visibleTagShelf(null, listOf(tag), rows, SortOrder.RECENT).value
        assertEquals("Fiction", empty?.name)
        assertTrue(retired == null && unopened == null)
        for (detail in listOf(empty, retired, unopened)) {
            val result = replaceBookSelectionWithVisibleBooks(projected, projected, detail?.directBooks.orEmpty())
            assertTrue(result.contextualActionItems.isEmpty())
        }
    }

    @Test
    fun filtersBooksByReadingStatusAndQuery() {
        val books = listOf(
            book("Unread", 0f),
            book("Reading Kotlin", 42f),
            book("Finished", 100f)
        )

        assertEquals(listOf("Reading Kotlin"), filterUnifiedLibraryBooks(books, UnifiedLibraryFilter.READING, "").map { it.displayName })
        assertEquals(listOf("Finished"), filterUnifiedLibraryBooks(books, UnifiedLibraryFilter.FINISHED, "finish").map { it.displayName })
        assertEquals(listOf("Unread"), filterUnifiedLibraryBooks(books, UnifiedLibraryFilter.UNREAD, "").map { it.displayName })
    }

    @Test
    fun libraryListPassMapsEachBookOnce() {
        val books = listOf(
            book("Alpha", 10f, timestamp = 30L),
            book("Beta", 50f, timestamp = 20L),
            book("Gamma", 100f, timestamp = 10L)
        )
        val cache = SharedProjectionBookItemCache()

        val filtered = applyLibraryFilters(books, LibraryFilters(), cache)
        val visible = filterUnifiedLibraryBooks(
            books = filtered,
            filter = UnifiedLibraryFilter.ALL,
            query = "",
            mapper = cache,
        )

        // Filtering, the section filter and the sort map the same instances, so a shared cache
        // builds one SharedBookItem per book; separate caches would rebuild the whole list per step.
        assertEquals(books.size, cache.missCount)
        assertEquals(listOf("Alpha", "Beta", "Gamma"), visible.map { it.displayName })
        assertEquals(
            filterUnifiedLibraryBooks(applyLibraryFilters(books, LibraryFilters()), UnifiedLibraryFilter.ALL, "")
                .map { it.bookId },
            visible.map { it.bookId },
        )
    }

    @Test
    fun pinnedBooksLeadTheLibraryListWithoutRewritingTheSort() {
        val books = listOf(
            book("Alpha", 10f, timestamp = 30L),
            book("Beta", 10f, timestamp = 20L),
            book("Gamma", 10f, timestamp = 10L)
        )

        assertEquals(
            listOf("Gamma", "Alpha", "Beta"),
            filterUnifiedLibraryBooks(
                books = books,
                filter = UnifiedLibraryFilter.ALL,
                query = "",
                pinnedBookIds = setOf("Gamma"),
            ).map { it.displayName },
        )
        assertEquals(
            "an empty pin set must keep the raw sort",
            listOf("Alpha", "Beta", "Gamma"),
            filterUnifiedLibraryBooks(books, UnifiedLibraryFilter.ALL, "").map { it.displayName },
        )
    }

    @Test
    fun homeSeparatesResumeFromFiveRecentBooks() {
        val books = (8 downTo 1).map { book("Book $it", 20f, timestamp = it.toLong()) }
        val home = homeBooks(books)
        assertSame(books.first(), home.resume)
        assertEquals(books.subList(1, 6), home.recent)
        assertEquals(HomeBooks(null, emptyList()), homeBooks(emptyList()))
        assertEquals(HomeBooks(books.first(), emptyList()), homeBooks(books.take(1)))
    }

    @Test
    fun sectionAndFilterChoicesRoundTrip() {
        val old = listOf("HOME", "SHELVES", "FOLDERS", "CATALOGS", "AUDIOBOOKS", "TAGS")
        old.forEachIndexed { index, name -> assertEquals(name, UnifiedLibrarySection.fromPersisted(index).name) }
        assertEquals(UnifiedLibrarySection.LIBRARY, UnifiedLibrarySection.fromPersisted(6))
        val drawer = io.github.fpqc.doxa.shared.ui.mobileUnifiedLibraryDrawerModel(
            io.github.fpqc.doxa.shared.ui.MobileUnifiedLibraryDrawerCapabilities(separateLibrary = true),
        )
        assertEquals(
            listOf(UnifiedLibrarySection.HOME, UnifiedLibrarySection.LIBRARY),
            drawer.destinations.take(2).map { it.section },
        )
        UnifiedLibraryFilter.entries.forEach { assertEquals(it, it.readStatus().toUnifiedLibraryFilter()) }
    }

    @Test
    fun continueReadingPrefersTheLastOpenedBook() {
        val older = book("Older", 30f, timestamp = 10L)
        val newer = book("Newer", 60f, timestamp = 20L)
        val finished = book("Finished", 100f, timestamp = 30L)

        assertSame(finished, findContinueReadingBook(listOf(older, newer, finished)))
    }

    @Test
    fun continueReadingFollowsABookOpenedAtZeroProgress() {
        val partway = book("Partway", 42f, timestamp = 10L)
        val justOpened = book("JustOpened", 0f, timestamp = 40L)

        assertSame(justOpened, findContinueReadingBook(listOf(partway, justOpened)))
    }

    @Test
    fun advancedReadStatusUsesTheSameBetaFilterState() {
        assertEquals(UnifiedLibraryFilter.ALL, ReadStatusFilter.ALL.toUnifiedLibraryFilter())
        assertEquals(UnifiedLibraryFilter.UNREAD, ReadStatusFilter.UNREAD.toUnifiedLibraryFilter())
        assertEquals(UnifiedLibraryFilter.READING, ReadStatusFilter.IN_PROGRESS.toUnifiedLibraryFilter())
        assertEquals(UnifiedLibraryFilter.FINISHED, ReadStatusFilter.COMPLETED.toUnifiedLibraryFilter())
    }

    @Test
    fun audiobookStatusFiltersUsePlaybackProgress() {
        val items = listOf(
            AudiobookUiItem("new", "New", "Author", "Narrator", "Start", 0f, "10 hr"),
            AudiobookUiItem("active", "Active", "Author", "Narrator", "Chapter 2", .4f, "6 hr"),
            AudiobookUiItem("done", "Done", "Author", "Narrator", "Complete", 1f, "Finished")
        )

        assertEquals(listOf("active"), filterAudiobooks(items, AudiobookUiStatus.IN_PROGRESS).map { it.id })
        assertEquals(listOf("new"), filterAudiobooks(items, AudiobookUiStatus.NOT_STARTED).map { it.id })
        assertEquals(listOf("done"), filterAudiobooks(items, AudiobookUiStatus.COMPLETED).map { it.id })
    }

    @Test
    fun audiobookImportRecognizesSupportedAudioExtensionsCaseInsensitively() {
        assertTrue(AudiobookImporter.isSupportedAudiobookFileName("Novel.M4B"))
        assertTrue(AudiobookImporter.isSupportedAudiobookFileName("chapter.opus"))
        assertFalse(AudiobookImporter.isSupportedAudiobookFileName("cover.jpg"))
        assertFalse(AudiobookImporter.isSupportedAudiobookFileName("missing-extension"))
    }

    @Test
    fun audiobookResumeRewindsForContextWithoutGoingNegative() {
        assertEquals(0L, sharedAudiobookResumePosition(7_000L))
        assertEquals(50_000L, sharedAudiobookResumePosition(60_000L))
    }

    @Test
    fun sleepTimerCountdownUsesCompactClockFormatting() {
        assertEquals("30:00", formatSharedAudiobookSleepTimer(1_800))
        assertEquals("0:09", formatSharedAudiobookSleepTimer(9))
    }

    @Test
    fun generatedAudiobookProgressIncludesCompletedChapters() {
        assertEquals(.375f, calculateSharedTtsAudiobookProgress(chapterIndex = 1, chapterCount = 4, chunkIndex = 4, chunkCount = 10))
    }

    @Test
    fun activeGeneratedAudiobookIsExpandedWithoutRestartingPlayback() {
        val active = TtsPlaybackManager.TtsState(
            bookId = "book-1",
            playbackSource = "AUDIOBOOK_TTS",
            isPlaying = true
        )

        assertFalse(shouldAutoStartTtsAudiobook("book-1", active))
        assertTrue(shouldAutoStartTtsAudiobook("book-2", active))
        assertTrue(shouldAutoStartTtsAudiobook("book-1", active.copy(playbackSource = "READER")))
    }

    @Test
    fun voiceChangeRestartsOnlyMatchingLiveTtsSessions() {
        fun restart(
            source: SharedListenAudioSource = SharedListenAudioSource.TTS,
            playbackSource: String? = "AUDIOBOOK_TTS",
            activeBookId: String? = "book-1",
            finished: Boolean = false,
        ) = shouldRestartListenForVoiceChange(
            listenSource = source,
            playbackSource = playbackSource,
            activeBookId = activeBookId,
            requestedBookId = "book-1",
            sessionFinished = finished,
        )

        // Paused live session: the pick needs a restart to be heard.
        assertTrue(restart())
        assertFalse(restart(finished = true))
        assertFalse(restart(playbackSource = null))
        assertFalse(restart(activeBookId = "book-2"))
        assertFalse(restart(playbackSource = "READER"))
        assertFalse(restart(source = SharedListenAudioSource.MEDIA_OVERLAY))
    }

    @Test
    fun generatedAudiobookControllerProjectsServiceStateIntoSharedSessionState() {
        val projected = TtsPlaybackManager.TtsState(
            bookId = "book-1",
            playbackSource = "AUDIOBOOK_TTS",
            isPlaying = true,
            chapterIndex = 1,
            totalChapters = 4,
            currentChunkIndex = 4,
            totalChunks = 10,
            chapterTitle = "Chapter 2",
            transcriptStartIndex = 2,
            transcriptChunks = listOf("A", "B"),
        ).toSharedTtsPlaybackSnapshot().toSharedBookTtsListenState(
            progress = SharedTtsListenSavedProgress(speechRate = 1.2f, pitch = .9f),
            preparedChapterCount = 0,
            sleepTimerRemainingMs = 90_000L,
        )

        assertTrue(projected.connected)
        assertTrue(projected.isPlaying)
        assertEquals(1, projected.chapterIndex)
        assertEquals(4, projected.chapterCount)
        assertEquals(4, projected.chunkIndex)
        assertEquals(10, projected.chunkCount)
        assertEquals(.375f, projected.progressPercent)
        assertEquals(1.2f, projected.speechRate)
        assertEquals(.9f, projected.pitch)
        assertEquals(90_000L, projected.sleepTimerRemainingMs)
        assertEquals(listOf("A", "B"), projected.transcriptChunks)
    }
}
