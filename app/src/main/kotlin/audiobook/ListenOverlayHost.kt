package io.github.fpqc.doxa.audiobook

import android.content.Context
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import io.github.fpqc.doxa.epubreader.loadTtsPitch
import io.github.fpqc.doxa.epubreader.loadTtsSpeechRate
import io.github.fpqc.doxa.mediaoverlay.AndroidMediaOverlayNarrationProgressStore
import io.github.fpqc.doxa.mediaoverlay.AndroidSharedMediaOverlayPlayback
import io.github.fpqc.doxa.shared.SharedOverlayClipChunkSpan
import io.github.fpqc.doxa.shared.sharedOverlayClipChunkSpans
import io.github.fpqc.doxa.shared.sharedOverlayTranscriptChunkIndex
import io.github.fpqc.doxa.shared.sharedTtsTranscriptWindow
import io.github.fpqc.doxa.shared.reader.SharedJvmEpubArchiveReader
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayDocument
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayDocumentCache
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayPlaybackState
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayProjection
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayProjectionSource
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlaySession
import io.github.fpqc.doxa.shared.reader.SharedMediaOverlayStart
import io.github.fpqc.doxa.shared.reader.sharedMediaOverlaySpineItemIndexByChapter
import io.github.fpqc.doxa.shared.reader.sharedMediaOverlaySpineItemsInReadingOrder
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Process-wide owner of Listen's publisher-narration session.
 *
 * Collapsing the Listen sheet stops its UI collectors while narration continues. The
 * overlay engine and its session live here, keyed to one book at a time, and
 * every [BookTtsAudiobookController] delegates to the holder instead of
 * owning an engine. Reopening a book reuses its live session; only an
 * explicit [start] for another book replaces playback.
 *
 * Android benchmark for the shape: the reader's narration keeps its session
 * on its screen for the same reason. The engine underneath is the same
 * [AndroidSharedMediaOverlayPlayback] (and singleton service) the reader
 * uses, so sequencing stays identical and last starter wins.
 */
class ListenOverlayHost private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val repository = BookTtsContentRepository(appContext)

    val engine = AndroidSharedMediaOverlayPlayback(appContext)
    /**
     * Same narration position the reader resumes at. Listen narrates the same clips, so a listener
     * who stops here and opens the book (or the reverse) continues at the sentence they last heard
     * instead of the top of the chapter.
     */
    private val narrationProgressStore = AndroidMediaOverlayNarrationProgressStore(appContext)
    val playback: StateFlow<SharedMediaOverlayPlaybackState> = engine.state

    /** Snapshot of the holder's book-scoped state for sheet projection. */
    data class OverlayUi(
        val playback: SharedMediaOverlayPlaybackState = SharedMediaOverlayPlaybackState(),
        val progress: BookTtsListeningProgressEntity? = null,
        val chapterIndex: Int = -1,
        val book: ListeningBook? = null,
        /**
         * Chapter text for the narration transcript, windowed exactly like TTS
         * (2 behind, current, 3 ahead). Empty until the chapter's text loads;
         * the sheet keeps its publisher notice then.
         */
        val transcriptChunks: List<String> = emptyList(),
        val transcriptStartIndex: Int = 0,
        /** Estimated absolute chunk index, or -1 when there is no transcript. */
        val transcriptChunkIndex: Int = -1,
        val transcriptChunkCount: Int = 0,
        val transcriptBookId: String? = null,
        val transcriptChapterIndex: Int = -1,
    )

    /**
     * Narration transcript for one chapter: the same sentence-grouped text TTS
     * would speak, with the highlight anchored to the exact narrated line.
     *
     * [clipSpans] maps each playable clip to its transcript chunks using the
     * same text-element anchors the reader highlights (see
     * sharedOverlayClipChunkSpans) — one line at a time, like the reader.
     * Empty until anchored (or when anchoring is impossible); the highlight
     * falls back to the fractional estimate then, never to a stale table.
     */
    private data class OverlayTranscript(
        val bookId: String? = null,
        val chapterIndex: Int = -1,
        val chunks: List<String> = emptyList(),
        val chunkIndex: Int = -1,
        val clipSpans: List<SharedOverlayClipChunkSpan> = emptyList(),
    ) {
        val window: IntRange get() = sharedTtsTranscriptWindow(chunkIndex, chunks.size)
        val windowed: List<String> get() {
            val range = window
            return if (range.isEmpty()) emptyList() else range.map { chunks[it] }
        }
    }

    private val _book = MutableStateFlow<ListeningBook?>(null)
    /** The book owning the live narration session, or null. Drives the mini player. */
    val book: StateFlow<ListeningBook?> = _book.asStateFlow()
    @Volatile private var prepared: PreparedListenBook? = null
    private val preparation = ListenPreparation(
        repository::loadBook,
        repository::loadProgress,
        ::readableArchive,
    )
    private val _chapterIndex = MutableStateFlow(-1)
    val chapterIndex: StateFlow<Int> = _chapterIndex.asStateFlow()
    private val _progress = MutableStateFlow<BookTtsListeningProgressEntity?>(null)
    val progress: StateFlow<BookTtsListeningProgressEntity?> = _progress.asStateFlow()
    private val _speed = MutableStateFlow(loadListenOverlaySpeed(appContext))
    val speed: StateFlow<Float> = _speed.asStateFlow()
    private val _transcript = MutableStateFlow(OverlayTranscript())
    private var transcriptJob: Job? = null

    private var session: SharedMediaOverlaySession? = null
    private var selectedStart: SharedMediaOverlayStart? = null

    // Reserve on the UI thread in tap order, before dispatching any file or database work.
    internal fun select(): SharedMediaOverlayStart {
        selectedStart?.cancel()
        return SharedMediaOverlayStart().also { selectedStart = it }
    }

    private var sessionBookId: String? = null
    private var archiveReader: SharedJvmEpubArchiveReader? = null
    private var chapterIndexBySpine: Map<Int, Int> = emptyMap()
    private var spineItemIndexByChapter: Map<Int, Int> = emptyMap()
    private var lastSpineItem: Int? = null
    private var baseProgress: BookTtsListeningProgressEntity? = null

    val ui: Flow<OverlayUi> = combine(playback, _progress, _chapterIndex, _book, _transcript) {
            state: SharedMediaOverlayPlaybackState,
            progress: BookTtsListeningProgressEntity?,
            chapter: Int,
            book: ListeningBook?,
            transcript: OverlayTranscript,
        ->
        val window = transcript.window
        OverlayUi(
            playback = state,
            progress = progress,
            chapterIndex = chapter,
            book = book,
            transcriptChunks = transcript.windowed,
            transcriptStartIndex = window.firstOrNull() ?: 0,
            transcriptChunkIndex = transcript.chunkIndex,
            transcriptChunkCount = transcript.chunks.size,
            transcriptBookId = transcript.bookId,
            transcriptChapterIndex = transcript.chapterIndex,
        )
    }

    init {
        // This singleton and its pending chapter selection have process lifetime.
        PlaybackHandoff.register(PlaybackHost.NARRATION) { stop() }
        engine.setSpeed(_speed.value)
        scope.launch {
            engine.state.collect(::onPlaybackState)
        }
    }

    // Preparing a sheet never replaces a playing session. Publish the book and its
    // verified archive together after the last suspension, on the sheet's main scope.
    internal fun prepare(
        scope: CoroutineScope,
        bookId: String,
        onError: (Throwable) -> Unit,
        onReady: (PreparedListenBook) -> Unit,
    ): Job = preparation.open(scope, bookId, onError) { next ->
        if (prepared?.book?.bookId != bookId) {
            transcriptJob?.cancel()
            _transcript.value = OverlayTranscript()
        }
        prepared = next
        onReady(next)
    }

    internal suspend fun saveProgress(progress: BookTtsListeningProgressEntity) = repository.saveProgress(progress)

    private suspend fun readableArchive(bookId: String): File? = withContext(Dispatchers.IO) {
        val file = repository.loadOverlayArchiveFile(bookId)
        if (file != null && SharedJvmEpubArchiveReader(file).use { it.isReadable() }) {
            file
        } else {
            Timber.tag(TAG).i("Listen overlay unavailable for book=$bookId: no seekable archive")
            null
        }
    }

    /**
     * Starts narration at [chapterIndex], resolving to the nearest narrated
     * chapter at or after it. Building the session here is the explicit
     * switch: playback of any previous book is replaced, and only here.
     * Navigation within narration afterwards never switches back to
     * synthesis. Returns false when there is nothing to narrate.
     */
    internal suspend fun start(bookId: String, chapterIndex: Int, selection: SharedMediaOverlayStart): Boolean {
        selection.checkCurrent()
        val selected = prepared?.takeIf { it.book.bookId == bookId } ?: return false
        val book = selected.book
        val archive = selected.archive ?: return false
        val narrated = book.mediaOverlay.narratedChapterIndices
        if (narrated.isEmpty()) return false
        val target = chapterIndex.takeIf { it in narrated }
            ?: narrated.filter { it >= chapterIndex }.minOrNull()
            ?: narrated.minOrNull()
            ?: return false
        val existing = session?.takeIf { sessionBookId == book.bookId }
        val saved = if (existing == null) repository.loadProgress(book.bookId) else null
        selection.checkCurrent()
        // The live archive and document cache can also be serving a natural continuation.
        // Read the selected chapter privately, then commit the handoff on main.
        val reader = SharedJvmEpubArchiveReader(archive)
        val cache = SharedMediaOverlayDocumentCache(book.overlayIndex, readSmil = reader::readTextOrNull)
        val live: SharedMediaOverlaySession
        val document: SharedMediaOverlayDocument
        val knownMapping = existing?.let { spineItemIndexByChapter }
        try {
            val (mapping, preparedDocument) = withContext(Dispatchers.IO) {
                val mapping = knownMapping
                    ?: sharedMediaOverlaySpineItemIndexByChapter(book.chapterContentPaths, book.overlayIndex)
                mapping to mapping[target]?.let(cache::document)
            }
            selection.checkCurrent()
            if (prepared !== selected || preparedDocument == null) return false
            document = preparedDocument
            live = existing ?: buildSession(book, archive, saved, reader, cache, mapping)
        } finally {
            if (archiveReader !== reader) reader.close()
        }
        live.setSpeed(_speed.value)
        val started = live.start(target, readerOffset = null, selection = selection, preparedDocument = document)
        selection.checkCurrent()
        if (started) {
            _book.value = book
            if (prepared?.book?.bookId == bookId) ensureTranscript(target)
        }
        return started
    }

    /**
     * Preloads the narration transcript for [chapterIndex] without touching
     * audio, so the sheet shows text even before the first play tap.
     *
     * No-op when the chapter's text is already loaded; otherwise the same
     * chapter text TTS would speak, with the highlight estimated from the
     * current clip progress.
     */
    fun ensureTranscript(chapterIndex: Int) {
        val book = prepared?.book ?: return
        val current = _transcript.value
        if (current.bookId == book.bookId && current.chapterIndex == chapterIndex && current.chunks.isNotEmpty()) {
            updateTranscriptProgress(playback.value.clipIndex, playback.value.clipProgress)
            return
        }
        loadTranscriptForChapter(book, chapterIndex)
    }

    private fun loadTranscriptForChapter(book: ListeningBook, chapter: Int) {
        transcriptJob?.cancel()
        _transcript.value = OverlayTranscript(bookId = book.bookId, chapterIndex = chapter)
        // Anchor snapshot: the session's entries only belong to this chapter
        // when the session is on this book at this chapter's spine item.
        // Anything else (idle sheet, another book's live session) keeps the
        // fractional estimate rather than a wrong chapter's anchors.
        val live = session?.takeIf {
            sessionBookId == book.bookId && it.currentSpineItemIndex == spineItemIndexByChapter[chapter]
        }
        val entries = live?.currentPlanEntries.orEmpty()
        transcriptJob = scope.launch {
            val chunks = withContext(Dispatchers.IO) {
                runCatching {
                    repository.loadChapter(book.bookId, chapter).chunks
                        .map { it.text }
                        .filter { it.isNotBlank() }
                }.getOrDefault(emptyList())
            }
            if (prepared?.book?.bookId != book.bookId) return@launch
            if (_transcript.value.bookId != book.bookId || _transcript.value.chapterIndex != chapter) return@launch
            val spans = withContext(Dispatchers.IO) {
                // The session must still be on this chapter's clips: a seek or
                // book switch mid-load cancels this job first, but a replay of
                // the same chapter keeps identical entries and stays valid.
                val current = session?.takeIf {
                    sessionBookId == book.bookId && it.currentPlanEntries == entries &&
                        it.currentSpineItemIndex == spineItemIndexByChapter[chapter]
                } ?: return@withContext emptyList()
                if (entries.isEmpty() || current.currentPlanEntries.isEmpty()) return@withContext emptyList()
                val reader = archiveReader ?: return@withContext emptyList()
                runCatching {
                    sharedOverlayClipChunkSpans(
                        clips = entries,
                        readHtml = { path -> runCatching { reader.readTextOrNull(path) }.getOrNull() },
                        chunkTexts = chunks,
                    )
                }.getOrDefault(emptyList())
            }
            if (prepared?.book?.bookId != book.bookId) return@launch
            if (_transcript.value.bookId != book.bookId || _transcript.value.chapterIndex != chapter) return@launch
            val estimated = sharedOverlayTranscriptChunkIndex(
                clipPlaybackIndex = playback.value.clipIndex,
                clipCount = if (sessionBookId == book.bookId) session?.clipCount ?: 0 else 0,
                chunkCount = chunks.size,
                clipFraction = playback.value.clipProgress,
                spans = spans,
            )
            _transcript.value = OverlayTranscript(
                bookId = book.bookId,
                chapterIndex = chapter,
                chunks = chunks,
                chunkIndex = estimated,
                clipSpans = spans,
            )
        }
    }

    private fun updateTranscriptProgress(clipPlaybackIndex: Int, clipFraction: Float = 0f) {
        val current = _transcript.value
        if (current.bookId != sessionBookId || current.chunks.isEmpty() || current.chapterIndex < 0) return
        val estimated = sharedOverlayTranscriptChunkIndex(
            clipPlaybackIndex = clipPlaybackIndex,
            clipCount = session?.clipCount ?: 0,
            chunkCount = current.chunks.size,
            clipFraction = clipFraction,
            spans = current.clipSpans,
        )
        if (estimated != current.chunkIndex) {
            _transcript.value = current.copy(chunkIndex = estimated)
        }
    }

    private fun buildSession(
        book: ListeningBook,
        archive: File,
        saved: BookTtsListeningProgressEntity?,
        reader: SharedJvmEpubArchiveReader,
        cache: SharedMediaOverlayDocumentCache,
        spineByChapter: Map<Int, Int>,
    ): SharedMediaOverlaySession {
        // Teardown of the previous book happens here, and only here: this is
        // the explicit switch, so whatever narrated before ends now.
        session?.stop()
        session = null
        sessionBookId = null
        runCatching { archiveReader?.close() }
        archiveReader = reader
        chapterIndexBySpine = buildMap {
            // First writer wins: a spine item split across chapters resolves to its first chapter.
            spineByChapter.entries.sortedBy { it.key }.forEach { (chapter, spine) -> putIfAbsent(spine, chapter) }
        }
        spineItemIndexByChapter = spineByChapter
        engine.attachBook(archive)
        engine.setSpeed(_speed.value)
        val built = SharedMediaOverlaySession(
            engine = engine,
            projector = ListenOverlayProjector(cache, chapterIndexBySpine),
            bookId = book.bookId,
            bookTitle = book.title,
            narrator = book.mediaOverlay.narrator,
            totalDurationMs = book.overlayIndex.totalDurationMs,
            overlayIndex = book.overlayIndex,
            spineItemIndexByChapter = spineByChapter,
            spineItemsInReadingOrder = sharedMediaOverlaySpineItemsInReadingOrder(book.chapters.size, spineByChapter),
            narrationProgressStore = narrationProgressStore,
        )
        session = built
        sessionBookId = book.bookId
        // Ownership itself transfers on a successful start, not here: building
        // is preparation, and a prepared-but-idle book must never borrow
        // another book's live position.
        baseProgress = saved
        _progress.value = null
        _chapterIndex.value = -1
        lastSpineItem = null
        transcriptJob?.cancel()
        _transcript.value = OverlayTranscript()
        return built
    }

    fun toggle() {
        if (playback.value.hasBook) session?.togglePlayPause()
    }

    fun stop() {
        selectedStart?.cancel()
        selectedStart = null
        stopInternalPlayback()
        // Ownership clears with playback: the mini player and sheets key off
        // the owner, so nothing keeps reporting a stopped session.
        _book.value = null
    }

    fun setSpeed(speed: Float) {
        val resolved = speed.coerceIn(0.5f, 3.0f)
        _speed.value = resolved
        saveListenOverlaySpeed(appContext, resolved)
        session?.setSpeed(resolved)
    }

    private fun stopInternalPlayback() {
        session?.stop()
    }

    private fun onPlaybackState(state: SharedMediaOverlayPlaybackState) {
        val spine = state.spineItemIndex ?: run {
            lastSpineItem = null
            return
        }
        // Clip advances within the same chapter only move the transcript
        // highlight; chapter bookkeeping below runs on chapter changes.
        // Position polls arrive here too, so the intra-clip fraction keeps
        // the highlight travelling inside long clips.
        if (spine == lastSpineItem) {
            updateTranscriptProgress(state.clipIndex, state.clipProgress)
            return
        }
        lastSpineItem = spine
        val book = _book.value ?: return
        val chapter = chapterIndexBySpine[spine] ?: return
        _chapterIndex.value = chapter
        // Chapter-granular progress: narration advances per clip, but Listen
        // persistence is per chapter — the honest resolution both hold.
        val percent = ((chapter + 1f) / book.chapters.size.coerceAtLeast(1) * 100f).coerceIn(0f, 99.9f)
        val old = baseProgress
        val next = (old?.takeIf { it.bookId == book.bookId }
            ?: BookTtsListeningProgressEntity(
                bookId = book.bookId,
                speechRate = loadTtsSpeechRate(appContext),
                pitch = loadTtsPitch(appContext),
            )).copy(
            chapterIndex = chapter,
            progressPercent = percent,
            completed = false,
            updatedAt = System.currentTimeMillis(),
        )
        baseProgress = next
        _progress.value = next
        scope.launch(Dispatchers.IO) { repository.saveProgress(next) }
        // A live session may continue while a different sheet previews its transcript.
        if (prepared?.book?.bookId == book.bookId) loadTranscriptForChapter(book, chapter)
    }

    /**
     * Listen-side overlay projector: chapter-level only.
     *
     * The reader resolves every clip to word offsets for highlighting; Listen
     * shows the same chapter text as a transcript instead, with each clip
     * anchored to its exact line (falling back to clip-progress estimates) —
     * so positions resolve to chapters and fragments stay null, with nothing
     * faked for paint.
     */
    private class ListenOverlayProjector(
        private val cache: SharedMediaOverlayDocumentCache,
        private val chapterIndexBySpine: Map<Int, Int>,
    ) : SharedMediaOverlayProjectionSource {
        override fun document(spineItemIndex: Int): SharedMediaOverlayDocument? =
            cache.document(spineItemIndex)

        override suspend fun project(spineItemIndex: Int, clipIndex: Int): SharedMediaOverlayProjection? {
            val document = cache.document(spineItemIndex) ?: return null
            val clip = document.clips.getOrNull(clipIndex) ?: return null
            return SharedMediaOverlayProjection(
                spineItemIndex = spineItemIndex,
                clipIndex = clipIndex,
                chapterIndex = chapterIndexBySpine[spineItemIndex],
                fragment = null,
                elementId = clip.elementId?.takeIf(String::isNotBlank),
            )
        }

        override suspend fun clipIndexForReaderPosition(spineItemIndex: Int, readerOffset: Int): Int? = null
    }

    companion object {
        private const val TAG = "LISTEN_OVERLAY_HOST"

        @Volatile
        private var instance: ListenOverlayHost? = null

        fun get(context: Context): ListenOverlayHost =
            instance ?: synchronized(this) {
                instance ?: ListenOverlayHost(context.applicationContext).also { instance = it }
            }
    }
}
