package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.fpqc.doxa.epub.SourcePoint
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpRampState
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.reader.RsvpWord
import io.github.fpqc.doxa.shared.reader.computeParagraphBeatMs
import io.github.fpqc.doxa.shared.reader.computeWordDurationMs
import io.github.fpqc.doxa.shared.reader.findStartWordIndex
import io.github.fpqc.doxa.shared.reader.nextSentenceStart
import io.github.fpqc.doxa.shared.reader.previousSentenceStart
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Call from the reader UI dispatcher, which also owns [scope] and the cache. */
@Stable
internal class RsvpSession(
    initialSettings: RsvpSettings,
    private val persistSettings: (RsvpSettings) -> Unit,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) {
    var isOpen by mutableStateOf(false)
        private set
    var isClosing by mutableStateOf(false)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var isEmptyBook by mutableStateOf(false)
        private set
    var isLoadFailed by mutableStateOf(false)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var isFixationBeat by mutableStateOf(false)
        private set
    var isAtBookEnd by mutableStateOf(false)
        private set
    var settings by mutableStateOf(initialSettings.normalized())
        private set
    var rampState by mutableStateOf(RsvpRampState.fromSettings(settings))
        private set
    var currentWord by mutableStateOf<RsvpWord?>(null)
        private set
    var currentSpineIndex by mutableStateOf(0)
        private set
    var currentWordIndex by mutableStateOf(0)
        private set
    var currentSpineWordCount by mutableStateOf(0)
        private set
    var chapterTitle by mutableStateOf<String?>(null)
        private set
    var bookProgress by mutableStateOf<Float?>(null)
        private set
    var wordsReadInSession by mutableStateOf(0)
        private set

    private var provider: RsvpSpineProvider? = null
    private var lastLaunchAnchor: Pair<Locator?, Int>? = null
    private var currentSpine: RsvpSpineData? = null
    private var generation = 0
    private var openJob: Job? = null
    private var playbackJob: Job? = null
    private val turning = MutableStateFlow(false)

    fun holdForTurn(hold: Boolean) { turning.value = hold }
    private var preloadJob: Job? = null
    private var metaJob: Job? = null
    private var preloadFrom: Int? = null
    private var preloadedNext: Pair<Int, Int?>? = null
    private var wordCounted = false
    private var beatCompleted = false
    private var playAfterSeek = false
    private var cacheLock = Mutex()
    private val cache = LinkedHashMap<Int, RsvpSpineData>(6, 0.75f, true)

    private sealed interface SpineSearchResult {
        data class Found(val spine: RsvpSpineData) : SpineSearchResult
        data object EndReached : SpineSearchResult
        data object Unavailable : SpineSearchResult
    }

    fun currentPositionSnapshot(): Locator? =
        currentWord?.let { Locator(currentSpineIndex, it.blockIndex, it.charOffset) }

    fun open(provider: RsvpSpineProvider, startLocator: Locator?, startChapterIndex: Int) {
        dispose()
        playAfterSeek = false
        this.provider = provider
        lastLaunchAnchor = startLocator to startChapterIndex
        val gen = generation
        val chapter = startLocator?.chapterIndex ?: startChapterIndex
        isOpen = true
        isLoading = true
        isEmptyBook = false
        isLoadFailed = false
        isAtBookEnd = false
        currentSpineIndex = chapter.coerceAtLeast(0)
        currentWordIndex = 0
        currentSpineWordCount = 0
        chapterTitle = null
        bookProgress = null
        wordsReadInSession = 0
        rampState = RsvpRampState.fromSettings(settings)
        openJob = scope.launch {
            val start = chapter.coerceIn(0, (provider.spineCount - 1).coerceAtLeast(0))
            val forward = findSpine(provider, start, 1, gen)
            val result = when (forward) {
                is SpineSearchResult.Found -> forward
                SpineSearchResult.EndReached -> findSpine(provider, start - 1, -1, gen)
                SpineSearchResult.Unavailable -> SpineSearchResult.Unavailable
            }
            if (gen != generation) return@launch
            when (result) {
                SpineSearchResult.EndReached -> isEmptyBook = true
                SpineSearchResult.Unavailable -> isLoadFailed = true
                is SpineSearchResult.Found -> {
                    val spine = result.spine
                    val anchor = startLocator?.takeIf { it.chapterIndex == spine.spineIndex }
                    val index = if (anchor == null) 0 else withContext(ioDispatcher) {
                        val authoredOffset = provider.captureAuthoredOffset(anchor)
                        findStartWordIndex(spine.words, anchor.blockIndex, anchor.charOffset, authoredOffset)
                    }
                    if (gen != generation) return@launch
                    selectWord(provider, spine, index.coerceIn(spine.words.indices), gen, forceMetadata = true)
                    preloadNext(provider, gen)
                }
            }
            if (gen == generation) isLoading = false
        }
    }

    fun retryOpen() {
        if (!isOpen || isClosing || !isLoadFailed) return
        val source = provider ?: return
        val anchor = lastLaunchAnchor ?: (null to currentSpineIndex)
        open(source, anchor.first, anchor.second)
    }

    fun play() {
        val source = provider ?: return
        if (!isOpen || isClosing || isLoading || isEmptyBook || isLoadFailed || isAtBookEnd || isPlaying) return
        if (openJob?.isActive == true) {
            playAfterSeek = true
            return
        }
        if (currentWord == null) return
        launchPlaybackLoop(source, generation)
    }

    private fun launchPlaybackLoop(source: RsvpSpineProvider, gen: Int) {
        isPlaying = true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                while (isPlaying && gen == generation) {
                    val spine = currentSpine ?: break
                    val word = currentWord ?: break
                    if (!wordCounted) {
                        val wordMs = computeWordDurationMs(word, rampState.effectiveWpm(), settings.smartPunctuationPause)
                        delayFn(wordMs)
                        ensureActive()
                        if (gen != generation) break
                        rampState = rampState.advance(wordMs)
                        wordsReadInSession++
                        wordCounted = true
                    }
                    if (!beatCompleted && word.isParagraphEnd && settings.displayStyle == RsvpDisplayStyle.LETTER_LOCK) {
                        isFixationBeat = true
                        val beatMs = computeParagraphBeatMs(rampState.effectiveWpm(), settings.smartPunctuationPause)
                        delayFn(beatMs)
                        ensureActive()
                        if (gen != generation) break
                        rampState = rampState.advance(beatMs)
                        isFixationBeat = false
                        beatCompleted = true
                    }
                    // A user turn owns the destination until the pager settles. Keep Play/Pause live.
                    if (turning.value) turning.first { !it }
                    if (currentWordIndex < spine.words.lastIndex) {
                        selectWord(source, spine, currentWordIndex + 1, gen)
                    } else {
                        val next = findSpine(source, spine.spineIndex + 1, 1, gen)
                        if (gen != generation) break
                        when (next) {
                            SpineSearchResult.EndReached -> {
                                isAtBookEnd = true
                                refreshMetadata(source, gen)
                                break
                            }
                            SpineSearchResult.Unavailable -> break
                            is SpineSearchResult.Found -> selectWord(source, next.spine, 0, gen)
                        }
                    }
                    if (currentSpineWordCount - currentWordIndex <= 30) preloadNext(source, gen)
                }
            } finally {
                if (gen == generation && isPlaying && currentCoroutineContext()[Job] == playbackJob) {
                    isPlaying = false
                    isFixationBeat = false
                }
            }
        }
        playbackJob = job
        job.start()
    }

    fun pause() {
        playAfterSeek = false
        playbackJob?.cancel()
        playbackJob = null
        isPlaying = false
        isFixationBeat = false
    }

    fun togglePlayPause() {
        if (isPlaying) pause() else play()
    }

    fun stepWord(delta: Int) {
        if (delta == 0) return
        navigate { source, initialSpine, initialIndex, gen ->
            val direction = if (delta > 0) 1 else -1
            var spine = initialSpine
            var index = initialIndex.toLong() + delta
            while (index !in 0L..spine.words.lastIndex.toLong()) {
                val adjacent = (findSpine(source, spine.spineIndex + direction, direction, gen)
                    as? SpineSearchResult.Found)?.spine ?: break
                index = if (direction > 0) index - spine.words.size else index + adjacent.words.size
                spine = adjacent
            }
            spine to index.coerceIn(0L, spine.words.lastIndex.toLong()).toInt()
        }
    }

    fun jumpSentence(forward: Boolean) {
        navigate { source, spine, index, gen ->
            val target = if (forward) nextSentenceStart(spine.words, index) else previousSentenceStart(spine.words, index)
            if (target in spine.words.indices) {
                spine to target
            } else {
                val direction = if (forward) 1 else -1
                val adjacent = (findSpine(source, spine.spineIndex + direction, direction, gen)
                    as? SpineSearchResult.Found)?.spine ?: return@navigate null
                val lastSentence = if (forward) 0 else {
                    adjacent.words.indexOfLast { it.isSentenceStart }.coerceAtLeast(0)
                }
                adjacent to lastSentence
            }
        }
    }

    fun jumpSection(forward: Boolean) {
        navigate { source, spine, index, gen ->
            val direction = if (forward) 1 else -1
            val toc = try {
                withContext(ioDispatcher) { source.toc() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: java.io.IOException) {
                return@navigate null
            }
            // SourceToc synthesizes file markers when neither NAV nor NCX has usable entries.
            if (toc == null || toc.rows.firstOrNull()?.entry == null) {
                val adjacent = findSpine(source, spine.spineIndex + direction, direction, gen)
                return@navigate (adjacent as? SpineSearchResult.Found)?.spine?.let { it to 0 }
            }

            val word = spine.words[index]
            val offset = word.authoredOffset ?: withContext(ioDispatcher) {
                source.captureAuthoredOffset(Locator(spine.spineIndex, word.blockIndex, word.charOffset))
            } ?: return@navigate null
            val current = SourcePoint(spine.spineIndex, offset)
            // Previous means the entry preceding the active section, even mid-sentence.
            var marker = if (forward) toc.next(current) else toc.previous(toc.active(current)?.start ?: current)
            while (marker != null) {
                val start = marker.start
                val target = if (start.sourceIndex == spine.spineIndex) spine else {
                    when (val loaded = loadSpine(source, start.sourceIndex, gen)) {
                        RsvpSpineLoadResult.Unavailable -> return@navigate null
                        is RsvpSpineLoadResult.Loaded -> loaded.data
                    }
                }
                val first = target.words.indexOfFirst { candidate ->
                    val at = candidate.authoredOffset
                    at != null && at + candidate.text.length > start.offset
                }
                if (first >= 0) {
                    val point = SourcePoint(start.sourceIndex, target.words[first].authoredOffset!!)
                    if (forward && point > current || !forward && point < current &&
                        toc.active(point)?.start == start) return@navigate target to first
                }
                // An illustration or trailing anchor can have no displayable word.
                marker = if (forward) toc.next(start) else toc.previous(start)
            }
            null
        }
    }

    fun seekInCurrentSpine(fraction: Float) {
        if (fraction.isNaN()) return
        navigate { _, spine, _, _ ->
            spine to (fraction.coerceIn(0f, 1f) * spine.words.lastIndex).roundToInt()
        }
    }

    fun restartCurrentChapter() = seekInCurrentSpine(0f)

    fun seekToAnchor(
        locator: Locator?,
        chapterIndex: Int,
        direction: Int = 1,
        continuePlaying: Boolean = false,
    ): Job? {
        val source = provider ?: return null
        if (!isOpen || isClosing || isLoading || isLoadFailed) return null
        if (!continuePlaying && isPlaying) return null
        val seamlessResume = continuePlaying && isPlaying
        if (seamlessResume) {
            // Clear playbackJob before cancel so the old loop's finally leaves isPlaying true.
            val oldPlayback = playbackJob
            playbackJob = null
            oldPlayback?.cancel()
            isFixationBeat = false
        }
        playAfterSeek = continuePlaying
        openJob?.cancel()
        val gen = generation
        val step = if (direction < 0) -1 else 1
        lastLaunchAnchor = locator to chapterIndex
        val job = scope.launch {
            val start = (locator?.chapterIndex ?: chapterIndex).coerceIn(0, (source.spineCount - 1).coerceAtLeast(0))
            val forward = findSpine(source, start, step, gen)
            val result = when (forward) {
                is SpineSearchResult.Found -> forward
                SpineSearchResult.EndReached -> findSpine(source, start - step, -step, gen)
                SpineSearchResult.Unavailable -> SpineSearchResult.Unavailable
            }
            if (gen != generation) return@launch
            if (result is SpineSearchResult.Found) {
                val spine = result.spine
                val anchor = locator?.takeIf { it.chapterIndex == spine.spineIndex }
                val index = if (anchor == null) {
                    if (step < 0 && spine.spineIndex < start) spine.words.lastIndex else 0
                } else withContext(ioDispatcher) {
                    val authoredOffset = source.captureAuthoredOffset(anchor)
                    findStartWordIndex(spine.words, anchor.blockIndex, anchor.charOffset, authoredOffset)
                }
                if (gen != generation) return@launch
                selectWord(source, spine, index.coerceIn(spine.words.indices), gen, forceMetadata = true)
                preloadNext(source, gen)
                if (currentCoroutineContext()[Job] == openJob) openJob = null
                if (playAfterSeek) {
                    playAfterSeek = false
                    if (isPlaying) {
                        if (!isAtBookEnd && currentWord != null) launchPlaybackLoop(source, gen) else isPlaying = false
                    } else {
                        play()
                    }
                }
            } else {
                playAfterSeek = false
                if (seamlessResume) isPlaying = false
                if (currentCoroutineContext()[Job] == openJob) openJob = null
            }
        }
        openJob = job
        return job
    }

    private fun navigate(
        destination: suspend (RsvpSpineProvider, RsvpSpineData, Int, Int) -> Pair<RsvpSpineData, Int>?,
    ) {
        val source = provider ?: return
        val spine = currentSpine ?: return
        if (!isOpen || isClosing || isLoading || isLoadFailed) return
        pause()
        playAfterSeek = false
        openJob?.cancel()
        val gen = generation
        val index = currentWordIndex
        openJob = scope.launch {
            val (targetSpine, targetIndex) = destination(source, spine, index, gen) ?: run {
                playAfterSeek = false
                return@launch
            }
            ensureActive()
            if (gen != generation) return@launch
            selectWord(source, targetSpine, targetIndex, gen, forceMetadata = true)
            preloadNext(source, gen)
            if (currentCoroutineContext()[Job] == openJob) openJob = null
            if (playAfterSeek) {
                playAfterSeek = false
                play()
            }
        }
    }

    fun adjustWpm(delta: Int) = setWpm(rampState.displayWpm() + delta)

    fun setWpm(wpm: Int) {
        val next = settings.copy(wpm = wpm).normalized()
        settings = next
        rampState = rampState.copy(
            targetWpm = next.rampTargetWpm,
            enabled = next.rampEnabled,
        ).rebaseAtCurrentSpeed(next.wpm)
        persistSettings(next)
    }

    fun setDisplayStyle(style: RsvpDisplayStyle) = updateSettings { it.copy(displayStyle = style) }

    fun updateSettings(transform: (RsvpSettings) -> RsvpSettings) {
        val previous = settings
        val next = transform(previous).normalized()
        if (next == previous) return
        settings = next
        if (next.wpm != previous.wpm || next.rampEnabled != previous.rampEnabled ||
            next.rampTargetWpm != previous.rampTargetWpm || next.rampDurationSeconds != previous.rampDurationSeconds
        ) {
            rampState = RsvpRampState.fromSettings(next)
        }
        if (next.displayStyle == RsvpDisplayStyle.NORMAL) isFixationBeat = false
        persistSettings(next)
    }

    fun resetRamp() {
        rampState = rampState.reset()
    }

    fun onHostBackgrounded() = pause()

    suspend fun closeWithSync(onResolved: suspend (Locator?) -> Unit) {
        if (!isOpen || isClosing) return
        val source = provider
        val word = currentWord
        val spine = currentSpineIndex
        pause()
        playAfterSeek = false
        isClosing = true
        openJob?.cancel()
        preloadJob?.cancel()
        metaJob?.cancel()
        openJob = null
        preloadJob = null
        metaJob = null
        val gen = ++generation
        try {
            val locator = if (source == null || word == null) null else withContext(ioDispatcher) {
                source.resolveLocator(spine, word.blockIndex, word.charOffset, word.authoredOffset)
            }
            if (gen == generation) onResolved(locator)
        } finally {
            if (gen == generation) dispose()
        }
    }

    suspend fun closeAndResolveLocator(): Locator? {
        var resolved: Locator? = null
        closeWithSync { resolved = it }
        return resolved
    }

    fun dispose() {
        generation++
        playAfterSeek = false
        pause()
        openJob?.cancel()
        preloadJob?.cancel()
        metaJob?.cancel()
        openJob = null
        preloadJob = null
        metaJob = null
        preloadFrom = null
        preloadedNext = null
        cache.clear()
        cacheLock = Mutex()
        provider = null
        lastLaunchAnchor = null
        currentSpine = null
        currentWord = null
        isOpen = false
        isClosing = false
        isLoading = false
        isLoadFailed = false
    }

    private suspend fun findSpine(
        source: RsvpSpineProvider,
        start: Int,
        direction: Int,
        gen: Int,
    ): SpineSearchResult {
        val hint = preloadedNext
        var index = if (direction == 1 && hint != null && hint.first == start) {
            hint.second ?: return SpineSearchResult.EndReached
        } else start
        while (index in 0 until source.spineCount && gen == generation) {
            currentCoroutineContext().ensureActive()
            val result = loadSpine(source, index, gen)
            if (gen != generation) return SpineSearchResult.Unavailable
            when (result) {
                RsvpSpineLoadResult.Unavailable -> return SpineSearchResult.Unavailable
                is RsvpSpineLoadResult.Loaded -> if (result.data.words.isNotEmpty()) {
                    return SpineSearchResult.Found(result.data)
                }
            }
            index += direction
        }
        return if (gen == generation) SpineSearchResult.EndReached else SpineSearchResult.Unavailable
    }

    private suspend fun loadSpine(source: RsvpSpineProvider, index: Int, gen: Int): RsvpSpineLoadResult =
        cacheLock.withLock {
            if (gen != generation) return@withLock RsvpSpineLoadResult.Unavailable
            cache[index]?.let { return@withLock RsvpSpineLoadResult.Loaded(it) }
            val result = withContext(ioDispatcher) { source.loadSpine(index) }
            currentCoroutineContext().ensureActive()
            if (gen == generation && result is RsvpSpineLoadResult.Loaded) {
                cache[index] = result.data
                if (cache.size > 5) cache.remove(cache.keys.first())
            }
            result
        }

    private fun selectWord(
        source: RsvpSpineProvider,
        spine: RsvpSpineData,
        index: Int,
        gen: Int,
        forceMetadata: Boolean = false,
    ) {
        val changedSpine = currentSpine?.spineIndex != spine.spineIndex
        if (changedSpine) chapterTitle = spine.title
        currentSpine = spine
        currentSpineIndex = spine.spineIndex
        currentSpineWordCount = spine.words.size
        currentWordIndex = index
        currentWord = spine.words[index]
        isAtBookEnd = false
        isFixationBeat = false
        wordCounted = false
        beatCompleted = false
        if (changedSpine || forceMetadata || index % 10 == 0) refreshMetadata(source, gen)
    }

    private fun refreshMetadata(source: RsvpSpineProvider, gen: Int) {
        val spine = currentSpine ?: return
        val offset = currentWord?.authoredOffset
        val end = isAtBookEnd
        metaJob?.cancel()
        metaJob = scope.launch {
            val title = withContext(ioDispatcher) { source.titleFor(spine.spineIndex, offset) }
            ensureActive()
            if (gen != generation) return@launch
            chapterTitle = title ?: spine.title
            val progress = withContext(ioDispatcher) { source.progressFor(spine.spineIndex, offset, end) }
            ensureActive()
            if (gen == generation) bookProgress = progress
        }
    }

    private fun preloadNext(source: RsvpSpineProvider, gen: Int) {
        val from = currentSpineIndex
        if (preloadFrom == from) return
        preloadJob?.cancel()
        preloadFrom = from
        preloadedNext = null
        preloadJob = scope.launch {
            val next = findSpine(source, from + 1, 1, gen)
            ensureActive()
            if (gen == generation) {
                when (next) {
                    is SpineSearchResult.Found -> preloadedNext = (from + 1) to next.spine.spineIndex
                    SpineSearchResult.EndReached -> preloadedNext = (from + 1) to null
                    SpineSearchResult.Unavailable -> {
                        preloadFrom = null
                        preloadedNext = null
                    }
                }
            }
        }
    }
}
