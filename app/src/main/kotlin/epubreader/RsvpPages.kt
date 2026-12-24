package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.paginatedreader.PaginatedSelection
import io.github.fpqc.doxa.paginatedreader.TextContentBlock
import io.github.fpqc.doxa.shared.reader.SharedPlaybackFragment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** The page is a projection of the word, never the viewport's position. */
internal class RsvpPages(
    val session: RsvpSession,
    val count: Int,
    private val scope: CoroutineScope,
    private val pageFor: suspend (Locator) -> Int?,
    private val firstText: suspend (Int) -> Locator?,
) {
    var page by mutableIntStateOf(-1)
        private set
    private var seek: Job? = null

    suspend fun track() {
        snapshotFlow { session.currentPositionSnapshot() }.conflate().collect { position ->
            if (position != null) pageFor(position)?.let { page = it }
        }
    }

    private var turnId = 0L

    fun beginTurn(): Long {
        seek?.cancel()
        session.holdForTurn(true)
        return ++turnId
    }

    // Only explicit user turns come here. Following the orange word never starts a turn.
    fun settleTurn(id: Long, from: Int, to: Int) {
        if (id != turnId) return
        seek = scope.launch {
            try {
                if (from == to || to !in 0 until count) return@launch
                val direction = if (to < from) -1 else 1
                val at = readablePage(to, count, direction, firstText) ?: return@launch
                if (id == turnId) session.seekToAnchor(at, at.chapterIndex, direction, session.isPlaying)
            } finally {
                if (id == turnId) session.holdForTurn(false)
            }
        }
    }

    private fun interruptTurn() {
        ++turnId
        seek?.cancel()
        session.holdForTurn(false)
    }

    fun step(delta: Int) = request { current -> current + delta }

    fun goTo(target: Int) = request { target }

    private fun request(destination: (Int) -> Int) {
        // Input can arrive before Compose publishes the new page after a seek.
        val at = session.currentPositionSnapshot() ?: return
        interruptTurn()
        seek = scope.launch {
            val current = pageFor(at) ?: return@launch
            val target = destination(current)
            if (target !in 0 until count) return@launch
            val direction = if (target < current) -1 else 1
            val locator = readablePage(target, count, direction, firstText) ?: return@launch
            session.seekToAnchor(locator, locator.chapterIndex, direction, continuePlaying = session.isPlaying)
        }
    }

    fun select(selection: PaginatedSelection, source: Int) {
        interruptTurn()
        val at = Locator(source, selection.startBlockIndex, selection.startBlockCharOffset + selection.startOffset)
        session.seekToAnchor(at, source, continuePlaying = session.isPlaying)
    }

    fun highlight(source: Int?, blocks: List<TextContentBlock>): SharedPlaybackFragment? {
        val word = session.currentWord ?: return null
        if (source != word.spineIndex) return null
        val block = blocks.firstOrNull {
            it.blockIndex == word.blockIndex && it.startCharOffsetInSource < word.charEnd &&
                it.startCharOffsetInSource + it.content.length > word.charOffset
        } ?: return null
        return SharedPlaybackFragment(block.cfi ?: return null, word.charOffset, word.charEnd)
    }

    fun dispose() = interruptTurn()
}

internal val LocalRsvpPages = staticCompositionLocalOf<RsvpPages?> { null }

internal suspend fun readablePage(
    start: Int, count: Int, direction: Int, firstText: suspend (Int) -> Locator?,
): Locator? {
    require(direction == 1 || direction == -1)
    var page = start
    while (page in 0 until count) {
        firstText(page)?.let { return it }
        page += direction
    }
    return null
}
