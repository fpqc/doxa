package io.github.fpqc.doxa.audiobook

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.FileType
import io.github.fpqc.doxa.epub.EpubBook
import io.github.fpqc.doxa.epub.EpubParser
import io.github.fpqc.doxa.epub.Fb2Parser
import io.github.fpqc.doxa.epub.MobiParser
import io.github.fpqc.doxa.epub.OdtParser
import io.github.fpqc.doxa.epub.SingleFileImporter
import io.github.fpqc.doxa.loadTtsReplacementPreferences
import io.github.fpqc.doxa.epubreader.loadTtsPitch
import io.github.fpqc.doxa.epubreader.loadTtsSpeechRate
import io.github.fpqc.doxa.paginatedreader.LocatorConverter
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.paginatedreader.data.BookCacheDatabase
import io.github.fpqc.doxa.paginatedreader.semanticBlockModule
import io.github.fpqc.doxa.pdf.DocumentFactory
import io.github.fpqc.doxa.pdf.PdfiumCoreProvider
import io.github.fpqc.doxa.pdf.data.PdfTextDatabase
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFileEntity
import io.github.fpqc.doxa.shared.SharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo
import io.github.fpqc.doxa.shared.isOverlay
import io.github.fpqc.doxa.shared.resolveSharedListenAudioSource
import io.github.fpqc.doxa.shared.SharedTtsListenStartPolicy
import io.github.fpqc.doxa.shared.SharedTtsListenStartPolicyWire
import io.github.fpqc.doxa.shared.resolveSharedTtsListenChapter
import io.github.fpqc.doxa.shared.resolveSharedTtsListenChunk
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex
import io.github.fpqc.doxa.withTtsReplacements
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.protobuf.ProtoBuf
import org.jsoup.Jsoup
import timber.log.Timber
import io.github.fpqc.doxa.tts.TtsController
import io.github.fpqc.doxa.tts.TtsService
import io.github.fpqc.doxa.tts.acceptsSpeechCommand
import io.github.fpqc.doxa.tts.KEY_SPEECH_COMMAND
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.ACTION_START_BOOK_TTS
import io.github.fpqc.doxa.tts.ACTION_BOOK_TTS_PREVIOUS_CHAPTER
import io.github.fpqc.doxa.tts.ACTION_BOOK_TTS_NEXT_CHAPTER
import io.github.fpqc.doxa.tts.ACTION_BOOK_TTS_SELECT_CHAPTER
import io.github.fpqc.doxa.tts.ACTION_BOOK_TTS_SLEEP_TIMER
import io.github.fpqc.doxa.tts.ACTION_BOOK_TTS_CANCEL_SLEEP_TIMER
import io.github.fpqc.doxa.tts.EXTRA_BOOK_TTS_BOOK_ID
import io.github.fpqc.doxa.tts.EXTRA_BOOK_TTS_START_POLICY
import io.github.fpqc.doxa.tts.EXTRA_BOOK_TTS_CHAPTER_INDEX
import io.github.fpqc.doxa.tts.EXTRA_BOOK_TTS_SLEEP_MINUTES
import kotlin.time.Duration.Companion.milliseconds

@Entity(
    tableName = "book_tts_listening_progress",
    foreignKeys = [ForeignKey(
        entity = RecentFileEntity::class,
        parentColumns = ["bookId"],
        childColumns = ["bookId"],
        onDelete = ForeignKey.CASCADE
    )]
)
data class BookTtsListeningProgressEntity(
    @PrimaryKey val bookId: String,
    val chapterIndex: Int = 0,
    val chunkIndex: Int = 0,
    val sourceCfi: String? = null,
    val sourceOffset: Int = 0,
    val progressPercent: Float = 0f,
    val speechRate: Float = 1f,
    val pitch: Float = 1f,
    val voiceId: String? = null,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface BookTtsListeningProgressDao {
    @Query("SELECT * FROM book_tts_listening_progress ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<BookTtsListeningProgressEntity>>

    @Query("SELECT * FROM book_tts_listening_progress WHERE bookId = :bookId")
    suspend fun get(bookId: String): BookTtsListeningProgressEntity?

    @Upsert
    suspend fun upsert(progress: BookTtsListeningProgressEntity)

    @Query("DELETE FROM book_tts_listening_progress WHERE bookId = :bookId")
    suspend fun delete(bookId: String)

    @Query("DELETE FROM book_tts_listening_progress")
    suspend fun clearAll()
}

data class ListeningChapter(
    val index: Int,
    val id: String,
    val title: String,
    val estimatedCharacters: Int,
    /**
     * Raw chapter title used for the TTS cache + service session, matching the
     * Reader TTS strings exactly so identical chunks share cache files.
     * Display [title] may carry a friendly fallback instead.
     */
    val cacheTitle: String = title
)

data class ListeningBook(
    val bookId: String,
    val title: String,
    val author: String?,
    val coverPath: String?,
    val type: FileType,
    val chapters: List<ListeningChapter>,
    /**
     * Canonical book title for the TTS cache + service session, derived from
     * the same source as the Reader TTS book title (file metadata, not the
     * possibly user-renamed library title) so identical chunks share cache.
     */
    val cacheTitle: String = title,
    /**
     * Publisher narration available to Listen. [SharedListenMediaOverlayInfo.EMPTY]
     * for books without overlays; [overlayIndex] carries the package facts the
     * overlay session needs, [chapterContentPaths] the Listen-chapter order it
     * maps against.
     */
    val mediaOverlay: io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo =
        io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo(),
    val overlayIndex: io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex =
        io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex.EMPTY,
    val chapterContentPaths: List<String> = emptyList(),
)

data class ListeningChapterContent(
    val chapter: ListeningChapter,
    val chunks: List<TtsChunk>
)

class BookTtsContentRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = AppDatabase.getDatabase(appContext)
    private val parsedBooks = ListenSourceCache<ListeningBookSource>()

    private sealed interface ListeningBookSource {
        val metadata: ListeningBook
        data class Reflow(override val metadata: ListeningBook, val book: EpubBook) : ListeningBookSource
        data class Pdf(override val metadata: ListeningBook, val uri: Uri) : ListeningBookSource
    }

    suspend fun loadBook(bookId: String): ListeningBook = source(bookId).metadata

    suspend fun loadChapter(bookId: String, chapterIndex: Int): ListeningChapterContent = withContext(Dispatchers.IO) {
        when (val source = source(bookId)) {
            is ListeningBookSource.Reflow -> loadReflowChapter(bookId, source, chapterIndex)
            is ListeningBookSource.Pdf -> loadPdfPage(bookId, source, chapterIndex)
        }
    }

    suspend fun loadProgress(bookId: String): BookTtsListeningProgressEntity? =
        database.bookTtsListeningProgressDao().get(bookId)

    suspend fun saveProgress(progress: BookTtsListeningProgressEntity) =
        database.bookTtsListeningProgressDao().upsert(progress)

    /**
     * The seekable archive publisher narration streams from, or null.
     *
     * Same gate as the reader screen (`mediaOverlayArchiveFile`): only real
     * files qualify, so a `content://` book simply has no narration button
     * rather than a button that fails at first play.
     */
    suspend fun loadOverlayArchiveFile(bookId: String): File? = withContext(Dispatchers.IO) {
        val item = database.recentFileDao().getFileByBookId(bookId) ?: return@withContext null
        io.github.fpqc.doxa.epubreader.mediaOverlayArchiveFile(item.uriString)
    }

    private suspend fun source(bookId: String): ListeningBookSource =
        parsedBooks.source(bookId) { id -> withContext(Dispatchers.IO) { parseSource(id) } }

    private suspend fun parseSource(bookId: String): ListeningBookSource {
        val item = requireNotNull(database.recentFileDao().getFileByBookId(bookId)) { "Book is no longer in the library" }
        val uri = Uri.parse(item.uriString)
        if (item.type == FileType.PDF) {
            val document = DocumentFactory.loadDocument(appContext, uri, FileType.PDF, null, PdfiumCoreProvider.core)
            // Same book title derivation as the Reader PDF TTS path so cloud
            // cache files are shared for identical chunks. Read before close.
            val (count, pdfMetaTitle) = try {
                document.getPageCount() to
                    (document as? io.github.fpqc.doxa.pdf.PdfDocumentWrapper)
                        ?.pdfDocument?.getDocumentMeta()?.title?.takeIf { it.isNotBlank() }
            } finally {
                document.close()
            }
            val cacheTitle = pdfMetaTitle
                ?: uri.lastPathSegment
                ?: appContext.getString(io.github.fpqc.doxa.R.string.default_document_title)
            val chapters = (0 until count).map { page ->
                val pageTitle = appContext.getString(io.github.fpqc.doxa.R.string.pdf_page_short, page + 1)
                ListeningChapter(page, "page-$page", pageTitle, 0, cacheTitle = pageTitle)
            }
            return ListeningBookSource.Pdf(item.listeningMetadata(chapters, cacheTitle = cacheTitle), uri)
        }
        require(item.type in REFLOW_TYPES) { "${item.type.name} does not expose readable text for audiobook playback" }
        val book = openInput(uri).use { input -> parseReflow(item, input) }
        val chapters = book.chapters.mapIndexed { index, chapter ->
            ListeningChapter(
                index = index,
                id = chapter.chapterId.ifBlank { "chapter-$index" },
                title = chapter.title.ifBlank { "Chapter ${index + 1}" },
                estimatedCharacters = chapter.plainTextLength,
                // Raw parsed title, exactly what the Reader EPUB TTS path
                // passes, so identical chunks share cache files.
                cacheTitle = chapter.title
            )
        }
        require(chapters.isNotEmpty()) { "No readable chapters were found" }
        // Media overlays are an EPUB-only package fact, parsed cheaply from the
        // OPF by EpubParser. Other reflow types keep the empty index: no SMIL
        // means no narration button, exactly like a reader without support.
        val overlayIndex = if (item.type == FileType.EPUB) {
            book.mediaOverlays
        } else {
            io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex.EMPTY
        }
        val chapterPaths = book.chapters.map { it.absPath }
        val overlayInfo = io.github.fpqc.doxa.shared.sharedListenMediaOverlayInfo(chapterPaths, overlayIndex)
        // Parsed file title, the same string the Reader EPUB TTS path uses.
        return ListeningBookSource.Reflow(
            item.listeningMetadata(
                chapters,
                cacheTitle = book.title,
                mediaOverlay = overlayInfo,
                overlayIndex = overlayIndex,
                chapterContentPaths = chapterPaths,
            ),
            book
        )
    }

    private suspend fun parseReflow(item: RecentFileEntity, input: InputStream): EpubBook = when (item.type) {
        FileType.EPUB -> EpubParser(appContext).createEpubBook(input, item.bookId, originalBookNameHint = item.displayName)
        FileType.MOBI -> requireNotNull(MobiParser(appContext).createMobiBook(input, item.bookId, originalBookNameHint = item.displayName)) {
            "This MOBI file could not be decoded"
        }
        FileType.FB2 -> Fb2Parser(appContext).createFb2Book(input, item.bookId, originalBookNameHint = item.displayName)
        FileType.ODT, FileType.FODT -> OdtParser(appContext).createOdtBook(
            input, item.bookId, originalBookNameHint = item.displayName, isFlat = item.type == FileType.FODT
        ).forNativeReading()
        FileType.MD, FileType.TXT, FileType.HTML, FileType.DOCX, FileType.DOC -> SingleFileImporter(appContext).importSingleFile(
            input, item.type, item.displayName, item.bookId
        ).forNativeReading()
        else -> error("Unsupported reflow type ${item.type}")
    }

    @OptIn(ExperimentalSerializationApi::class)
    private suspend fun loadReflowChapter(
        bookId: String,
        source: ListeningBookSource.Reflow,
        chapterIndex: Int
    ): ListeningChapterContent {
        val chapter = source.metadata.chapters.getOrNull(chapterIndex) ?: error("Chapter is unavailable")
        val converter = LocatorConverter(
            bookCacheDao = BookCacheDatabase.getDatabase(appContext).bookCacheDao(),
            proto = ProtoBuf { serializersModule = semanticBlockModule },
            context = appContext,
            stableBookId = bookId
        )
        var chunks = converter.getTtsChunksForChapter(source.book, chapterIndex, bookId,
            appContext.getSharedPreferences("reader_prefs", android.content.Context.MODE_PRIVATE)
                .getBoolean(io.github.fpqc.doxa.SMART_SUPERSCRIPTS, true)).orEmpty()
        if (chunks.isEmpty()) {
            val raw = source.book.chapters.getOrNull(chapterIndex)?.let { epubChapter ->
                epubChapter.plainTextContent.takeIf(String::isNotBlank)
                    ?: Jsoup.parse(epubChapter.htmlContent).text()
            }.orEmpty()
            chunks = io.github.fpqc.doxa.tts.splitTextIntoChunks(raw).mapIndexed { index, text ->
                TtsChunk(text = text, sourceCfi = "headless/$chapterIndex/$index", startOffsetInSource = 0)
            }
        }
        chunks = chunks.withTtsReplacements(loadTtsReplacementPreferences(appContext), bookId)
        require(chunks.isNotEmpty()) { "This chapter contains no readable text" }
        return ListeningChapterContent(chapter, chunks)
    }

    private suspend fun loadPdfPage(
        bookId: String,
        source: ListeningBookSource.Pdf,
        pageIndex: Int
    ): ListeningChapterContent {
        val chapter = source.metadata.chapters.getOrNull(pageIndex) ?: error("Page is unavailable")
        val textDao = PdfTextDatabase.getDatabase(appContext).pdfTextDao()
        var text = textDao.getPageText(bookId, pageIndex)
        if (text.isNullOrBlank()) {
            val document = DocumentFactory.loadDocument(appContext, source.uri, FileType.PDF, null, PdfiumCoreProvider.core)
            text = try {
                document.openPage(pageIndex)?.use { page ->
                    page.openTextPage().use { textPage ->
                        val count = textPage.textPageCountChars()
                        if (count > 0) textPage.textPageGetText(0, count) else null
                    }
                }
            } finally {
                document.close()
            }
        }
        var searchFrom = 0
        val chunks = io.github.fpqc.doxa.tts.splitTextIntoChunks(text.orEmpty())
            .map { value ->
                val offset = text.orEmpty().indexOf(value, startIndex = searchFrom).takeIf { it >= 0 } ?: searchFrom
                searchFrom = offset + value.length
                TtsChunk(value, "pdf-page:$pageIndex", offset)
            }
            .withTtsReplacements(loadTtsReplacementPreferences(appContext), bookId)
        require(chunks.isNotEmpty()) { "Page ${pageIndex + 1} has no extractable text" }
        return ListeningChapterContent(chapter, chunks)
    }

    private fun openInput(uri: Uri): InputStream {
        return appContext.contentResolver.openInputStream(uri)
            ?: uri.path?.let(::File)?.takeIf(File::isFile)?.inputStream()
            ?: error("The book file is unavailable")
    }

    private fun RecentFileEntity.listeningMetadata(
        chapters: List<ListeningChapter>,
        cacheTitle: String,
        mediaOverlay: io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo =
            io.github.fpqc.doxa.shared.SharedListenMediaOverlayInfo(),
        overlayIndex: io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex =
            io.github.fpqc.doxa.shared.reader.SharedMediaOverlayIndex.EMPTY,
        chapterContentPaths: List<String> = emptyList(),
    ) = ListeningBook(
        bookId = bookId,
        title = title?.takeIf(String::isNotBlank) ?: displayName.substringBeforeLast('.'),
        author = author,
        coverPath = coverImagePath,
        type = type,
        chapters = chapters,
        cacheTitle = cacheTitle,
        mediaOverlay = mediaOverlay,
        overlayIndex = overlayIndex,
        chapterContentPaths = chapterContentPaths,
    )

    companion object {
        val REFLOW_TYPES = setOf(
            FileType.EPUB, FileType.MOBI, FileType.FB2, FileType.ODT, FileType.FODT,
            FileType.MD, FileType.TXT, FileType.HTML, FileType.DOCX, FileType.DOC
        )

        fun supports(type: FileType): Boolean = type == FileType.PDF || type in REFLOW_TYPES
    }
}

internal fun defaultBookTtsProgress(context: Context, bookId: String) = BookTtsListeningProgressEntity(
    bookId = bookId,
    speechRate = loadTtsSpeechRate(context),
    pitch = loadTtsPitch(context)
)

/** Apply a changed voice to this book’s live synthetic narration only. */
internal fun shouldRestartListenForVoiceChange(
    listenSource: SharedListenAudioSource,
    playbackSource: String?,
    activeBookId: String?,
    requestedBookId: String,
    sessionFinished: Boolean,
): Boolean = !listenSource.isOverlay() &&
    playbackSource == "AUDIOBOOK_TTS" &&
    activeBookId == requestedBookId &&
    !sessionFinished

/** A delayed callback belongs only to its original Listen book and chapter (page for PDF). */
internal fun BookTtsListeningProgressEntity.acceptsCheckpoint(
    state: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState,
): Boolean = !completed && state.playbackSource == "AUDIOBOOK_TTS" &&
    state.bookId == bookId && state.chapterIndex == chapterIndex

internal fun Intent.acceptsBookSpeechStart(): Boolean =
    PlaybackHandoff.acceptsSpeechCommand(getLongExtra(KEY_SPEECH_COMMAND, -1L))

class BookTtsSessionCoordinator(
    context: Context,
    private val scope: CoroutineScope,
    private val playbackManager: io.github.fpqc.doxa.tts.TtsPlaybackManager
) {
    private val appContext = context.applicationContext
    private val sessions = ListenSessionOwner { BookTtsContentRepository(appContext) }
    private var transitionJob: Job? = null
    private var persistJob: Job? = null
    private var lastPersistedPosition: Pair<Int, Int>? = null

    init {
        scope.launch {
            playbackManager.ttsState.collectLatest(::onPlaybackState)
        }
    }

    fun start(
        bookId: String,
        startPolicy: String = START_RESUME,
        selectedChapterIndex: Int? = null,
    ) {
        val policy = SharedTtsListenStartPolicyWire.decode(startPolicy)
        val playback = playbackManager.ttsState.value
        if (
            policy == SharedTtsListenStartPolicy.RESUME &&
            sessions.active?.book?.bookId == bookId &&
            playback.bookId == bookId &&
            playback.playbackSource == "AUDIOBOOK_TTS" &&
            !playback.sessionFinished
        ) {
            Timber.tag(TAG).i("Ignoring duplicate coordinator start for active book=$bookId")
            return
        }
        transitionJob?.cancel()
        transitionJob = scope.launch {
            runCatching {
                val repository = sessions.repositoryFor(bookId)
                val book = repository.loadBook(bookId)
                val saved = repository.loadProgress(bookId) ?: defaultBookTtsProgress(context = appContext, bookId = bookId)
                val reading = AppDatabase.getDatabase(appContext).recentFileDao().getFileByBookId(bookId)
                val chapter = resolveSharedTtsListenChapter(
                    policy = policy,
                    savedChapterIndex = saved.chapterIndex,
                    requestedChapterIndex = selectedChapterIndex,
                    readingChapterIndex = reading?.lastChapterIndex,
                    lastPageIndex = reading?.lastPage,
                    chapterCount = book.chapters.size
                )
                val chunk = resolveSharedTtsListenChunk(
                    policy = policy,
                    resolvedChapterIndex = chapter,
                    savedChapterIndex = saved.chapterIndex,
                    savedChunkIndex = saved.chunkIndex
                )
                playChapter(chapter, chunk, candidate = ListenSessionOwner.Session(repository, book, saved))
            }.onFailure { error ->
                if (error is CancellationException) throw error
                currentCoroutineContext().ensureActive()
                Timber.tag(TAG).e(error, "Unable to start headless book TTS for $bookId")
                playbackManager.stopBookListeningSession()
            }
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun yieldPlayback() {
        transitionJob?.cancel()
        cancelPendingCheckpoint()
        val state = playbackManager.ttsState.value
        if (state.playbackSource == "AUDIOBOOK_TTS" && !state.sessionFinished && state.currentChunkIndex >= 0) {
            persist(completed = false, state = state)
        }
    }

    fun skipChapter(direction: Int) {
        val active = sessions.active ?: return
        val book = active.book
        val current = active.progress.chapterIndex
        val target = (current + direction).takeIf { it in book.chapters.indices } ?: return
        transitionJob?.cancel()
        transitionJob = scope.launch { playChapter(target, 0, searchDirection = direction) }
    }

    fun selectChapter(chapterIndex: Int) {
        val book = sessions.active?.book ?: return
        if (chapterIndex !in book.chapters.indices) return
        transitionJob?.cancel()
        transitionJob = scope.launch { playChapter(chapterIndex, 0) }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun stopForSleepTimer() {
        transitionJob?.cancel()
        persistJob?.cancel()

        val request = PlaybackHandoff.version
        val state = playbackManager.ttsState.value
        if (state.playbackSource != "AUDIOBOOK_TTS") return

        persistNow(
            completed = false,
            state = state
        )

        if (request == PlaybackHandoff.version && PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) {
            playbackManager.stopBookListeningSession()
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun playChapter(
        chapterIndex: Int,
        startChunkIndex: Int,
        candidate: ListenSessionOwner.Session<BookTtsContentRepository>? = null,
        searchDirection: Int = 1,
    ) {
        val selected = candidate ?: sessions.active ?: return
        val book = selected.book
        val repository = selected.repository
        val direction = if (searchDirection < 0) -1 else 1
        var playableChapterIndex = chapterIndex
        var content: ListeningChapterContent? = null
        var lastEmptyError: Throwable? = null
        while (playableChapterIndex in book.chapters.indices && content == null) {
            val attempt = runCatching { repository.loadChapter(book.bookId, playableChapterIndex) }
            val error = attempt.exceptionOrNull()
            if (error == null) {
                content = attempt.getOrThrow()
            } else if (error.isEmptyListeningChapter()) {
                lastEmptyError = error
                Timber.tag(TAG).i(
                    "Skipping empty book=${book.bookId} chapter=$playableChapterIndex direction=$direction"
                )
                playableChapterIndex += direction
            } else {
                throw error
            }
        }
        val playableContent = content ?: throw IllegalArgumentException(
            "No readable text was found from chapter ${chapterIndex + 1}",
            lastEmptyError
        )
        val latestSaved = repository.loadProgress(book.bookId)
        val progress = (latestSaved ?: selected.progress).copy(
            chapterIndex = playableChapterIndex,
            chunkIndex = if (playableChapterIndex == chapterIndex) startChunkIndex.coerceIn(playableContent.chunks.indices) else 0,
            completed = false,
            updatedAt = System.currentTimeMillis()
        )
        cancelPendingCheckpoint()
        sessions.commit(repository, book, progress, repository::saveProgress)
        cancelPendingCheckpoint()
        playbackManager.startBookListeningChapter(
            book = book,
            content = playableContent,
            startChunkIndex = progress.chunkIndex,
            continueSession = candidate == null,
            speechRate = progress.speechRate,
            pitch = progress.pitch,
            // Listen voice is independent from the Reader voice: the service
            // must use the Listen prefs, never its Reader-synced state.
            ttsMode = io.github.fpqc.doxa.tts.loadListenTtsMode(appContext),
            speakerId = io.github.fpqc.doxa.tts.loadListenTtsSpeaker(appContext),
        )
        Timber.tag(TAG).i("Playing book=${book.bookId} chapter=$playableChapterIndex chunk=${progress.chunkIndex}")
    }

    @UnstableApi
    private fun onPlaybackState(state: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState) {
        if (!PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) return
        val active = sessions.active ?: return
        val progress = active.progress
        if (!progress.acceptsCheckpoint(state)) return
        val book = active.book
        val chapterIndex = progress.chapterIndex
        if (state.sessionFinished) {
            if (transitionJob?.isActive == true) return
            cancelPendingCheckpoint()
            if (chapterIndex < book.chapters.lastIndex) {
                transitionJob = scope.launch {
                    runCatching { playChapter(chapterIndex + 1, 0) }
                        .onFailure { error ->
                            if (error is CancellationException) throw error
                            currentCoroutineContext().ensureActive()
                            Timber.tag(TAG).w(error, "No further readable audiobook chapter for book=${book.bookId}")
                            persist(completed = true, state = state)
                            playbackManager.stopBookListeningSession()
                        }
                }
            } else {
                persist(completed = true, state = state)
                Timber.tag(TAG).i("Book completed; releasing local TTS engine for book=${book.bookId}")
                playbackManager.stopBookListeningSession()
            }
            return
        }
        val position = chapterIndex to state.currentChunkIndex
        if (state.currentChunkIndex >= 0 && position != lastPersistedPosition) {
            lastPersistedPosition = position
            persistJob?.cancel()
            persistJob = scope.launch {
                delay(350)
                persistNow(completed = false, state = state)
            }
        }
    }

    private fun cancelPendingCheckpoint() {
        persistJob?.cancel()
        persistJob = null
        lastPersistedPosition = null
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun buildProgress(
        completed: Boolean,
        state: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
    ): BookTtsListeningProgressEntity? {
        val active = sessions.active ?: return null
        val book = active.book
        val old = active.progress
        if (!old.acceptsCheckpoint(state) || old.bookId != book.bookId) return null

        val chapter = old.chapterIndex

        val chunkFraction = if (state.totalChunks > 0) {
            (state.currentChunkIndex.coerceAtLeast(0) + 1f) /
                    state.totalChunks
        } else {
            0f
        }

        val progress = if (completed) {
            100f
        } else {
            ((chapter + chunkFraction) / book.chapters.size * 100f)
                .coerceIn(0f, 99.9f)
        }

        return old.copy(
            chapterIndex = chapter,
            chunkIndex = state.currentChunkIndex.coerceAtLeast(0),
            sourceCfi = state.currentWordSourceCfi ?: state.sourceCfi,
            sourceOffset = state.currentWordStartOffset
                .takeIf { it >= 0 }
                ?: state.startOffsetInSource.coerceAtLeast(0),
            progressPercent = progress,
            completed = completed,
            updatedAt = System.currentTimeMillis()
        ).also {
            active.progress = it
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun persist(
        completed: Boolean,
        state: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
    ) {
        val repository = sessions.active?.repository ?: return
        val next = buildProgress(
            completed = completed,
            state = state
        ) ?: return

        scope.launch(Dispatchers.IO) {
            repository.saveProgress(next)
        }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun persistNow(
        completed: Boolean,
        state: io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState
    ) {
        val repository = sessions.active?.repository ?: return
        val next = buildProgress(
            completed = completed,
            state = state
        ) ?: return

        withContext(Dispatchers.IO) {
            repository.saveProgress(next)
        }
    }

    fun release() {
        transitionJob?.cancel()
        persistJob?.cancel()
    }

    companion object {
        private const val TAG = "BOOK_TTS_AUDIOBOOK"
        const val START_RESUME = SharedTtsListenStartPolicyWire.RESUME
        const val START_BEGINNING = SharedTtsListenStartPolicyWire.BEGINNING
        const val START_READING_POSITION = SharedTtsListenStartPolicyWire.READING_POSITION
        const val START_CHAPTER = SharedTtsListenStartPolicyWire.CHAPTER
    }
}

private fun Throwable.isEmptyListeningChapter(): Boolean =
    this is IllegalArgumentException && (
        message?.contains("contains no readable text", ignoreCase = true) == true ||
            message?.contains("has no extractable text", ignoreCase = true) == true
        )

data class BookTtsAudiobookUiState(
    val loading: Boolean = false,
    val book: ListeningBook? = null,
    val savedProgress: BookTtsListeningProgressEntity? = null,
    val error: String? = null
)

class BookTtsAudiobookController(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main)
    private var autoStartPending = false
    val ttsController = TtsController(appContext)
    val playbackState = ttsController.ttsState
    private val _uiState = MutableStateFlow(BookTtsAudiobookUiState())
    val uiState = _uiState.asStateFlow()
    private val _sleepTimerLabel = MutableStateFlow("Sleep")
    val sleepTimerLabel = _sleepTimerLabel.asStateFlow()
    private val _sleepTimerRemainingMs = MutableStateFlow(0L)
    private var sleepTimerJob: Job? = null

    /**
     * Publisher narration for the prepared book, owned process-wide by
     * [ListenOverlayHost] so collapsing the sheet never stops playback.
     * This controller resolves the source, arbitrates the engines, and
     * projects holder state for the sheet — it never owns audio itself.
     */
    private val overlayHost = ListenOverlayHost.get(appContext)
    private val _overlayInfo = MutableStateFlow(SharedListenMediaOverlayInfo())
    val overlayInfo = _overlayInfo.asStateFlow()
    private val _listenSource = MutableStateFlow(SharedListenAudioSource.TTS)
    val listenSource = _listenSource.asStateFlow()
    val overlaySpeed: StateFlow<Float> = overlayHost.speed

    /**
     * The state the Listen sheet renders: the TTS projection, except in
     * narration mode, where the overlay host owns playback and the TTS
     * engine is stopped.
     */
    val listenPlaybackState = listenSheetState(
        scope,
        playbackState.map { it.toSharedTtsPlaybackSnapshot() },
        _uiState,
        _sleepTimerRemainingMs,
        _listenSource,
        overlayHost.ui,
    )

    fun connect(bookId: String, autoStart: Boolean = false): Job {
        ttsController.connect()
        _uiState.value = BookTtsAudiobookUiState(loading = true)
        _overlayInfo.value = SharedListenMediaOverlayInfo()
        _listenSource.value = SharedListenAudioSource.TTS
        val request = PlaybackHandoff.version
        autoStartPending = autoStart
        return overlayHost.prepare(scope, bookId, onError = { error ->
            _uiState.value = BookTtsAudiobookUiState(error = error.message ?: "Unable to prepare this book")
        }) { prepared ->
            val progress = prepared.progress
            _uiState.value = BookTtsAudiobookUiState(book = prepared.book, savedProgress = progress)
            _overlayInfo.value = prepared.overlay
            _listenSource.value = resolveSharedListenAudioSource(
                hasNarration = prepared.overlay.hasNarration,
                savedPreference = loadListenAudioSource(appContext, bookId),
            )
            if (prepared.overlay.hasNarration) {
                overlayHost.ensureTranscript(progress?.chapterIndex ?: 0)
            }
            if (autoStartPending) {
                autoStartPending = false
                if (request != PlaybackHandoff.version) return@prepare
                if (_listenSource.value.isOverlay() && prepared.overlay.hasNarration) {
                    startOverlaySession(progress?.chapterIndex ?: 0)
                } else {
                    start(bookId, BookTtsSessionCoordinator.START_RESUME)
                }
            }
        }
    }

    fun start(bookId: String, policy: String, chapterIndex: Int? = null) {
        autoStartPending = false
        val active = playbackState.value
        if (
            policy == BookTtsSessionCoordinator.START_RESUME &&
            active.playbackSource == "AUDIOBOOK_TTS" &&
            active.bookId == bookId &&
            !active.sessionFinished
        ) {
            if (!PlaybackHandoff.canPublish(PlaybackHost.SPEECH)) ttsController.resume()
            else Timber.tag("BOOK_TTS_AUDIOBOOK").i("Ignoring duplicate resume request for active book=$bookId")
            return
        }
        launchStart(bookId, policy, chapterIndex)
    }

    private fun launchStart(bookId: String, policy: String, chapterIndex: Int? = null) {
        ReaderSpeechRequests.invalidate()
        PlaybackHandoff.claim(PlaybackHost.SPEECH)
        val intent = Intent(appContext, TtsService::class.java).apply {
            action = ACTION_START_BOOK_TTS
            putExtra(KEY_SPEECH_COMMAND, PlaybackHandoff.version)
            putExtra(EXTRA_BOOK_TTS_BOOK_ID, bookId)
            putExtra(EXTRA_BOOK_TTS_START_POLICY, policy)
            chapterIndex?.let { putExtra(EXTRA_BOOK_TTS_CHAPTER_INDEX, it) }
        }
        ContextCompat.startForegroundService(appContext, intent)
    }

    /**
     * Apply a changed Listen voice at the saved book position after dismissal.
     */
    fun restartListenSessionForVoiceChange(bookId: String) {
        if (!shouldRestartListenForVoiceChange(
                listenSource = _listenSource.value,
                playbackSource = playbackState.value.playbackSource,
                activeBookId = playbackState.value.bookId,
                requestedBookId = bookId,
                sessionFinished = playbackState.value.sessionFinished,
            )
        ) return
        ttsController.changeListenVoice(bookId)
    }

    fun togglePlay() {
        if (playbackState.value.isPlaying || playbackState.value.isLoading) ttsController.pause()
        else ttsController.resume()
    }

    fun stop() {
        autoStartPending = false
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingMs.value = 0L
        _sleepTimerLabel.value = "Sleep"
        overlayHost.stop()
        ttsController.stop()
    }

    /**
     * Explicit source choice. Never starts playback: switching stops the other
     * engine outright and records the pick, and the next play tap starts the
     * newly chosen source from where it left off.
     */
    fun selectListenSource(source: SharedListenAudioSource) {
        val book = _uiState.value.book ?: return
        // Guard before persisting: an unavailable source must never pin the
        // book to a choice that cannot play.
        if (source.isOverlay() && !_overlayInfo.value.hasNarration) return
        saveListenAudioSource(appContext, book.bookId, source)
        _listenSource.value = source
        if (source.isOverlay()) {
            if (playbackState.value.playbackSource == "AUDIOBOOK_TTS") ttsController.stop()
        } else {
            overlayHost.stop()
        }
    }

    /** Source-aware play/pause for the Listen sheet. */
    fun toggleListenPlayback(bookId: String) {
        if (!_listenSource.value.isOverlay()) {
            val active = playbackState.value
            if (active.playbackSource == "AUDIOBOOK_TTS" && active.bookId == bookId && !active.sessionFinished) {
                togglePlay()
            } else {
                start(bookId, BookTtsSessionCoordinator.START_RESUME)
            }
            return
        }
        if (!_overlayInfo.value.hasNarration) return
        // Toggling pauses only the owning book; anything else is an explicit
        // switch, which starts this book's narration instead.
        if (overlayHost.book.value?.bookId == bookId && overlayHost.playback.value.hasBook) {
            overlayHost.toggle()
        } else {
            startOverlaySession(_uiState.value.savedProgress?.chapterIndex ?: 0)
        }
    }

    /** Source-aware chapter seek for the Listen sheet. */
    fun seekListenChapter(bookId: String, chapterIndex: Int) {
        if (!_listenSource.value.isOverlay()) {
            val active = playbackState.value
            if (active.playbackSource == "AUDIOBOOK_TTS" && active.bookId == bookId && !active.sessionFinished) {
                selectChapter(chapterIndex)
            } else {
                start(bookId, BookTtsSessionCoordinator.START_CHAPTER, chapterIndex)
            }
            return
        }
        // No TTS fallback: a chapter without narration in narration mode is
        // unreachable by tapping (the sheet disables it), so reaching here
        // with one only resolves to the nearest narrated chapter.
        if (!_overlayInfo.value.hasNarration) return
        startOverlaySession(chapterIndex)
    }

    /** Source-aware speed for the Listen sheet. */
    fun setListenSpeed(speed: Float) {
        if (_listenSource.value.isOverlay()) {
            overlayHost.setSpeed(speed)
            return
        }
        val pitch = _uiState.value.savedProgress?.pitch ?: loadTtsPitch(appContext)
        setParameters(rate = speed, pitch = pitch)
    }

    private fun startOverlaySession(chapterIndex: Int) {
        val book = _uiState.value.book ?: return
        PlaybackHandoff.claim(PlaybackHost.NARRATION)
        val selection = overlayHost.select()
        scope.launch {
            val started = overlayHost.start(book.bookId, chapterIndex, selection)
            if (!started && _uiState.value.book === book) {
                _uiState.value = _uiState.value.copy(error = "This chapter has no narration audio")
            }
        }
    }

    fun previousChunk() = ttsController.skipToPreviousChunk()
    fun nextChunk() = ttsController.skipToNextChunk()

    @UnstableApi
    fun setParameters(rate: Float, pitch: Float) {
        io.github.fpqc.doxa.epubreader.saveTtsSpeechRate(appContext, rate)
        io.github.fpqc.doxa.epubreader.saveTtsPitch(appContext, pitch)
        ttsController.setPlaybackParameters(rate, pitch)
        val current = _uiState.value.savedProgress ?: return
        val next = current.copy(speechRate = rate, pitch = pitch, updatedAt = System.currentTimeMillis())
        _uiState.value = _uiState.value.copy(savedProgress = next)
        scope.launch(Dispatchers.IO) { overlayHost.saveProgress(next) }
    }

    fun startSleepTimer(minutes: Int) {
        if (_sleepTimerLabel.value != "Sleep") {
            sleepTimerJob?.cancel()
            sleepTimerJob = null
            _sleepTimerRemainingMs.value = 0L
            _sleepTimerLabel.value = "Sleep"

            if (!_listenSource.value.isOverlay()) {
                appContext.startService(
                    Intent(appContext, TtsService::class.java)
                        .setAction(ACTION_BOOK_TTS_CANCEL_SLEEP_TIMER)
                )
            }
            return
        }

        sleepTimerJob?.cancel()

        val overlayMode = _listenSource.value.isOverlay()
        if (!overlayMode) {
            appContext.startService(
                Intent(appContext, TtsService::class.java).apply {
                    action = ACTION_BOOK_TTS_SLEEP_TIMER
                    putExtra(EXTRA_BOOK_TTS_SLEEP_MINUTES, minutes)
                }
            )
        }

        sleepTimerJob = scope.launch {
            var remaining = minutes * 60

            while (remaining > 0) {
                _sleepTimerRemainingMs.value = remaining * 1_000L
                _sleepTimerLabel.value =
                    "${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}"

                delay(1_000.milliseconds)
                // The countdown follows real speech on either engine: pausing
                // narration pauses the timer, matching the TTS contract.
                val speaking = playbackState.value.isPlaying || overlayHost.playback.value.isPlaying
                remaining = io.github.fpqc.doxa.shared.advanceSharedSleepTimer(remaining, speaking)
            }

            _sleepTimerRemainingMs.value = 0L
            _sleepTimerLabel.value = "Sleep"
            sleepTimerJob = null
            if (overlayMode) overlayHost.stop()
        }
    }

    fun previousChapter() = sendChapterAction(ACTION_BOOK_TTS_PREVIOUS_CHAPTER)
    fun nextChapter() = sendChapterAction(ACTION_BOOK_TTS_NEXT_CHAPTER)
    fun selectChapter(index: Int) = sendChapterAction(ACTION_BOOK_TTS_SELECT_CHAPTER, index)

    private fun sendChapterAction(actionName: String, index: Int? = null) {
        ReaderSpeechRequests.invalidate()
        PlaybackHandoff.claim(PlaybackHost.SPEECH)
        appContext.startService(Intent(appContext, TtsService::class.java).apply {
            action = actionName
            putExtra(KEY_SPEECH_COMMAND, PlaybackHandoff.version)
            index?.let { putExtra(EXTRA_BOOK_TTS_CHAPTER_INDEX, it) }
        })
    }

    fun release() {
        sleepTimerJob?.cancel()
        // The overlay host outlives the sheet by design: collapsing the player
        // must not stop narration, so release only drops the TTS binding.
        ttsController.release()
        scope.cancel()
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState.toSharedTtsPlaybackSnapshot():
    io.github.fpqc.doxa.shared.SharedTtsPlaybackSnapshot =
    io.github.fpqc.doxa.shared.SharedTtsPlaybackSnapshot(
        playbackSource = playbackSource,
        bookId = bookId,
        bookTitle = bookTitle,
        isPlaying = isPlaying,
        isLoading = isLoading,
        chapterTitle = chapterTitle,
        chapterIndex = chapterIndex,
        totalChapters = totalChapters,
        currentChunkIndex = currentChunkIndex,
        totalChunks = totalChunks,
        bookProgressPercent = bookProgressPercent,
        sessionFinished = sessionFinished,
        sessionEndedByStop = sessionEndedByStop,
        errorMessage = errorMessage,
        transcriptStartIndex = transcriptStartIndex,
        transcriptChunks = transcriptChunks,
    )
