package io.github.fpqc.doxa

import android.net.Uri
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.data.BookTagCrossRef
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.TagEntity
import io.github.fpqc.doxa.shared.AppAction as SharedAppAction
import io.github.fpqc.doxa.shared.AppFontPreference as SharedAppFontPreference
import io.github.fpqc.doxa.shared.AppThemeMode as SharedAppThemeMode
import io.github.fpqc.doxa.shared.LibraryAction as SharedLibraryAction
import io.github.fpqc.doxa.shared.AppReaderSessionPhase
import io.github.fpqc.doxa.shared.AppTabGroup
import io.github.fpqc.doxa.shared.ReaderTabKind
import io.github.fpqc.doxa.shared.canOpenMobileTab
import io.github.fpqc.doxa.shared.reconcileAvailableBooks
import io.github.fpqc.doxa.shared.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class AndroidLibraryProjectionAdapterTest {

    @Test
    fun `prepareLibraryProjection builds shared input and Android lookup context`() {
        val tag = tag("tag", "Favorite")
        val book = recentFile("book", sourceFolderUri = "content://folder")
        val reflowCopy = recentFile("book_reflow", sourceFolderUri = "content://folder")

        val context = AndroidLibraryProjectionAdapter.prepare(
            input = LibraryProjectionInput(
                state = ReaderScreenState(),
                recentFilesFromDb = listOf(book, reflowCopy),
                dbShelves = emptyList(),
                shelfRefs = emptyList(),
                dbTags = listOf(tag),
                tagRefs = listOf(BookTagCrossRef(bookId = book.bookId, tagId = tag.id))
            ),
            folderPathResolver = EmptyFolderPathResolver
        )

        assertEquals(listOf("book"), context.androidBooksById.keys.toList())
        assertEquals(listOf("book"), context.sharedInput.booksFromStore.map { it.id })
        assertEquals(listOf("tag"), context.sharedInput.booksFromStore.single().tags.map { it.id })
        // The synthesized fallback folder is named from the folder identifier's last path segment,
        // not the "Local Folder" placeholder, so distinct unsynced folders stay distinguishable.
        assertEquals(listOf(AndroidFolderProjectionKey("content://folder", "folder")), context.folderKeys)
    }

    @Test
    fun `reduceLibraryAction applies shared library state back to Android fields`() {
        val book = recentFile("book")
        val filters = LibraryFilters(readStatus = ReadStatusFilter.COMPLETED)

        val selected = reduceLibraryAction(
            current = ReaderScreenState(),
            projectedState = ReaderScreenState(rawLibraryFiles = listOf(book)),
            action = SharedLibraryAction.BookSelectionToggled(book.bookId)
        )
        val filtered = reduceLibraryAction(
            current = selected,
            projectedState = ReaderScreenState(rawLibraryFiles = listOf(book)),
            action = SharedLibraryAction.FiltersChanged(filters)
        )

        assertEquals(setOf(book), selected.contextualActionItems)
        assertEquals(filters, filtered.libraryFilters)
    }

    @Test
    fun `reduceLibraryAction drops selection ids that are not in projected Android books`() {
        val result = reduceLibraryAction(
            current = ReaderScreenState(),
            projectedState = ReaderScreenState(rawLibraryFiles = listOf(recentFile("book"))),
            action = SharedLibraryAction.BookSelectionToggled("missing")
        )

        assertTrue(result.contextualActionItems.isEmpty())
    }

    @Test
    fun `a replacement uses request order and selected snapshots before the last projected copy`() {
        val selected = recentFile("selected")
        val latest = recentFile("other", "content://new")
        val current = ReaderScreenState(
            contextualActionItems = setOf(selected),
            contextualActionShelfIds = setOf("shelf"),
            rawLibraryFiles = listOf(recentFile("fallback")),
        )
        val projected = ReaderScreenState(
            rawLibraryFiles = listOf(recentFile("other"), recentFile("selected", "content://changed"), latest),
        )
        val requested = linkedSetOf("other", "fallback", "selected")
        val result = reduceLibraryAction(current, projected, SharedLibraryAction.BookSelectionReplaced(requested))

        assertEquals(listOf(latest, selected), result.contextualActionItems.toList())
        assertEquals(requested, result.libraryState.selectedBookIds)
        assertEquals(setOf("shelf"), result.libraryState.selectedShelfIds)
    }

    @Test
    fun `an empty projection falls back to current books and clearing keeps shelves`() {
        val book = recentFile("book")
        val selected = reduceLibraryAction(
            ReaderScreenState(rawLibraryFiles = listOf(book), contextualActionShelfIds = setOf("shelf")),
            ReaderScreenState(),
            SharedLibraryAction.BookSelectionToggled(book.bookId),
        )
        assertEquals(setOf(book), selected.contextualActionItems)
        val cleared = selected.withClearedLibraryBookSelection()
        assertTrue(cleared.contextualActionItems.isEmpty())
        assertTrue(cleared.libraryState.selectedBookIds.isEmpty())
        assertEquals(setOf("shelf"), cleared.contextualActionShelfIds)
        assertEquals(setOf("shelf"), cleared.libraryState.selectedShelfIds)
    }

    @Test
    fun `filtering and clearing existing selections do not read the catalog`() {
        val projected = ReaderScreenState(rawLibraryFiles = object : AbstractList<RecentFileItem>() {
            override val size = 20_000
            override fun get(index: Int): RecentFileItem = error("Unexpected read of book $index")
        })
        val item = recentFile("selected")
        val current = ReaderScreenState(contextualActionItems = setOf(item))
        val filtered = reduceLibraryAction(current, projected, SharedLibraryAction.FiltersChanged(LibraryFilters()))
        assertEquals(setOf(item), filtered.contextualActionItems)
        assertTrue(reduceLibraryAction(filtered, projected, SharedLibraryAction.SelectionCleared).contextualActionItems.isEmpty())
    }

    @Test
    fun `shared appearance reducer applies app theme without bridge projection`() {
        val result = AppAppearanceState(themeMode = AppThemeMode.LIGHT)
            .reduce(SharedAppAction.AppThemeChanged(SharedAppThemeMode.DARK))

        assertEquals(AppThemeMode.DARK, result.themeMode)
    }

    @Test
    fun `shared appearance reducer applies app font preference without bridge projection`() {
        val preference = SharedAppFontPreference.custom("font")

        val result = AppAppearanceState()
            .reduce(SharedAppAction.AppFontPreferenceChanged(preference))

        assertEquals(preference, result.fontPreference)
    }

    @Test
    fun `setTabsEnabled disables shared tabs but preserves Android active reader session`() {
        val reading = startReaderSession(
            ReaderScreenState(
                tabState = AppTabState.ofFixedLayout(true, listOf("one", "two"), "two"),
                initialPageInBook = 37,
            ),
            "two",
            FileType.PDF,
        )
        val result = setTabsEnabled(reading, enabled = false)

        assertEquals(AppTabState(isEnabled = false), result.tabState)
        assertEquals(reading.readerSession, result.readerSession)
        assertEquals("two", result.selectedBookId)
        assertEquals(reading.initialPageInBook, result.initialPageInBook)
    }

    @Test
    fun `disabled and empty groups admit opens without traversing the library`() {
        val rows = object : AbstractList<RecentFileItem>() {
            override val size = 1000
            override fun get(index: Int): RecentFileItem = error("unexpected read at $index")
        }
        val disabled = AppTabState(isEnabled = false)
        for (kind in ReaderTabKind.entries) {
            assertEquals(disabled, disabled.forTabAction(rows).open(kind, "book"))
            val tabs = AppTabState(isEnabled = true)
            assertEquals("book", tabs.forTabAction(rows).open(kind, "book")?.group(kind)?.activeBookId)
        }
    }

    @Test
    fun `switch finds the first matching row and reconciles both groups in one bounded pass`() {
        val first = recentFile("new")
        val rows = object : AbstractList<RecentFileItem>() {
            override val size = 1000
            var reads = 0
            override fun get(index: Int): RecentFileItem {
                reads++
                return when (index) {
                    0 -> first
                    1 -> recentFile("new")
                    2 -> recentFile("old")
                    3 -> recentFile("text")
                    else -> error("read beyond the last required id")
                }
            }
        }
        val tabs = AppTabState(
            isEnabled = true,
            fixedLayout = AppTabGroup(listOf(" old ", "old"), "old"),
            text = AppTabGroup(listOf("text"), "text"),
        )
        val admission = tabs.forTabAction(rows, "new")
        assertTrue(first === admission.requested)
        val result = requireNotNull(admission.open(ReaderTabKind.FIXED_LAYOUT, "new"))
        assertEquals(4, rows.reads)
        assertTrue(result.isEnabled)
        assertEquals(listOf("old", "new"), result.fixedLayout.openBookIds)
        assertEquals("new", result.fixedLayout.activeBookId)
        assertEquals(tabs.text, result.text)
    }

    @Test
    fun `stale ids free capacity but live full groups only allow existing tabs`() {
        val ids = (1..20).map { "item_$it" }
        val tabs = AppTabState.ofFixedLayout(true, ids, ids.last())
        val kind = ReaderTabKind.FIXED_LAYOUT
        val admission = tabs.forTabAction(ids.map { recentFile(it) })
        assertEquals(null, admission.open(kind, "new"))
        assertEquals(ids.first(), admission.open(kind, ids.first())?.fixedLayout?.activeBookId)
        val missing = tabs.forTabAction(listOf(recentFile("new")), "absent")
        assertEquals(null, missing.requested)
        val opened = requireNotNull(missing.open(kind, "new"))
        assertTrue(opened.isEnabled)
        assertEquals(listOf("new"), opened.fixedLayout.openBookIds)
        assertEquals("new", opened.fixedLayout.activeBookId)
    }

    @Test
    fun `bounded admission matches full inventory reconciliation for persisted tab groups`() {
        repeat(50) { seed ->
            val random = Random(seed)
            fun group(): AppTabGroup {
                val ids = List(random.nextInt(70)) {
                    val id = "b${random.nextInt(90)}"
                    when (random.nextInt(5)) {
                        0 -> ""
                        1 -> " $id "
                        else -> id
                    }
                }
                return AppTabGroup(ids, ids.randomOrNull(random))
            }
            val tabs = AppTabState(true, group(), group())
            val books = List(random.nextInt(100)) { recentFile("b$it") }.shuffled(random)
            val inventory = books.mapTo(mutableSetOf()) { it.bookId }
            // The old path reconciled before the capacity check, then again before reducing.
            val once = tabs.reconcileAvailableBooks(inventory)
            val twice = once.reconcileAvailableBooks(inventory)
            val actual = tabs.forTabAction(books)
            assertEquals("seed $seed", once, actual.tabs)
            for (kind in ReaderTabKind.entries) {
                for (id in listOf("new", "b1", " b3 ", "")) {
                    val message = "seed $seed, $kind, '$id'"
                    val admitted = canOpenMobileTab(once.group(kind).openBookIds, id)
                    val expected = if (admitted) twice.reduce(SharedAppAction.BookTabOpened(kind, id)) else null
                    assertEquals(message, expected, actual.open(kind, id))
                    assertEquals(message, twice.reduce(SharedAppAction.BookTabClosed(kind, id)), actual.close(kind, id))
                }
            }
        }
    }

    @Test
    fun `close selects the previous tab when the active tab closes`() {
        val ids = listOf("one", "two", "three")
        val tabs = AppTabState.ofFixedLayout(true, ids, "three")
        val result = tabs.forTabAction(ids.map { recentFile(it) }).close(ReaderTabKind.FIXED_LAYOUT, "three")
        assertTrue(result.isEnabled)
        assertEquals(listOf("one", "two"), result.fixedLayout.openBookIds)
        assertEquals("two", result.fixedLayout.activeBookId)
    }

    @Test
    fun `text tabs are tracked in their own set and leave the PDF set untouched`() {
        val seeded = AppTabState.ofFixedLayout(true, listOf("pdf"), "pdf")
        val books = listOf(recentFile("pdf"), recentFile("epub"))
        val withText = requireNotNull(seeded.forTabAction(books).open(ReaderTabKind.TEXT, "epub"))
        assertEquals(seeded.fixedLayout, withText.fixedLayout)
        assertEquals(listOf("epub"), withText.text.openBookIds)
        assertEquals("epub", withText.text.activeBookId)
        val closed = withText.forTabAction(books).close(ReaderTabKind.TEXT, "epub")
        assertEquals(seeded.fixedLayout, closed.fixedLayout)
        assertTrue(closed.text.openBookIds.isEmpty())
        assertEquals(null, closed.text.activeBookId)
    }

    @Test
    fun `disabling tabs forgets both groups even after enabling again`() {
        val result = setTabsEnabled(
            current = ReaderScreenState(
                tabState = AppTabState(
                    isEnabled = true,
                    fixedLayout = AppTabGroup(openBookIds = listOf("pdf", "pdf2"), activeBookId = "pdf2"),
                    text = AppTabGroup(openBookIds = listOf("epub"), activeBookId = "epub"),
                )
            ),
            enabled = false
        )

        assertEquals(AppTabState(isEnabled = false), result.tabState)
        assertEquals(AppTabState(isEnabled = true), setTabsEnabled(result, enabled = true).tabState)
    }

    @Test
    fun `library projection honors the toggle even when both tab groups stay empty`() {
        val projector = LibraryStateProjector()
        fun project(enabled: Boolean) = projector.project(
            LibraryProjectionInput(
                state = ReaderScreenState(tabState = AppTabState(isEnabled = enabled)),
                recentFilesFromDb = emptyList(),
                dbShelves = emptyList(),
                shelfRefs = emptyList(),
                dbTags = emptyList(),
                tagRefs = emptyList(),
            ),
        )
        assertEquals(false, project(false).isTabsEnabled)
        assertEquals(true, project(true).isTabsEnabled)
        assertEquals(false, project(false).isTabsEnabled)
    }

    @Test
    fun `closeAllTabs clears Android tab ids through shared reducer`() {
        val tabs = AppTabState.ofFixedLayout(true, listOf("one", "two"), "two")
        val result = tabs.closeGroups(ReaderTabKind.entries.toSet())
        assertTrue(result.isEnabled)
        assertTrue(result.fixedLayout.openBookIds.isEmpty())
        assertEquals(null, result.fixedLayout.activeBookId)
    }

    @Test
    fun `togglePinsForSelectedBooks pins mixed home selection and clears selection`() {
        val pinned = recentFile("pinned")
        val unpinned = recentFile("unpinned")

        val result = togglePinsForSelectedBooks(
            current = ReaderScreenState(
                rawLibraryFiles = listOf(pinned, unpinned),
                contextualActionItems = setOf(pinned, unpinned),
                pinState = AppPinState(homeBookIds = setOf(pinned.bookId)),
                libraryState = LibraryState(selectedBookIds = setOf(pinned.bookId, unpinned.bookId)),
            ),
            isHome = true
        )

        assertEquals(setOf("pinned", "unpinned"), result.pinnedHomeBookIds)
        assertTrue(result.contextualActionItems.isEmpty())
        assertTrue(result.libraryState.selectedBookIds.isEmpty())
    }

    @Test
    fun `togglePinsForSelectedBooks unpins when all selected library books are pinned`() {
        val first = recentFile("first")
        val second = recentFile("second")

        val result = togglePinsForSelectedBooks(
            current = ReaderScreenState(
                rawLibraryFiles = listOf(first, second),
                contextualActionItems = setOf(first, second),
                pinState = AppPinState(libraryBookIds = setOf(first.bookId, second.bookId)),
                libraryState = LibraryState(selectedBookIds = setOf(first.bookId, second.bookId)),
            ),
            isHome = false
        )

        assertTrue(result.pinnedLibraryBookIds.isEmpty())
        assertTrue(result.contextualActionItems.isEmpty())
        assertTrue(result.libraryState.selectedBookIds.isEmpty())
    }

    @Test
    fun `replaceBookSelectionWithVisibleBooks selects visible books through shared reducer`() {
        val visible = recentFile("visible")
        val hidden = recentFile("hidden")

        val result = replaceBookSelectionWithVisibleBooks(
            current = ReaderScreenState(),
            projectedState = ReaderScreenState(rawLibraryFiles = listOf(visible, hidden)),
            visibleBooks = listOf(visible)
        )

        assertEquals(setOf(visible), result.contextualActionItems)
    }

    @Test
    fun `replaceBookSelectionWithVisibleBooks clears when visible books are already selected`() {
        val visible = recentFile("visible")

        val result = replaceBookSelectionWithVisibleBooks(
            current = ReaderScreenState(contextualActionItems = setOf(visible)),
            projectedState = ReaderScreenState(rawLibraryFiles = listOf(visible)),
            visibleBooks = listOf(visible)
        )

        assertTrue(result.contextualActionItems.isEmpty())
    }

    @Test
    fun `reader session reducer preserves Android fields outside portable lifecycle on close`() {
        val current = ReaderScreenState(
            readerSession = AppReaderSessionState(
                bookId = "book",
                fileType = FileType.EPUB,
                phase = AppReaderSessionPhase.OPENING,
            ),
            isLoading = true,
            isTemporaryExternalOpen = true,
            initialCfi = "epubcfi(/6/2)",
        )

        val projected = readerSessionState(current)
        val closed = closeReaderSession(current)

        assertEquals(AppReaderSessionPhase.OPENING, projected.phase)
        assertEquals(null, closed.selectedBookId)
        assertEquals(null, closed.selectedFileType)
        assertEquals(false, closed.isLoading)
        assertEquals(null, closed.errorMessage)
        assertTrue(closed.isTemporaryExternalOpen)
        assertEquals("epubcfi(/6/2)", closed.initialCfi)
    }

    @Test
    fun `reader session reducer ignores stale completion and closes identity on matching failure`() {
        val platformState = ReaderScreenState(initialCfi = "keep")
        val opening = startReaderSession(platformState, "book", FileType.EPUB)
        val staleReady = markReaderSessionReady(opening, "other")
        val ready = markReaderSessionReady(opening, "book")
        val failed = markReaderSessionFailed(opening, "book", "broken", closeReader = true)

        assertTrue(opening.isLoading)
        assertEquals(opening, staleReady)
        assertEquals("book", ready.selectedBookId)
        assertEquals(false, ready.isLoading)
        assertEquals(null, failed.selectedBookId)
        assertEquals(null, failed.selectedFileType)
        assertEquals("broken", failed.errorMessage)
        assertEquals("keep", failed.initialCfi)
    }

    @Test
    fun `late parse cannot attach its book or error to another reader`() {
        val first = startReaderSession(ReaderScreenState(), "a", FileType.EPUB)
        val second = startReaderSession(first, "b", FileType.FB2)
        val book = EpubBook("b.fb2", "B", "", "en", null)
        val ready = second.completeReflowOpen(second.readerOpenId, "b", book)
        assertEquals(book, ready.selectedEpubBook)
        assertEquals(false, ready.isLoading)
        val old = book.copy(fileName = "a.epub")
        assertTrue(ready === ready.completeReflowOpen(first.readerOpenId, "a", old))
        assertTrue(ready === ready.failReflowOpen(first.readerOpenId, "a", "stale"))
    }

    @Test
    fun `reopening the same ID or closing it invalidates the pending parse`() {
        val first = startReaderSession(ReaderScreenState(), "a", FileType.EPUB)
        val retry = startReaderSession(first, "a", FileType.EPUB)
        val old = EpubBook("old.epub", "Old", "", "en", null)
        assertTrue(retry === retry.completeReflowOpen(first.readerOpenId, "a", old))
        assertTrue(retry === retry.failReflowOpen(first.readerOpenId, "a", "stale"))
        assertEquals("current", retry.failReflowOpen(retry.readerOpenId, "a", "current").errorMessage)
        val closed = closeReaderSession(retry)
        assertTrue(closed === closed.completeReflowOpen(retry.readerOpenId, "a", old))
    }

    @Test
    fun `seamless reservation invalidates old work without dropping the visible book`() {
        val book = EpubBook("old.epub", "Old", "", "en", null)
        val first = startReaderSession(ReaderScreenState(), "a", FileType.EPUB)
        val visible = first.completeReflowOpen(first.readerOpenId, "a", book)
        val reserved = visible.reserveReaderOpen()
        assertEquals(visible.copy(readerOpenId = first.readerOpenId + 1), reserved)
        assertTrue(reserved === reserved.failReflowOpen(first.readerOpenId, "a", "late"))
    }

    @Test
    fun `stale startup cannot steal a request even after the other reader closed`() {
        val state = MutableStateFlow(ReaderScreenState())
        val expected = state.value.readerOpenId
        val uri = mockk<Uri>()
        val item = recentFile("a")
        val accepted = state.startReaderRestore(expected, item, uri)
        assertEquals(expected + 1, accepted)
        assertEquals(uri, state.value.selectedEpubUri)
        assertTrue(state.value.isLoading)
        assertEquals(null, state.startReaderRestore(expected, item, uri))
        val closed = closeReaderSession(state.value).copy(selectedEpubUri = null)
        state.value = closed
        val pdf = item.copy(type = FileType.PDF, lastPage = 17)
        assertEquals(null, state.startReaderRestore(expected, pdf, uri))
        assertTrue(state.value === closed)
        assertEquals(closed.readerOpenId + 1, state.startReaderRestore(closed.readerOpenId, pdf, uri))
        assertEquals(uri, state.value.selectedPdfUri)
        assertEquals(17, state.value.initialPageInBook)
        assertEquals(false, state.value.isLoading)
    }

    @Test
    fun `recovery must own both the request and the selected source`() {
        val uri = mockk<Uri>()
        val opening = startReaderSession(ReaderScreenState(), "a", FileType.EPUB).copy(selectedEpubUri = uri)
        val state = MutableStateFlow(opening)
        val request = opening.readerOpenId
        assertEquals(null, state.startReaderRecovery(request, "a", FileType.EPUB, mockk<Uri>()))
        assertTrue(state.value === opening)
        assertEquals(request + 1, state.startReaderRecovery(request, "a", FileType.EPUB, uri))
        val winner = state.value
        assertEquals(null, state.startReaderRecovery(request, "a", FileType.EPUB, uri))
        assertTrue(state.value === winner)
    }

    private fun recentFile(
        id: String,
        sourceFolderUri: String? = null
    ) = RecentFileItem(
        bookId = id,
        uriString = "content://$id",
        type = FileType.EPUB,
        displayName = "$id.epub",
        timestamp = 1L,
        sourceFolderUri = sourceFolderUri
    )

    private fun tag(id: String, name: String) = TagEntity(
        id = id,
        name = name,
        createdAt = 1L
    )
}
