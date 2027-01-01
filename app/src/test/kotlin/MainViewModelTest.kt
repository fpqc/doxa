package io.github.fpqc.doxa

import android.app.Application
import android.content.ContentResolver
import android.content.SharedPreferences
import android.content.res.Resources
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.job
import androidx.work.WorkManager
import io.github.fpqc.doxa.shared.DoxaThemeSeed
import io.github.fpqc.doxa.data.*
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDao
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.pdf.data.PdfMetaDao
import io.github.fpqc.doxa.pdf.data.PdfTextDao
import io.github.fpqc.doxa.pdf.data.PdfTextDatabase
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsPlaybackManager
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private lateinit var testDispatcher: TestDispatcher

    private lateinit var viewModel: MainViewModel
    private lateinit var mockApplication: Application
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockEditor: SharedPreferences.Editor
    private val prefsStringSets = mutableMapOf<String, Set<String>>()

    private val customFontsFlow = MutableStateFlow<List<CustomFontEntity>>(emptyList())
    private val ttsStateFlow = MutableStateFlow(TtsPlaybackManager.TtsState())
    private val recentFilesFlow = MutableStateFlow<List<RecentFileItem>>(emptyList())
    private val shelvesFlow = MutableStateFlow<List<ShelfEntity>>(emptyList())
    private val shelfRefsFlow = MutableStateFlow<List<BookShelfCrossRef>>(emptyList())
    private val tagsFlow = MutableStateFlow<List<TagEntity>>(emptyList())
    private val tagRefsFlow = MutableStateFlow<List<BookTagCrossRef>>(emptyList())

    companion object {
        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() {
            Dispatchers.resetMain()
        }
    }

    private inner class TestMainViewModel(application: Application) : MainViewModel(application) {
        fun clearForTest() {
            // ViewModel.clear is internal with a version-mangled JVM name
            // (clear$lifecycle_viewmodel[_release]); resolve it by prefix so the test
            // helper survives lifecycle upgrades.
            val clearMethod = ViewModel::class.java.declaredMethods
                .firstOrNull { it.name.startsWith("clear\$lifecycle_viewmodel") }
                ?: error("ViewModel.clear internal method not found for current lifecycle version")
            clearMethod.isAccessible = true
            val job = viewModelScope.coroutineContext.job
            clearMethod.invoke(this)
            // Cancellation can resume an IO child on Main after the scheduler first goes idle.
            // Keep the test dispatcher and mocks alive until every child has actually stopped.
            val deadline = System.nanoTime() + 10_000_000_000L
            while (!job.isCompleted) {
                testDispatcher.scheduler.runCurrent()
                check(System.nanoTime() < deadline) { "ViewModel scope did not finish after clear" }
                if (!job.isCompleted) Thread.sleep(1)
            }
        }
    }

    @Before
    fun setup() {
        testDispatcher = StandardTestDispatcher()

        recentFilesFlow.value = emptyList()
        shelvesFlow.value = emptyList()
        shelfRefsFlow.value = emptyList()
        tagsFlow.value = emptyList()
        tagRefsFlow.value = emptyList()
        customFontsFlow.value = emptyList()
        ttsStateFlow.value = TtsPlaybackManager.TtsState()
        prefsStringSets.clear()

        mockkStatic(Log::class)
        every { Log.isLoggable(any(), any()) } returns false
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0

        Dispatchers.setMain(testDispatcher)

        mockApplication = mockk()
        mockPrefs = mockk(relaxed = true)
        mockEditor = mockk(relaxed = true)
        val mockResources = mockk<Resources>(relaxed = true)
        val testRoot = File("build/test-tmp/MainViewModelTest/${System.nanoTime()}")
        val filesDir = File(testRoot, "files").apply { mkdirs() }
        val cacheDir = File(testRoot, "cache").apply { mkdirs() }
        val externalFilesDir = File(testRoot, "external-files").apply { mkdirs() }

        every { mockApplication.applicationContext } returns mockApplication
        every { mockApplication.getSharedPreferences(any(), any()) } returns mockPrefs
        every { mockApplication.resources } returns mockResources
        every { mockApplication.packageName } returns "io.github.fpqc.doxa"
        every { mockApplication.filesDir } returns filesDir
        every { mockApplication.noBackupFilesDir } returns File(testRoot, "no-backup").apply { mkdirs() }
        every { mockApplication.cacheDir } returns cacheDir
        every { mockApplication.getExternalFilesDir(any()) } returns externalFilesDir
        every { mockApplication.getString(any()) } answers { "res-${firstArg<Int>()}" }
        every { mockApplication.getString(any(), *anyVararg()) } answers { "res-${firstArg<Int>()}" }
        every { mockApplication.registerActivityLifecycleCallbacks(any()) } just Runs
        every { mockApplication.unregisterActivityLifecycleCallbacks(any()) } just Runs
        every { mockPrefs.edit() } returns mockEditor

        every { mockPrefs.getString(any(), any()) } answers { secondArg() as String? }
        every { mockPrefs.getStringSet(any(), any()) } answers {
            prefsStringSets[firstArg<String>()]?.toMutableSet() ?: secondArg<Set<String>?>()?.toMutableSet()
        }
        every { mockPrefs.getBoolean(any(), any()) } answers { secondArg() as Boolean }
        every { mockPrefs.getInt(any(), any()) } answers { secondArg() as Int }
        every { mockPrefs.getFloat(any(), any()) } answers { secondArg() as Float }

        mockkObject(AppDatabase.Companion)
        val mockDb = mockk<AppDatabase>(relaxed = true)
        every { AppDatabase.getDatabase(any()) } returns mockDb
        mockkObject(BookCacheDatabase.Companion)
        val mockBookCacheDb = mockk<BookCacheDatabase>(relaxed = true)
        every { mockBookCacheDb.bookCacheDao() } returns mockk<BookCacheDao>(relaxed = true)
        every { BookCacheDatabase.getDatabase(any()) } returns mockBookCacheDb
        mockkObject(PdfTextDatabase.Companion)
        val mockPdfTextDb = mockk<PdfTextDatabase>(relaxed = true)
        every { mockPdfTextDb.pdfTextDao() } returns mockk<PdfTextDao>(relaxed = true)
        every { mockPdfTextDb.pdfMetaDao() } returns mockk<PdfMetaDao>(relaxed = true)
        every { PdfTextDatabase.getDatabase(any()) } returns mockPdfTextDb

        mockkObject(WorkManager.Companion)
        val mockWorkManager = mockk<WorkManager>(relaxed = true)
        every { WorkManager.getInstance(any()) } returns mockWorkManager
        mockkObject(CredentialManager.Companion)
        every { CredentialManager.create(any()) } returns mockk(relaxed = true)
        mockkConstructor(RecentFilesRepository::class)
        mockkConstructor(FontsRepository::class)
        mockkConstructor(TtsController::class)
        mockkConstructor(BookImporter::class)
        mockkConstructor(AndroidLibraryMutationStore::class)

        every { anyConstructed<TtsController>().ttsState } returns ttsStateFlow
        every { anyConstructed<TtsController>().connect() } just Runs
        every { anyConstructed<TtsController>().release() } just Runs
        every { anyConstructed<RecentFilesRepository>().getRecentFilesFlow() } returns recentFilesFlow
        every { anyConstructed<AndroidLibraryMutationStore>().activeShelvesFlow } returns shelvesFlow
        every { anyConstructed<AndroidLibraryMutationStore>().shelfCrossRefsFlow } returns shelfRefsFlow
        every { anyConstructed<AndroidLibraryMutationStore>().tagsFlow } returns tagsFlow
        every { anyConstructed<AndroidLibraryMutationStore>().tagCrossRefsFlow } returns tagRefsFlow

        coEvery { anyConstructed<AndroidLibraryMutationStore>().migrateLegacyShelves() } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().seedTagsIfEmpty(any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().assignTagToBooks(any(), any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().removeTagFromBooks(any(), any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().deleteTag(any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().removeBooksFromShelf(any(), any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().createShelf(any(), any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf(any(), any()) } just Runs
        coEvery { anyConstructed<AndroidLibraryMutationStore>().deleteShelf(any()) } just Runs
        coEvery { anyConstructed<RecentFilesRepository>().deleteFilePermanently(any()) } just Runs
        coEvery { anyConstructed<RecentFilesRepository>().addRecentFile(any()) } just Runs
        coEvery { anyConstructed<BookImporter>().deleteBookByUriString(any()) } returns true

        every { anyConstructed<FontsRepository>().getAllFonts() } returns customFontsFlow
        coEvery { anyConstructed<FontsRepository>().deleteFont(any()) } just Runs

        viewModel = TestMainViewModel(mockApplication)
    }

    @After
    fun tearDown() {
        try {
            if (::viewModel.isInitialized) {
                testDispatcher.scheduler.advanceUntilIdle()
                (viewModel as? TestMainViewModel)?.clearForTest()
                testDispatcher.scheduler.advanceUntilIdle()
            }
        } finally {
            unmockkAll()
        }
    }

    @Test
    fun backgroundFlushSurvivesActivityRecreationAndWaitsForTheLastActivity() {
        mockkConstructor(ReaderMetadataFlushes::class)
        coEvery { anyConstructed<ReaderMetadataFlushes>().flush(any()) } just Runs
        val registered = slot<Application.ActivityLifecycleCallbacks>()
        every { mockApplication.registerActivityLifecycleCallbacks(capture(registered)) } just Runs
        val restored = TestMainViewModel(mockApplication)
        try {
            val callbacks = registered.captured
            val original = mockk<android.app.Activity>()
            val replacement = mockk<android.app.Activity>()
            callbacks.onActivityStarted(original)
            callbacks.onActivityStarted(replacement)
            callbacks.onActivityStopped(original)
            callbacks.onActivityDestroyed(original)
            coVerify(exactly = 0) { anyConstructed<ReaderMetadataFlushes>().flush("app_background") }
            callbacks.onActivityStopped(replacement)
            coVerify(timeout = 5_000, exactly = 1) {
                anyConstructed<ReaderMetadataFlushes>().flush("app_background")
            }
            verify(exactly = 0) { mockApplication.unregisterActivityLifecycleCallbacks(any()) }
        } finally {
            restored.clearForTest()
        }
        verify(exactly = 1) {
            mockApplication.unregisterActivityLifecycleCallbacks(refEq(registered.captured))
        }
    }

    @Test
    fun `search query updates uiState when search is active`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setSearchActive(true)
        viewModel.onSearchQueryChange("Moby Dick")

        val state = viewModel.uiState.first {
            it.searchQuery == "Moby Dick" && it.isSearchActive
        }
        assertEquals("Moby Dick", state.searchQuery)
        assertTrue(state.isSearchActive)
    }

    @Test
    fun `setSearchActive false clears the search query`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setSearchActive(true)
        viewModel.onSearchQueryChange("Android")
        viewModel.setSearchActive(false)

        assertEquals("", viewModel.uiState.value.searchQuery)
        assertFalse(viewModel.uiState.value.isSearchActive)
    }

    @Test
    fun `search query change is ignored while search is inactive`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.onSearchQueryChange("Invisible")

        assertEquals("", viewModel.uiState.value.searchQuery)
        assertFalse(viewModel.uiState.value.isSearchActive)
    }

    @Test
    fun `switching theme updates internal state and preferences`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setAppThemeMode(AppThemeMode.DARK)

        val state = viewModel.uiState.first { it.appThemeMode == AppThemeMode.DARK }
        assertEquals(AppThemeMode.DARK, state.appThemeMode)
        verify { mockEditor.putString("app_theme_mode", AppThemeMode.DARK.name) }
    }

    @Test
    fun `setAppFontPreference persists app font preference`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        val preference = AppFontPreference.custom("font")
        viewModel.setAppFontPreference(preference)

        val state = viewModel.uiState.first { it.appFontPreference == preference }
        assertEquals(preference, state.appFontPreference)
        verify { mockEditor.putString("app_font_kind", AppFontPreferenceKind.CUSTOM.name) }
        verify { mockEditor.putString("app_font_custom_id", "font") }
    }

    @Test
    fun `deleteFont resets matching app custom font preference`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setAppFontPreference(AppFontPreference.custom("font"))
        viewModel.deleteFont("font")
        advanceUntilIdle()

        assertEquals(AppFontPreference.System, viewModel.uiState.value.appFontPreference)
        coVerify { anyConstructed<FontsRepository>().deleteFont("font") }
        verify { mockEditor.putString("app_font_kind", AppFontPreferenceKind.SYSTEM.name) }
        verify { mockEditor.remove("app_font_custom_id") }
    }

    @Test
    fun `deleteFonts deletes unique selected fonts and resets matching app custom font preference`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setAppFontPreference(AppFontPreference.custom("font-b"))
        viewModel.deleteFonts(listOf("font-a", "font-b", "font-a", ""))
        advanceUntilIdle()

        coVerify(exactly = 1) { anyConstructed<FontsRepository>().deleteFont("font-a") }
        coVerify(exactly = 1) { anyConstructed<FontsRepository>().deleteFont("font-b") }
        coVerify(exactly = 0) { anyConstructed<FontsRepository>().deleteFont("") }
        assertEquals(AppFontPreference.System, viewModel.uiState.value.appFontPreference)
        verify { mockEditor.putString("app_font_kind", AppFontPreferenceKind.SYSTEM.name) }
        verify { mockEditor.remove("app_font_custom_id") }
    }

    @Test
    fun `importFonts imports every selected font`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val firstUri = mockk<Uri>()
        val secondUri = mockk<Uri>()
        val firstFont = CustomFontEntity(
            id = "font-1",
            displayName = "First",
            fileName = "font_1.ttf",
            fileExtension = "ttf",
            path = "/fonts/font_1.ttf",
            timestamp = 1L
        )
        val secondFont = CustomFontEntity(
            id = "font-2",
            displayName = "Second",
            fileName = "font_2.otf",
            fileExtension = "otf",
            path = "/fonts/font_2.otf",
            timestamp = 2L
        )
        coEvery { anyConstructed<FontsRepository>().importFont(firstUri) } returns Result.success(firstFont)
        coEvery { anyConstructed<FontsRepository>().importFont(secondUri) } returns Result.success(secondFont)

        viewModel.importFonts(listOf(firstUri, secondUri))
        advanceUntilIdle()

        coVerify(exactly = 1) { anyConstructed<FontsRepository>().importFont(firstUri) }
        coVerify(exactly = 1) { anyConstructed<FontsRepository>().importFont(secondUri) }
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `setTabsEnabled persists to shared preferences`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setTabsEnabled(true)

        val state = viewModel.uiState.first { it.isTabsEnabled }
        assertTrue(state.isTabsEnabled)
        verify { mockEditor.putBoolean("tabs_enabled", true) }
    }

    @Test
    fun `setRenderMode persists mode without touching saved epub position`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setRenderMode(RenderMode.PAGINATED)

        val state = viewModel.uiState.first { it.renderMode == RenderMode.PAGINATED }
        assertEquals(RenderMode.PAGINATED, state.renderMode)
        verify { mockEditor.putString(KEY_RENDER_MODE, RenderMode.PAGINATED.name) }
        coVerify(exactly = 0) {
            anyConstructed<RecentFilesRepository>().updateEpubReadingPosition(any(), any(), any(), any())
        }
    }

    @Test
    fun `saveEpubReadingPosition forwards cfi locator and progress to repository`() = runTest(testDispatcher) {
        val uriString = "content://books/one"
        val uri = mockUri(uriString)
        val locator = Locator(chapterIndex = 5, blockIndex = 77, charOffset = 14)
        coEvery { anyConstructed<RecentFilesRepository>().getBookIdByUri(uriString) } returns "book-1"
        coEvery {
            anyConstructed<RecentFilesRepository>().updateEpubReadingPosition(any(), any(), any(), any())
        } returns true

        viewModel.saveEpubReadingPosition(uri, locator, "/4/2/6:14", 37.25f)
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify {
            anyConstructed<RecentFilesRepository>().updateEpubReadingPosition(
                bookId = "book-1",
                locator = locator,
                positionCfi = "/4/2/6:14",
                progress = 37.25f
            )
        }
    }

    @Test
    fun `saveBookmarks uses explicit book identity and skips stale queued state`() = runTest(testDispatcher) {
        val writes = mutableListOf<String>()
        val firstJson = "[{\"pageIndex\":1}]"
        val latestJson = "[{\"pageIndex\":2}]"
        coEvery {
            anyConstructed<RecentFilesRepository>().updateBookmarks("stable-book", any())
        } coAnswers {
            writes += secondArg<String>()
        }
        coEvery {
            anyConstructed<RecentFilesRepository>().getFileByBookId("stable-book")
        } returns null

        viewModel.saveBookmarks(
            bookId = "stable-book",
            bookmarksJson = firstJson,
            documentUri = mockUri("content://books/old-selection"),
        )
        viewModel.saveBookmarks(
            bookId = "stable-book",
            bookmarksJson = latestJson,
            documentUri = mockUri("content://books/old-selection"),
        )
        advanceUntilIdle()

        assertEquals(listOf(latestJson), writes)
        coVerify(exactly = 0) {
            anyConstructed<RecentFilesRepository>().getFileByUri("content://books/old-selection")
        }
    }

    @Test
    fun `saveBookmarks skips empty snapshot over persisted bookmarks but keeps real edits`() = runTest(testDispatcher) {
        val writes = mutableListOf<String>()
        val persistedJson = "[{\"pageIndex\":5,\"title\":\"Page 6\",\"totalPages\":10}]"
        coEvery {
            anyConstructed<RecentFilesRepository>().updateBookmarks("guarded-book", any())
        } coAnswers {
            writes += secondArg<String>()
        }
        coEvery {
            anyConstructed<RecentFilesRepository>().getFileByBookId("guarded-book")
        } returns RecentFileItem(
            bookId = "guarded-book",
            uriString = "content://books/guarded",
            type = FileType.PDF,
            displayName = "Guarded.pdf",
            timestamp = 1L,
            bookmarksJson = persistedJson
        )

        // Stale tab-switch snapshot must not wipe persisted bookmarks (#556).
        viewModel.saveBookmarks(bookId = "guarded-book", bookmarksJson = "[]")
        advanceUntilIdle()
        assertEquals(emptyList<String>(), writes)

        // A real new bookmark still persists.
        val addedJson = "[{\"pageIndex\":5,\"title\":\"Page 6\",\"totalPages\":10},{\"pageIndex\":7,\"title\":\"Page 8\",\"totalPages\":10}]"
        viewModel.saveBookmarks(bookId = "guarded-book", bookmarksJson = addedJson)
        advanceUntilIdle()
        assertEquals(listOf(addedJson), writes)
    }

    @Test
    fun `addPage remaps persisted bookmarks when the reader snapshot is empty`() = runTest(testDispatcher) {
        // The reader handed us no in-memory bookmarks (the async snapshot never
        // landed); the page op must fall back to the DB row instead of dropping
        // every bookmark.
        val persistedJson = "[{\"pageIndex\":1,\"title\":\"Page 2\",\"totalPages\":3}]"
        coEvery {
            anyConstructed<RecentFilesRepository>().getFileByBookId("page-book")
        } returns RecentFileItem(
            bookId = "page-book",
            uriString = "content://books/pages",
            type = FileType.PDF,
            displayName = "Pages.pdf",
            timestamp = 1L,
            bookmarksJson = persistedJson,
        )

        val result = viewModel.addPage(
            bookId = "page-book",
            currentLayout = listOf(VirtualPage.PdfPage(0), VirtualPage.PdfPage(1), VirtualPage.PdfPage(2)),
            insertIndex = 1,
            currentAnnotations = emptyMap(),
            currentBookmarksJson = "",
            referenceWidth = 600,
            referenceHeight = 800,
            blankPageId = "blank-1",
            wasManuallyAdded = true,
        )

        // The page-index-1 bookmark now sits on display page 2.
        assertTrue(result.bookmarksJson.contains("\"pageIndex\":2"))
    }

    @Test
    fun `removePage remaps persisted bookmarks when the reader snapshot is empty`() = runTest(testDispatcher) {
        val persistedJson = "[{\"pageIndex\":1,\"title\":\"Page 2\",\"totalPages\":3}]"
        coEvery {
            anyConstructed<RecentFilesRepository>().getFileByBookId("page-book")
        } returns RecentFileItem(
            bookId = "page-book",
            uriString = "content://books/pages",
            type = FileType.PDF,
            displayName = "Pages.pdf",
            timestamp = 1L,
            bookmarksJson = persistedJson,
        )

        val result = viewModel.removePage(
            bookId = "page-book",
            currentLayout = listOf(VirtualPage.PdfPage(0), VirtualPage.PdfPage(1), VirtualPage.PdfPage(2)),
            removeIndex = 0,
            currentAnnotations = emptyMap(),
            currentBookmarksJson = "",
        )

        // Removing display page 0 shifts the page-index-1 bookmark to page 0.
        assertTrue(result.bookmarksJson.contains("\"pageIndex\":0"))
    }

    @Test
    fun `strict file filter pdf filename display and external file behavior persist preferences`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setStrictFileFilter(true)
        viewModel.setUsePdfFileNameAsDisplayName(true)
        viewModel.setExternalFileBehavior("KEEP")
        viewModel.setExternalFileBehavior("TEMPORARY")

        val state = viewModel.uiState.first {
            it.useStrictFileFilter && it.usePdfFileNameAsDisplayName && it.externalFileBehavior == "TEMPORARY"
        }
        assertTrue(state.useStrictFileFilter)
        assertTrue(state.usePdfFileNameAsDisplayName)
        assertEquals("TEMPORARY", state.externalFileBehavior)
        verify { mockEditor.putBoolean("use_strict_file_filter", true) }
        verify { mockEditor.putBoolean("use_pdf_file_name_as_display_name", true) }
        verify { mockEditor.putString("external_file_behavior", "KEEP") }
        verify { mockEditor.putString("external_file_behavior", "TEMPORARY") }
    }

    @Test
    fun `startup removes pending external always-remove file before restoring session`() = runTest(testDispatcher) {
        val pendingUri = "file:///data/user/0/io.github.fpqc.doxa/files/books/external.epub"
        val pendingEntry = """{"bookId":"external-book","uriString":"$pendingUri"}"""
        prefsStringSets["pending_external_file_removals"] = setOf(pendingEntry)
        every { mockPrefs.getString("last_open_book_id", null) } returns "external-book"
        every { mockPrefs.getString("last_open_file_type", null) } returns FileType.EPUB.name

        val completed = kotlinx.coroutines.CompletableDeferred<Unit>()
        every { mockEditor.remove("pending_external_file_removals") } answers {
            completed.complete(Unit)
            mockEditor
        }
        coEvery {
            anyConstructed<RecentFilesRepository>().retireExternalCopy("external-book", pendingUri)
        } returns true
        coEvery { anyConstructed<RecentFilesRepository>().getFileForReading("external-book") } returns null
        val restored = TestMainViewModel(mockApplication)
        try {
            completed.await()
            runCurrent()
            coVerify {
                anyConstructed<RecentFilesRepository>().retireExternalCopy("external-book", pendingUri)
            }
            coVerify(exactly = 0) {
                anyConstructed<RecentFilesRepository>().deleteFilePermanently(listOf("external-book"))
                anyConstructed<BookImporter>().deleteBookByUriString(pendingUri)
            }
            verify(atLeast = 1) { mockEditor.remove("last_open_book_id") }
            verify(atLeast = 1) { mockEditor.remove("last_open_file_type") }
            verify { mockEditor.remove("pending_external_file_removals") }
        } finally {
            restored.clearForTest()
        }
    }

    @Test
    fun `audiobook tts notification tap presents player target without opening the reader`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId("book-1") } returns recentFile("book-1")

        viewModel.openAudiobookTtsNotificationTarget("book-1")
        advanceUntilIdle()

        val state = viewModel.uiState.first { it.pendingAudiobookTtsPlayerTarget?.bookId == "book-1" }
        assertNull(state.selectedBookId)
        assertNull(state.selectedFileType)

        viewModel.dismissAudiobookTtsPlayerTarget("book-1")
        advanceUntilIdle()

        assertNull(viewModel.uiState.first { it.pendingAudiobookTtsPlayerTarget == null }.pendingAudiobookTtsPlayerTarget)
    }

    @Test
    fun `audiobook tts notification tap for missing book reports error without player target`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId("missing-book") } returns null

        viewModel.openAudiobookTtsNotificationTarget("missing-book")
        advanceUntilIdle()

        val state = viewModel.uiState.first {
            it.errorMessage != null && it.pendingAudiobookTtsPlayerTarget == null
        }
        assertEquals("res-${R.string.error_recent_item_not_found}", state.errorMessage)
    }

    @Test
    fun lateReflowCannotOpenOverANewerUnresolvedNotification() = runTest(testDispatcher) {
        val reflow = kotlinx.coroutines.CompletableDeferred<RecentFileItem?>()
        val newer = kotlinx.coroutines.CompletableDeferred<RecentFileItem?>()
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId("pdf_reflow") } coAnswers {
            reflow.await()
        }
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId("newer") } coAnswers {
            newer.await()
        }
        viewModel.generateAndImportReflowFile("pdf", mockk(), "paper", 4)
        runCurrent()
        viewModel.openTtsNotificationTarget("newer", null, null, null, null)
        runCurrent()
        reflow.complete(RecentFileItem("pdf_reflow", null, FileType.HTML, "paper", 1L))
        runCurrent()
        newer.complete(null)
        runCurrent()
        // A stale switch would look up the reflow again and steal the missing-book message.
        coVerify(exactly = 1) { anyConstructed<RecentFilesRepository>().getFileByBookId("pdf_reflow") }
        verify { mockApplication.getString(R.string.error_recent_item_not_found) }
    }

    @Test
    fun newerCoverTapWinsWhileSearchLoadsItsReturnPosition() = runTest(testDispatcher) {
        val old = recentFile("search")
        val path = requireNotNull(old.uriString)
        val started = CountDownLatch(1)
        val release = kotlinx.coroutines.CompletableDeferred<RecentFileItem?>()
        coEvery { anyConstructed<RecentFilesRepository>().getFileForReading(old.bookId) } coAnswers {
            started.countDown()
            release.await()
        }
        mockkStatic(Uri::class)
        try {
            val uri = mockUri(path)
            every { Uri.parse(path) } returns uri
            val scope = viewModel.viewModelScope.coroutineContext.job
            val before = scope.children.toSet()
            val hit = mockk<io.github.fpqc.doxa.shared.search.SharedGlobalSearchHit>()
            viewModel.openLibrarySearchHit(old, hit, "query")
            val requests = scope.children.filterNot { it in before }.toList()
            runCurrent()
            assertTrue(started.await(10, TimeUnit.SECONDS))
            viewModel.onRecentFileClicked(recentFile("newer").copy(isAvailable = false))
            verify { mockApplication.getString(R.string.error_file_location_not_found) }
            release.complete(old)
            requests.forEach { it.join() }
            verify(exactly = 0) { hit.chapterIndex }
        } finally {
            release.complete(null)
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun unavailableSearchHitSkipsBothProviderAndOriginRead() = runTest(testDispatcher) {
        val item = recentFile("offline").copy(sourceFolderUri = "content://folder", isAvailable = false)
        mockkStatic(Uri::class)
        try {
            viewModel.openLibrarySearchHit(item, mockk(), "query")
            runCurrent()
            verify(exactly = 0) { Uri.parse("content://folder") }
            coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().getFileForReading("offline") }
            verify { mockApplication.getString(R.string.error_file_location_not_found) }
        } finally {
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun closingAdmittedLibraryTabWhileReadingItsRowCannotPublishOrOpenTheSibling() = runTest(testDispatcher) {
        val speaking = recentFile("speaking")
        val first = recentFile("first")
        val second = recentFile("second")
        val pending = kotlinx.coroutines.CompletableDeferred<RecentFileItem?>()
        recentFilesFlow.value = listOf(speaking, first, second)
        viewModel.setTabsEnabled(true)
        viewModel.uiState.first { it.rawLibraryFiles.size == 3 && it.isTabsEnabled }
        mockkStatic(Uri::class)
        try {
            for (row in listOf(speaking, first, second)) {
                val path = requireNotNull(row.uriString)
                val uri = mockUri(path)
                every { Uri.parse(path) } returns uri
                coEvery { anyConstructed<RecentFilesRepository>().getFileForReading(row.bookId) } coAnswers {
                    pending.await()
                }
                viewModel.onRecentFileClicked(row)
                runCurrent()
            }
            viewModel.uiState.first { it.selectedBookId == second.bookId && it.textOpenTabIds.size == 3 }
            coVerify(exactly = 1) { anyConstructed<RecentFilesRepository>().getFileForReading(second.bookId) }
            ttsStateFlow.value = TtsPlaybackManager.TtsState(
                isPlaying = true, currentText = "Speech", bookId = speaking.bookId,
            )
            assertTrue(viewModel.ttsController.ttsState.value.isPlaying)
            viewModel.closeTabFromLibrary(speaking.bookId)
            val reading = viewModel.uiState.first { it.textOpenTabIds == listOf(first.bookId, second.bookId) }
            assertEquals(second.bookId, reading.activeTextTabBookId)
            assertEquals(second.bookId, reading.selectedBookId)
            assertTrue(reading.isLoading)

            viewModel.closeTabFromLibrary(second.bookId)
            val closed = viewModel.uiState.first { it.textOpenTabIds == listOf(first.bookId) && !it.isLoading }
            assertEquals(first.bookId, closed.activeTextTabBookId)
            assertNull(closed.selectedBookId)
            assertNull(closed.selectedEpubUri)
            pending.complete(null)
            runCurrent()
            verify(exactly = 0) { anyConstructed<TtsController>().pause() }
            verify(exactly = 0) { anyConstructed<TtsController>().stop(any()) }
            verify(exactly = 0) { mockEditor.putString("last_open_book_id", any()) }
            coVerify(exactly = 1) { anyConstructed<RecentFilesRepository>().getFileForReading(first.bookId) }
        } finally {
            pending.cancel()
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun unavailableFolderTapNeverDeletesTheCurrentLibraryRow() = runTest(testDispatcher) {
        // Even an unsuperseded tap can outlive a grant or a same-ID reimport.
        pauseFolderLookup(search = false) {}
        coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().deleteFilePermanently(any()) }
        verify { mockApplication.getString(R.string.error_file_location_not_found) }
    }

    @Test
    fun `a superseded folder lookup cannot delete the old row or post its banner`() =
        runTest(testDispatcher) {
            pauseFolderLookup(search = false) {
                // A failed second tap supersedes the first without starting a reader.
                viewModel.onRecentFileClicked(recentFile("new").copy(isAvailable = false))
            }
            coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().deleteFilePermanently(listOf("old")) }
            verify(exactly = 0) { mockApplication.getString(R.string.banner_file_deleted_from_folder) }
        }

    @Test
    fun `closing while resolving a search hit suppresses the stale location error`() =
        runTest(testDispatcher) {
            pauseFolderLookup(search = true) { viewModel.clearSelectedFile() }
            verify(exactly = 0) { mockApplication.getString(R.string.error_file_location_not_found) }
        }

    private suspend fun TestScope.pauseFolderLookup(search: Boolean, interrupt: () -> Unit) {
        advanceUntilIdle()
        val source = "content://folder"
        val item = recentFile("old").copy(sourceFolderUri = source)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        mockkStatic(Uri::class)
        try {
            every { Uri.parse(source) } answers {
                started.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                throw IllegalArgumentException("Unavailable location")
            }
            val scope = viewModel.viewModelScope.coroutineContext.job
            val before = scope.children.toSet()
            if (search) viewModel.openLibrarySearchHit(item, mockk(), "query")
            else viewModel.onRecentFileClicked(item)
            val pending = scope.children.filterNot { it in before }.toList()
            runCurrent()
            assertTrue(started.await(10, TimeUnit.SECONDS))
            interrupt()
            release.countDown()
            pending.forEach { it.join() }
        } finally {
            release.countDown()
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun repeatedReaderOpensReachTheParserWithoutANavigationCollector() = runTest(testDispatcher) {
        val row = recentFile("repeated")
        val path = requireNotNull(row.uriString)
        val uri = mockUri(path)
        val resolver = mockk<ContentResolver>()
        every { mockApplication.contentResolver } returns resolver
        every { resolver.query(uri, null, null, null, null) } returns null
        mockkStatic(Uri::class)
        every { Uri.parse(path) } returns uri
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId(row.bookId) } returns row
        coEvery { anyConstructed<RecentFilesRepository>().getFileForReading(row.bookId) } returns null
        mockkConstructor(ReflowBookOpener::class)
        // Stop at parsing, before any real file or metadata writes.
        var attempts = 0
        coEvery { anyConstructed<ReflowBookOpener>().open(FileType.EPUB, row.bookId, any(), uri) } answers {
            attempts++
            throw java.io.IOException("Synthetic unreadable EPUB")
        }
        val reader = TestMainViewModel(mockApplication)
        try {
            // The old unconsumed channel suspended open 65 before reaching the parser.
            repeat(70) {
                reader.openTtsNotificationTarget(row.bookId, null, null, null, null)
                runCurrent()
                assertEquals(it + 1, attempts)
            }
            verify(exactly = 0) { resolver.query(uri, null, null, null, null) }
        } finally {
            reader.clearForTest()
        }
    }

    @Test
    fun startupAndReaderCloseLeaveTheOldReviewCounterUntouched() = runTest(testDispatcher) {
        viewModel.clearSelectedFile()
        runCurrent()
        verify(exactly = 0) { mockPrefs.getInt("app_open_count", any()) }
        verify(exactly = 0) { mockEditor.putInt("app_open_count", any()) }
        verify(exactly = 0) { mockEditor.remove("app_open_count") }
    }

    private fun externalPdfIntent(uri: Uri): android.content.Intent {
        mockkStatic(Uri::class)
        val path = uri.toString()
        every { Uri.parse(path) } returns uri
        return mockk {
            every { action } returns android.content.Intent.ACTION_VIEW
            every { data } returns uri
            every { type } returns "application/pdf"
            every { extras } returns null
            every { clipData } returns null
            every { flags } returns 0
        }
    }

    @Test
    fun `temporary external pdf opens directly without importing or adding to library`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val externalUri = mockUri("content://external/temp.pdf", path = "/temp.pdf", lastPathSegment = "temp.pdf")
        val resolver = mockk<ContentResolver>()
        every { mockApplication.contentResolver } returns resolver
        every { resolver.getType(externalUri) } returns "application/pdf"
        every { resolver.query(externalUri, null, null, null, null) } returns null
        coEvery { anyConstructed<RecentFilesRepository>().getFileByBookId(match { it.startsWith("temporary-") }) } returns null

        viewModel.openExternalIntent(externalPdfIntent(externalUri), temporary = true)
        advanceUntilIdle()

        val selected = viewModel.uiState.first { it.selectedBookId?.startsWith("temporary-") == true && it.selectedPdfUri != null }
        assertEquals(externalUri, selected.selectedPdfUri)
        assertEquals(null, selected.externalCopyPrompt)
        coVerify(exactly = 0) { anyConstructed<BookImporter>().importBook(any()) }
        coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().addRecentFile(any()) }
        verify(exactly = 0) { mockEditor.putStringSet("pending_external_file_removals", any()) }
    }

    @Test
    fun `closing temporary external direct book signals activity finish without library cleanup`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val externalUri = mockUri("content://external/temp.pdf", path = "/temp.pdf", lastPathSegment = "temp.pdf")
        val resolver = mockk<ContentResolver>()
        every { mockApplication.contentResolver } returns resolver
        every { resolver.getType(externalUri) } returns "application/pdf"
        every { resolver.query(externalUri, null, null, null, null) } returns null

        viewModel.openExternalIntent(externalPdfIntent(externalUri), temporary = true)
        advanceUntilIdle()
        val selected = viewModel.uiState.first { it.selectedBookId?.startsWith("temporary-") == true }
        val finishEvent = async { viewModel.temporaryExternalOpenFinished.first() }

        viewModel.clearSelectedFile()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.value.externalCopyPrompt)
        coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().deleteFilePermanently(listOf(selected.selectedBookId!!)) }
        coVerify(exactly = 0) { anyConstructed<RecentFilesRepository>().retireExternalCopy(any(), any()) }
        coVerify(exactly = 0) { anyConstructed<BookImporter>().deleteBookByUriString("content://external/temp.pdf") }
        assertEquals(Unit, finishEvent.await())
    }

    @Test
    fun `screen capture protection persists and updates state`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.setScreenCaptureProtectionEnabled(true)

        val enabledState = viewModel.uiState.first { it.isScreenCaptureProtectionEnabled }
        assertTrue(enabledState.isScreenCaptureProtectionEnabled)
        verify { mockEditor.putBoolean("screen_capture_protection_enabled", true) }

        viewModel.setScreenCaptureProtectionEnabled(false)

        val disabledState = viewModel.uiState.first { !it.isScreenCaptureProtectionEnabled }
        assertFalse(disabledState.isScreenCaptureProtectionEnabled)
        verify { mockEditor.putBoolean("screen_capture_protection_enabled", false) }
    }

    @Test
    fun `setSortOrder persists preference and reorders library while keeping recents by recency`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val beta = recentFile("beta", title = "Beta", timestamp = 3L)
        val alpha = recentFile("alpha", title = "Alpha", timestamp = 1L)
        val gamma = recentFile("gamma", title = "Gamma", timestamp = 2L, isRecent = false)
        recentFilesFlow.value = listOf(beta, alpha, gamma)
        viewModel.uiState.first { it.rawLibraryFiles.size == 3 }

        viewModel.setSortOrder(SortOrder.TITLE_ASC)
        val state = viewModel.uiState.first {
            it.sortOrder == SortOrder.TITLE_ASC &&
                it.allRecentFiles.map { item -> item.bookId } == listOf("alpha", "beta", "gamma")
        }

        assertEquals(listOf("beta", "alpha"), state.recentFiles.map { it.bookId })
        assertEquals(listOf("alpha", "beta", "gamma"), state.allRecentFiles.map { it.bookId })
        verify { mockEditor.putString("sort_order", SortOrder.TITLE_ASC.name) }
    }

    @Test
    fun `navigateToFolderSync opens Library Beta folders section without a retired page index`() =
        runTest(testDispatcher) {
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            viewModel.navigateToFolderSync()

            val state = viewModel.uiState.first {
                it.unifiedLibrarySection ==
                    io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection.FOLDERS.persistedValue
            }
            assertEquals(0, state.libraryScreenStartPage)
        }

    @Test
    fun `create shelf dialog state opens and dismisses`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.shelves.showCreateShelfDialog()
        val openedState = viewModel.uiState.first { it.showCreateShelfDialog }
        assertTrue(openedState.showCreateShelfDialog)

        viewModel.shelves.dismissCreateShelfDialog()
        val dismissedState = viewModel.uiState.first { !it.showCreateShelfDialog }
        assertFalse(dismissedState.showCreateShelfDialog)
    }

    @Test
    fun `selectAllRecentFiles toggles only visible recent home items`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val recent = recentFile("recent", isRecent = true)
        val notRecent = recentFile("not_recent", isRecent = false)
        recentFilesFlow.value = listOf(recent, notRecent)
        viewModel.uiState.first { it.rawLibraryFiles.size == 2 }

        viewModel.selectAllRecentFiles()
        val selectedState = viewModel.uiState.first {
            it.contextualActionItems.bookIds() == setOf("recent")
        }

        assertEquals(setOf("recent"), selectedState.contextualActionItems.bookIds())

        viewModel.selectAllRecentFiles()
        val clearedState = viewModel.uiState.first { it.contextualActionItems.isEmpty() }

        assertTrue(clearedState.contextualActionItems.isEmpty())
    }

    @Test
    fun `selectAllLibraryFiles toggles all filtered library items`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val pdf = recentFile("pdf", type = FileType.PDF)
        val epub = recentFile("epub", type = FileType.EPUB)
        recentFilesFlow.value = listOf(pdf, epub)
        viewModel.uiState.first { it.rawLibraryFiles.size == 2 }

        viewModel.updateLibraryFilters(LibraryFilters(fileTypes = setOf(FileType.PDF)))
        viewModel.uiState.first { it.allRecentFiles.bookIds() == setOf("pdf") }
        viewModel.selectAllLibraryFiles()
        val selectedState = viewModel.uiState.first {
            it.contextualActionItems.bookIds() == setOf("pdf")
        }

        assertEquals(setOf("pdf"), selectedState.contextualActionItems.bookIds())
    }

    @Test
    fun `selectAllLibraryFiles clears selection when all visible library items are already selected`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val first = recentFile("first")
        val second = recentFile("second")
        recentFilesFlow.value = listOf(first, second)
        viewModel.uiState.first { it.rawLibraryFiles.size == 2 }

        viewModel.selectAllLibraryFiles()
        viewModel.uiState.first { it.contextualActionItems.bookIds() == setOf("first", "second") }
        viewModel.selectAllLibraryFiles()
        val clearedState = viewModel.uiState.first { it.contextualActionItems.isEmpty() }

        assertTrue(clearedState.contextualActionItems.isEmpty())
    }

    @Test
    fun `togglePinForContextualItems pins selected home items and clears selection`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("book")
        recentFilesFlow.value = listOf(book)
        viewModel.uiState.first { it.rawLibraryFiles.size == 1 }

        viewModel.onRecentItemLongPress(book)
        viewModel.togglePinForContextualItems(isHome = true)
        val pinnedState = viewModel.uiState.first {
            it.pinnedHomeBookIds == setOf("book") && it.contextualActionItems.isEmpty()
        }

        assertEquals(setOf("book"), pinnedState.pinnedHomeBookIds)
        assertTrue(pinnedState.contextualActionItems.isEmpty())
        verify { mockEditor.putStringSet("pinned_home_books", setOf("book")) }
    }

    @Test
    fun `togglePinForContextualItems unpins when every selected item is already pinned`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("book")
        recentFilesFlow.value = listOf(book)
        viewModel.uiState.first { it.rawLibraryFiles.size == 1 }

        viewModel.onRecentItemLongPress(book)
        viewModel.togglePinForContextualItems(isHome = true)
        viewModel.uiState.first { it.pinnedHomeBookIds == setOf("book") }
        viewModel.onRecentItemLongPress(book)
        viewModel.togglePinForContextualItems(isHome = true)
        val state = viewModel.uiState.first {
            it.pinnedHomeBookIds.isEmpty() && it.contextualActionItems.isEmpty()
        }

        assertTrue(state.pinnedHomeBookIds.isEmpty())
        verify { mockEditor.putStringSet("pinned_home_books", emptySet<String>()) }
    }

    @Test
    fun `clearContextualAction clears selected books without disturbing pinned state`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("book")
        recentFilesFlow.value = listOf(book)
        viewModel.uiState.first { it.rawLibraryFiles.size == 1 }

        viewModel.onRecentItemLongPress(book)
        viewModel.uiState.first { it.contextualActionItems.bookIds() == setOf("book") }
        viewModel.clearContextualAction()
        val state = viewModel.uiState.first { it.contextualActionItems.isEmpty() }

        assertTrue(state.contextualActionItems.isEmpty())
        assertTrue(state.pinnedHomeBookIds.isEmpty())
        assertTrue(state.pinnedLibraryBookIds.isEmpty())
    }

    @Test
    fun `togglePinForContextualItems pins selected library items separately from home pins`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("library_book")
        recentFilesFlow.value = listOf(book)
        viewModel.uiState.first { it.rawLibraryFiles.size == 1 }

        viewModel.onRecentItemLongPress(book)
        viewModel.togglePinForContextualItems(isHome = false)
        val state = viewModel.uiState.first {
            it.pinnedLibraryBookIds == setOf("library_book") && it.contextualActionItems.isEmpty()
        }

        assertEquals(setOf("library_book"), state.pinnedLibraryBookIds)
        assertTrue(state.pinnedHomeBookIds.isEmpty())
        verify { mockEditor.putStringSet("pinned_library_books", setOf("library_book")) }
    }

    @Test
    fun `updateLibraryFilters updates state and persists every filter dimension`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val filters = LibraryFilters(
            fileTypes = setOf(FileType.PDF, FileType.EPUB),
            sourceFolders = setOf("IN_APP_STORAGE", "content://sync"),
            readStatus = ReadStatusFilter.COMPLETED,
            tagIds = setOf("favorite")
        )

        viewModel.updateLibraryFilters(filters)

        val state = viewModel.uiState.first { it.libraryFilters == filters }
        assertEquals(filters, state.libraryFilters)
        verify { mockEditor.putStringSet(KEY_FILTER_FILE_TYPES, setOf("PDF", "EPUB")) }
        verify { mockEditor.putStringSet(KEY_FILTER_FOLDERS, filters.sourceFolders) }
        verify { mockEditor.putString(KEY_FILTER_READ_STATUS, ReadStatusFilter.COMPLETED.name) }
        verify { mockEditor.putStringSet(KEY_FILTER_TAG_IDS, filters.tagIds) }
    }

    @Test
    fun `updateLibraryFilters drops unknown file type before state and prefs`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val requested = LibraryFilters(
            fileTypes = setOf(FileType.PDF, FileType.UNKNOWN),
            sourceFolders = setOf("content://sync"),
            readStatus = ReadStatusFilter.IN_PROGRESS,
            tagIds = setOf("favorite")
        )
        val expected = requested.copy(fileTypes = setOf(FileType.PDF))

        viewModel.updateLibraryFilters(requested)

        val state = viewModel.uiState.first { it.libraryFilters == expected }
        assertEquals(expected, state.libraryFilters)
        assertFalse(FileType.UNKNOWN in state.libraryFilters.fileTypes)
        verify { mockEditor.putStringSet(KEY_FILTER_FILE_TYPES, setOf("PDF")) }
    }

    @Test
    fun `saved library file filters drop stale unknown values during restore`() = runTest(testDispatcher) {
        every { mockPrefs.getStringSet(KEY_FILTER_FILE_TYPES, any()) } returns mutableSetOf("PDF", "UNKNOWN")

        val restored = TestMainViewModel(mockApplication)
        try {
            assertEquals(setOf(FileType.PDF), restored.uiState.value.libraryFilters.fileTypes)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `older library choices restore safely without reopening the standalone shelf`() {
        every { mockPrefs.getString("sort_order", any()) } returns "RETIRED"
        every { mockPrefs.getString(KEY_FILTER_READ_STATUS, any()) } returns "RETIRED"
        every { mockPrefs.getString("add_books_source", any()) } returns "RETIRED"
        every { mockPrefs.getString("last_viewing_shelf_id", any()) } returns "old"
        every { mockPrefs.getInt(KEY_MAIN_SCREEN_START_PAGE, 0) } returns Int.MAX_VALUE
        assertEquals(2, mockPrefs.readMainPage())
        every { mockPrefs.getInt(KEY_LIBRARY_SCREEN_START_PAGE, 0) } returns Int.MAX_VALUE
        val library = mockPrefs.readLibraryState()
        assertEquals(SortOrder.RECENT, library.sortOrder)
        assertEquals(ReadStatusFilter.ALL, library.filters.readStatus)
        assertEquals(if (BuildConfig.IS_OFFLINE) 2 else 3, library.libraryPage)
        val shelf = mockPrefs.readLibraryShelfState()
        assertEquals(null, shelf.viewingShelfId)
        assertEquals(AddBooksSource.UNSHELVED, shelf.addBooksSource)
    }

    @Test
    fun `listen unified library section survives restore without clamping to catalogs`() = runTest(testDispatcher) {
        every { mockPrefs.getInt(KEY_UNIFIED_LIBRARY_SECTION, 0) } returns 4

        val restored = TestMainViewModel(mockApplication)
        try {
            advanceUntilIdle()
            assertEquals(4, restored.uiState.value.unifiedLibrarySection)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `library destination persists separately from home`() = runTest(testDispatcher) {
        val library = UnifiedLibrarySection.LIBRARY.persistedValue
        viewModel.setUnifiedLibrarySection(library)
        verify { mockEditor.putInt(KEY_UNIFIED_LIBRARY_SECTION, library) }
        every { mockPrefs.getInt(KEY_UNIFIED_LIBRARY_SECTION, 0) } returns library
        val restored = TestMainViewModel(mockApplication)
        try {
            advanceUntilIdle()
            assertEquals(library, restored.uiState.value.unifiedLibrarySection)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `tags unified library section survives restore`() = runTest(testDispatcher) {
        val tagsSection = io.github.fpqc.doxa.shared.ui.MobileUnifiedLibrarySection.TAGS.persistedValue
        every { mockPrefs.getInt(KEY_UNIFIED_LIBRARY_SECTION, 0) } returns tagsSection

        val restored = TestMainViewModel(mockApplication)
        try {
            advanceUntilIdle()
            assertEquals(tagsSection, restored.uiState.value.unifiedLibrarySection)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `shelf list layout defaults to rows and survives restore`() = runTest(testDispatcher) {
        assertTrue(viewModel.uiState.value.unifiedShelfListView)

        viewModel.setUnifiedShelfListView(false)
        verify { mockEditor.putBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, false) }

        every { mockPrefs.getBoolean(KEY_UNIFIED_LIBRARY_SHELF_LIST_VIEW, true) } returns false

        val restored = TestMainViewModel(mockApplication)
        try {
            advanceUntilIdle()
            assertFalse(restored.uiState.value.unifiedShelfListView)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `unified library list view survives restore and changes persist`() = runTest(testDispatcher) {
        assertEquals(LibraryLayout.SMALL_ROWS, viewModel.uiState.value.libraryLayout)
        viewModel.setLibraryLayout(LibraryLayout.LARGE_ROWS)
        verify { mockEditor.putString(KEY_LIBRARY_LAYOUT, "LARGE_ROWS") }

        every { mockPrefs.getString(KEY_LIBRARY_LAYOUT, null) } returns "LARGE_ROWS"

        val restored = TestMainViewModel(mockApplication)
        try {
            advanceUntilIdle()
            assertEquals(LibraryLayout.LARGE_ROWS, restored.uiState.value.libraryLayout)
        } finally {
            restored.clearForTest()
            testDispatcher.scheduler.advanceUntilIdle()
        }
    }

    @Test
    fun `updateLibraryFilters clears active filters and persists empty dimensions`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        viewModel.updateLibraryFilters(
            LibraryFilters(
                fileTypes = setOf(FileType.PDF),
                sourceFolders = setOf("content://sync"),
                readStatus = ReadStatusFilter.IN_PROGRESS,
                tagIds = setOf("favorite")
            )
        )
        viewModel.uiState.first { it.libraryFilters.isActive }

        viewModel.updateLibraryFilters(LibraryFilters())
        val state = viewModel.uiState.first { !it.libraryFilters.isActive }

        assertEquals(LibraryFilters(), state.libraryFilters)
        verify { mockEditor.putStringSet(KEY_FILTER_FILE_TYPES, emptySet<String>()) }
        verify { mockEditor.putStringSet(KEY_FILTER_FOLDERS, emptySet<String>()) }
        verify { mockEditor.putString(KEY_FILTER_READ_STATUS, ReadStatusFilter.ALL.name) }
        verify { mockEditor.putStringSet(KEY_FILTER_TAG_IDS, emptySet<String>()) }
    }

    @Test
    fun `tag selection ignores empty targets and closes after opening`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.openTagSelection(emptySet())
        assertTrue(viewModel.uiState.value.showTagSelectionDialogFor.isEmpty())

        viewModel.openTagSelection(setOf("book"))
        val openedState = viewModel.uiState.first { it.showTagSelectionDialogFor == setOf("book") }
        assertEquals(setOf("book"), openedState.showTagSelectionDialogFor)

        viewModel.closeTagSelection()
        val closedState = viewModel.uiState.first { it.showTagSelectionDialogFor.isEmpty() }
        assertTrue(closedState.showTagSelectionDialogFor.isEmpty())
    }

    @Test
    fun `toggleTagForBooks assigns and removes tags for sanitized book ids`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.toggleTagForBooks("favorite", setOf(" book ", "", "other"), assign = true)
        advanceUntilIdle()
        coVerify { anyConstructed<AndroidLibraryMutationStore>().assignTagToBooks("favorite", setOf("book", "other")) }

        viewModel.toggleTagForBooks("favorite", setOf("book"), assign = false)
        advanceUntilIdle()
        coVerify { anyConstructed<AndroidLibraryMutationStore>().removeTagFromBooks("favorite", setOf("book")) }

        viewModel.toggleTagForBooks(" ", setOf("book"), assign = true)
        advanceUntilIdle()
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().assignTagToBooks(" ", any()) }
    }

    @Test
    fun deletingATagWhileFiltersChangeUsesCurrentFiltersWithoutAnActiveProjection() = runTest(testDispatcher) {
        val stale = setOf("favorite", "old")
        prefsStringSets[KEY_FILTER_TAG_IDS] = stale
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val resume = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { anyConstructed<AndroidLibraryMutationStore>().deleteTag("favorite") } coAnswers {
            entered.complete(Unit)
            resume.await()
        }
        val restored = TestMainViewModel(mockApplication)
        try {
            restored.deleteTag("favorite")
            entered.await()
            val current = LibraryFilters(fileTypes = setOf(FileType.PDF), tagIds = setOf("favorite", "new"))
            restored.updateLibraryFilters(current)
            // No UI collector. WhileSubscribed still holds the initial snapshot.
            assertEquals(stale, restored.uiState.value.libraryFilters.tagIds)
            resume.complete(Unit)
            advanceUntilIdle()
            verify { mockEditor.putStringSet(KEY_FILTER_TAG_IDS, setOf("new")) }
            verify(exactly = 0) { mockEditor.putStringSet(KEY_FILTER_TAG_IDS, setOf("old")) }
            val updated = restored.uiState.first { it.libraryFilters.tagIds != stale }
            assertEquals(current.copy(tagIds = setOf("new")), updated.libraryFilters)
        } finally {
            resume.complete(Unit)
            restored.clearForTest()
        }
    }

    @Test
    fun `deleteTag deletes tag and removes it from persisted filters`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        viewModel.updateLibraryFilters(LibraryFilters(tagIds = setOf("favorite", "keep")))
        viewModel.uiState.first { it.libraryFilters.tagIds == setOf("favorite", "keep") }

        viewModel.deleteTag(" favorite ")
        advanceUntilIdle()

        coVerify { anyConstructed<AndroidLibraryMutationStore>().deleteTag("favorite") }
        val filteredState = viewModel.uiState.first { it.libraryFilters.tagIds == setOf("keep") }
        assertEquals(setOf("keep"), filteredState.libraryFilters.tagIds)
        verify { mockEditor.putStringSet(KEY_FILTER_TAG_IDS, setOf("keep")) }
    }
    @Test
    fun `add selected to shelf dialog ignores empty targets and dismisses cleanly`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.shelves.openAddSelectedToShelf(emptySet())
        assertTrue(viewModel.uiState.value.showAddSelectedToShelfDialogFor.isEmpty())

        viewModel.shelves.openAddSelectedToShelf(setOf(" book ", "", "other"))
        val openedState = viewModel.uiState.first {
            it.showAddSelectedToShelfDialogFor == setOf("book", "other")
        }
        assertEquals(setOf("book", "other"), openedState.showAddSelectedToShelfDialogFor)

        viewModel.shelves.closeAddSelectedToShelf()
        val closedState = viewModel.uiState.first { it.showAddSelectedToShelfDialogFor.isEmpty() }
        assertTrue(closedState.showAddSelectedToShelfDialogFor.isEmpty())
    }

    @Test
    fun `addSelectedBooksToShelves adds selected books to mutable shelves and clears selection`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("book")
        recentFilesFlow.value = listOf(book)
        shelvesFlow.value = listOf(
            shelfEntity("manual", "Manual"),
            shelfEntity("other", "Other")
        )
        viewModel.uiState.first { it.recentFiles.any { item -> item.bookId == "book" } }
        viewModel.uiState.first { state ->
            state.shelves.any { it.id == "manual" } && state.shelves.any { it.id == "other" }
        }
        viewModel.onRecentItemLongPress(book)
        viewModel.shelves.openAddSelectedToShelf(setOf("book"))
        viewModel.uiState.first {
            it.contextualActionItems.any { item -> item.bookId == "book" } &&
                it.showAddSelectedToShelfDialogFor == setOf("book")
        }

        viewModel.shelves.addSelectedBooksToShelves(setOf(" manual ", "other"), setOf(" book "))
        advanceUntilIdle()

        coVerify { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", setOf("book")) }
        coVerify { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("other", setOf("book")) }
        val clearedState = viewModel.uiState.first {
            it.showAddSelectedToShelfDialogFor.isEmpty() && it.contextualActionItems.isEmpty()
        }
        assertTrue(clearedState.showAddSelectedToShelfDialogFor.isEmpty())
        assertTrue(clearedState.contextualActionItems.isEmpty())
    }

    @Test
    fun `addSelectedBooksToShelves ignores invalid shelves and empty books`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        shelvesFlow.value = listOf(shelfEntity("manual", "Manual"))
        viewModel.uiState.first { it.shelves.any { shelf -> shelf.id == "manual" } }

        viewModel.shelves.openAddSelectedToShelf(setOf("book"))
        viewModel.shelves.addSelectedBooksToShelves(setOf("unshelved", "tag_favorite", ""), setOf("book"))
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showAddSelectedToShelfDialogFor.isEmpty())

        viewModel.shelves.addSelectedBooksToShelves(setOf("manual"), emptySet())
        advanceUntilIdle()

        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf(any(), any()) }
    }

    @Test
    fun `createShelf adds pending selected books to the new shelf and clears selection`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val book = recentFile("book")
        recentFilesFlow.value = listOf(book)
        viewModel.uiState.first { it.recentFiles.any { item -> item.bookId == "book" } }
        viewModel.onRecentItemLongPress(book)
        viewModel.shelves.showCreateShelfDialogForSelectedBooks(setOf(" book "))
        viewModel.uiState.first {
            it.showCreateShelfDialog && it.createShelfSelectedBookIds == setOf("book")
        }

        viewModel.shelves.createShelf("New shelf")
        advanceUntilIdle()

        coVerify { anyConstructed<AndroidLibraryMutationStore>().createShelf(match { it.name == "New shelf" }, any()) }
        coVerify { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf(any(), setOf("book")) }
        val clearedState = viewModel.uiState.first {
            !it.showCreateShelfDialog &&
                it.createShelfSelectedBookIds.isEmpty() &&
                it.contextualActionItems.isEmpty()
        }
        assertFalse(clearedState.showCreateShelfDialog)
        assertTrue(clearedState.createShelfSelectedBookIds.isEmpty())
        assertTrue(clearedState.contextualActionItems.isEmpty())
    }

    @Test
    fun `unified shelf actions use explicit targets and do not change the retired page indices`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        coEvery { anyConstructed<AndroidLibraryMutationStore>().renameShelf(any(), any()) } just Runs
        shelvesFlow.value = listOf(shelfEntity("manual", "Manual"))
        viewModel.uiState.first { state -> state.shelves.any { it.id == "manual" } }

        viewModel.shelves.renameShelf("manual", " New name ")
        viewModel.shelves.renameShelf("manual", "   ")
        viewModel.shelves.renameShelf("unshelved", "Invalid")
        advanceUntilIdle()
        coVerify(exactly = 1) { anyConstructed<AndroidLibraryMutationStore>().renameShelf("manual", "New name") }
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().renameShelf("unshelved", any()) }

        viewModel.shelves.deleteShelf("manual")
        viewModel.shelves.deleteShelf("unshelved")
        advanceUntilIdle()
        coVerify(exactly = 1) { anyConstructed<AndroidLibraryMutationStore>().deleteShelf("manual") }
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().deleteShelf("unshelved") }
        assertEquals(0, viewModel.uiState.value.mainScreenStartPage)
        assertEquals(0, viewModel.uiState.value.libraryScreenStartPage)
    }

    private suspend fun prepareShelfPicker() {
        shelvesFlow.value = listOf(shelfEntity("manual", "Manual"), shelfEntity("other", "Other"))
        viewModel.uiState.first { state -> state.shelves.any { it.id == "other" } }
        viewModel.shelves.startAdding("manual")
    }

    @Test
    fun shelfPickerKeepsSourceAndSelectionWhenTheScreenResubscribes() = runTest(testDispatcher) {
        prepareShelfPicker()
        val shelves = viewModel.shelves
        val owner = requireNotNull(shelves.addDraft)
        shelves.toggleBookSelectionForAdding(owner, "loose")
        shelves.setAddBooksSource(owner, AddBooksSource.ALL_BOOKS)
        val selected = viewModel.uiState.first { it.addBooksSource == AddBooksSource.ALL_BOOKS }
        assertNull(selected.viewingShelfId)
        assertEquals(setOf("loose"), viewModel.shelves.addDraft?.ids)
        verify { mockEditor.putString("add_books_source", AddBooksSource.ALL_BOOKS.name) }
    }

    @Test
    fun shelfPickerMaintainsInsertionOrderAndDiscardsCancelledDrafts() = runTest(testDispatcher) {
        prepareShelfPicker()
        val shelves = viewModel.shelves
        val owner = requireNotNull(shelves.addDraft)
        for (book in listOf("one", "two", "one", "one")) shelves.toggleBookSelectionForAdding(owner, book)
        assertEquals(listOf("two", "one"), shelves.addDraft?.ids?.toList())
        shelves.cancelAdding(owner)
        assertNull(shelves.addDraft)
        shelves.startAdding("other")
        shelves.toggleBookSelectionForAdding(owner, "stale")
        shelves.cancelAdding(owner)
        assertEquals("other", shelves.addDraft?.shelfId)
        assertTrue(shelves.addDraft!!.ids.isEmpty())
        shelves.addBooksToShelf(requireNotNull(shelves.addDraft))
        advanceUntilIdle()
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf(any(), any()) }
    }

    @Test
    fun shelfPickerSavesOnlyItsTargetAndExits() = runTest(testDispatcher) {
        prepareShelfPicker()
        val shelves = viewModel.shelves
        val owner = requireNotNull(shelves.addDraft)
        shelves.toggleBookSelectionForAdding(owner, "loose")
        shelves.addBooksToShelf(LibraryShelves.AddDraft("other"))
        shelves.addBooksToShelf(owner)
        advanceUntilIdle()
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("other", any()) }
        coVerify(exactly = 1) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", setOf("loose")) }
        assertNull(shelves.addDraft)
    }

    @Test
    fun shelfPickerRejectsGeneratedShelves() = runTest(testDispatcher) {
        viewModel.shelves.startAdding("unshelved")
        viewModel.shelves.toggleBookSelectionForAdding(LibraryShelves.AddDraft("unshelved"), "loose")
        viewModel.shelves.addBooksToShelf(LibraryShelves.AddDraft("unshelved"))
        advanceUntilIdle()
        assertNull(viewModel.shelves.addDraft)
        coVerify(exactly = 0) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf(any(), any()) }
    }

    @Test
    fun finishingAnOldWriteCannotClearAReopenedDraft() = runTest(testDispatcher) {
        prepareShelfPicker()
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        coEvery { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", any()) } coAnswers {
            started.complete(Unit)
            release.await()
        }
        val shelves = viewModel.shelves
        val owner = requireNotNull(shelves.addDraft)
        shelves.toggleBookSelectionForAdding(owner, "one")
        shelves.addBooksToShelf(owner)
        started.await()
        shelves.addBooksToShelf(owner)
        shelves.cancelAdding(owner)
        shelves.startAdding("manual")
        val reopened = requireNotNull(shelves.addDraft)
        shelves.toggleBookSelectionForAdding(reopened, "one")
        shelves.toggleBookSelectionForAdding(owner, "stale")
        shelves.addBooksToShelf(owner)
        shelves.cancelAdding(owner)
        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(setOf("one"), shelves.addDraft?.ids)
        coVerify(exactly = 1) { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", any()) }
    }


    @Test
    fun failedShelfWriteKeepsPicksUntilRetry() = runTest(testDispatcher) {
        prepareShelfPicker()
        val shelves = viewModel.shelves
        val owner = requireNotNull(shelves.addDraft)
        shelves.toggleBookSelectionForAdding(owner, "one")
        coEvery { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", any()) } throws
            IllegalStateException("store unavailable")
        shelves.addBooksToShelf(owner)
        advanceUntilIdle()
        assertTrue(requireNotNull(shelves.addDraft).failed)
        assertEquals(setOf("one"), shelves.addDraft?.ids)
        coEvery { anyConstructed<AndroidLibraryMutationStore>().addBooksToShelf("manual", any()) } just Runs
        shelves.addBooksToShelf(owner)
        advanceUntilIdle()
        assertNull(shelves.addDraft)
    }

    @Test
    fun newViewModelDoesNotInheritDraft() = runTest(testDispatcher) {
        prepareShelfPicker()
        val shelves = viewModel.shelves
        shelves.toggleBookSelectionForAdding(requireNotNull(shelves.addDraft), "one")
        val restored = TestMainViewModel(mockApplication)
        try {
            assertNull(restored.shelves.addDraft)
        } finally {
            restored.clearForTest()
        }
    }

    @Test
    fun `removeContextualItemsFromShelf removes selected books from the current mutable shelf`() = runTest(testDispatcher) {
        val book = recentFile("book")
        val state = MutableStateFlow(ReaderScreenState(
            shelfState = AppShelfState(viewingShelfId = "manual"),
            contextualActionItems = setOf(book),
        ))
        val store = mockk<io.github.fpqc.doxa.shared.LibraryMutationStore>(relaxed = true)
        val controller = io.github.fpqc.doxa.shared.LibraryMutationController(store, { "new-id" }, { 1L })
        val shelves = LibraryShelves(this, mockPrefs, controller, state, state)

        shelves.removeContextualItemsFromShelf()
        advanceUntilIdle()

        coVerify { store.removeBooksFromShelf("manual", setOf("book")) }
        assertTrue(state.value.contextualActionItems.isEmpty())
    }

    @Test
    fun `appearance restores legacy dimming and prefers an explicit seed over dynamic color`() {
        every { mockPrefs.getFloat("app_text_dim_factor", 1f) } returns 0.8f
        every { mockPrefs.getFloat("app_text_dim_factor_dark", 0.8f) } returns 0.5f
        every { mockPrefs.getBoolean("app_dynamic_color", false) } returns true
        assertEquals(null, mockPrefs.readAppAppearance().seedColor)
        every { mockPrefs.contains("app_seed_color") } returns true
        every { mockPrefs.getInt("app_seed_color", 0) } returns Color.Red.toArgb()
        val restored = mockPrefs.readAppAppearance()
        assertEquals(Color.Red, restored.seedColor)
        assertEquals(0.8f, restored.textDimFactorLight)
        assertEquals(0.5f, restored.textDimFactorDark)
    }

    @Test
    fun `app appearance settings persist contrast brightness seed and custom themes`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val color = Color(0xFF006C4C)
        val theme = CustomAppTheme(id = "forest", name = "Forest", seedColor = color)

        viewModel.setAppContrastOption(AppContrastOption.HIGH)
        viewModel.setAppTextDimFactorLight(0.75f)
        viewModel.setAppTextDimFactorDark(0.65f)
        viewModel.addCustomAppTheme(theme)
        val themedState = viewModel.uiState.first {
            it.appContrastOption == AppContrastOption.HIGH &&
                it.appTextDimFactorLight == 0.75f &&
                it.appTextDimFactorDark == 0.65f &&
                it.customAppThemes == listOf(theme) &&
                it.appSeedColor == color
        }

        assertEquals(AppContrastOption.HIGH, themedState.appContrastOption)
        assertEquals(listOf(theme), themedState.customAppThemes)
        verify { mockEditor.putString("app_contrast_option", AppContrastOption.HIGH.name) }
        verify { mockEditor.putFloat("app_text_dim_factor_light", 0.75f) }
        verify { mockEditor.putFloat("app_text_dim_factor_dark", 0.65f) }
        verify { mockEditor.putInt("app_seed_color", color.toArgb()) }

        viewModel.deleteCustomAppTheme(theme.id)
        val deletedState = viewModel.uiState.first {
            it.customAppThemes.isEmpty() && it.appSeedColor == DoxaThemeSeed
        }
        assertTrue(deletedState.customAppThemes.isEmpty())
        assertEquals(DoxaThemeSeed, deletedState.appSeedColor)
        verify { mockEditor.putInt("app_seed_color", DoxaThemeSeed.toArgb()) }
    }

    @Test
    fun `setAppSeedColor can clear a selected seed color`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val color = Color(0xFF123456)

        viewModel.setAppSeedColor(color)
        viewModel.uiState.first { it.appSeedColor == color }
        viewModel.setAppSeedColor(null)
        val clearedState = viewModel.uiState.first { it.appSeedColor == null }

        assertEquals(null, clearedState.appSeedColor)
        verify { mockEditor.putInt("app_seed_color", color.toArgb()) }
        verify { mockEditor.remove("app_seed_color") }
    }

    @Test
    fun `addCustomAppTheme replaces existing theme with the same id`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        val first = CustomAppTheme(id = "theme", name = "First", seedColor = Color(0xFF123456))
        val second = CustomAppTheme(id = "theme", name = "Second", seedColor = Color(0xFF654321))

        viewModel.addCustomAppTheme(first)
        viewModel.uiState.first { it.customAppThemes == listOf(first) }
        viewModel.addCustomAppTheme(second)
        val state = viewModel.uiState.first { it.customAppThemes == listOf(second) }

        assertEquals(listOf(second), state.customAppThemes)
        assertEquals(second.seedColor, state.appSeedColor)
    }

    @Test
    fun `transient banner expires after three seconds without UI acknowledgement`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        // Wait for Dispatchers.Default to publish both projections without advancing
        // virtual time beyond the deadline being tested.
        fun awaitBanner(expected: String?) {
            val deadline = System.nanoTime() + 10_000_000_000L
            while (true) {
                runCurrent()
                if (viewModel.uiState.value.bannerMessage?.message == expected) return
                check(System.nanoTime() < deadline) { "Timed out waiting for projected banner: $expected" }
                Thread.sleep(1)
            }
        }

        viewModel.showBanner("Test Message", isError = true)
        awaitBanner("Test Message")
        assertTrue(viewModel.uiState.value.bannerMessage?.isError == true)
        advanceTimeBy(2_999L)
        runCurrent()
        assertEquals("Test Message", viewModel.uiState.value.bannerMessage?.message)
        advanceTimeBy(1L)
        awaitBanner(null)
        assertEquals(null, viewModel.uiState.value.bannerMessage)
    }

    @Test
    fun `persistent banner is not auto dismissed`() = runTest(testDispatcher) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.showBanner("Syncing", isPersistent = true)
        viewModel.uiState.first { it.bannerMessage?.message == "Syncing" }
        runCurrent()

        advanceTimeBy(3_000L)
        runCurrent()

        assertEquals("Syncing", viewModel.uiState.value.bannerMessage?.message)
    }

    private fun recentFile(
        id: String,
        type: FileType = FileType.EPUB,
        isRecent: Boolean = true,
        title: String? = null,
        timestamp: Long = 1L
    ) = RecentFileItem(
        bookId = id,
        uriString = "content://$id",
        type = type,
        displayName = "$id.${type.name.lowercase()}",
        timestamp = timestamp,
        isRecent = isRecent,
        title = title
    )

    private fun mockUri(
        uriString: String,
        path: String? = uriString.substringAfter(":", ""),
        lastPathSegment: String? = path?.substringAfterLast('/')
    ): Uri {
        return mockk<Uri>().also { uri ->
            every { uri.toString() } returns uriString
            every { uri.scheme } returns uriString.substringBefore(":", "")
            every { uri.path } returns path
            every { uri.lastPathSegment } returns lastPathSegment
        }
    }

    private fun shelfEntity(id: String, name: String) = ShelfEntity(
        id = id,
        name = name,
        createdAt = 1L,
        updatedAt = 1L
    )

    private fun Iterable<RecentFileItem>.bookIds(): Set<String> = mapTo(mutableSetOf()) { it.bookId }
}
