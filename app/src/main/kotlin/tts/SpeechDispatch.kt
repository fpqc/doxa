package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.paginatedreader.SpeechMask
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

internal class SpeechNeighbour(val source: Int, val direction: Int) {
    val reply = CompletableDeferred<SpeechDispatch.Update?>()
}

// The service requests neighbours by source index. Layout disposal closes the
// request channel and completes the signal without passing a paginator to the service.
internal class StartingSpeech(
    units: List<TtsChunk>,
    val layout: Any,
    val completion: CompletableDeferred<SpeechDispatch.Update?>,
    val sourceCount: Int,
    val requests: Channel<SpeechNeighbour>? = null
) : List<TtsChunk> by units {
    suspend fun successor(direction: Int): SpeechDispatch.Update? {
        if (completion.isCompleted || requests == null) return completion.await()
        val request = SpeechNeighbour(requireNotNull(first().sourceIndex), direction)
        if (requests.trySend(request).isFailure) return completion.await()
        return select {
            completion.onAwait { it }
            request.reply.onAwait { it }
        } ?: completion.await()
    }
}

/** Main-looper handoff. The service keeps playing its current audio. A new
 * projection can replace the successor only at a dispatch boundary. */
internal class SpeechDispatch(val book: String, private var currentMasks: Set<SpeechMask>) {
    private var starting: StartingSpeech? = null
    fun needsRebind(layout: Any) = starting?.let { it.layout !== layout } == true
    fun canExtend(direction: Int): Boolean {
        val window = starting ?: return false
        val source = window.first().sourceIndex ?: return false
        return if (direction < 0) source > 0 else source + 1 < window.sourceCount
    }

    val masks get() = currentMasks
    fun accepted(units: List<TtsChunk>) {
        units.firstOrNull()?.masks?.let { currentMasks = it }
        starting = units as? StartingSpeech
        update = null
        fenced = false
    }

    private val loading = MutableStateFlow(false)
    private var revision = 0L
    private var update: Update? = null
    private var failed = false

    data class Update(val units: List<TtsChunk>, val rules: ReaderTtsReplacementPreferences)
    data class Move(val units: List<TtsChunk>, val index: Int)

    // Only a change in evaluated conditions fences prepared cloud audio.
    var onFence: (() -> Unit)? = null
    @Volatile private var audioRevision = 0L
    @Volatile var fenced = false
        private set

    fun audioTicket() = audioRevision
    fun acceptsAudio(ticket: Long) = !fenced && audioRevision == ticket

    fun begin(changed: Boolean = true): Long {
        if (changed) {
            val stale = starting
            starting = null
            audioRevision++
            loading.value = true
            stale?.completion?.complete(null)
        }
        if (changed && !fenced) {
            fenced = true
            onFence?.invoke()
        }
        update = null
        failed = false
        loading.value = true
        return ++revision
    }

    fun finish(ticket: Long, value: Update?, failure: Boolean = false) {
        if (ticket != revision) return
        update = value
        failed = failure
        loading.value = false
    }

    fun abandon(ticket: Long) {
        if (ticket == revision && loading.value) finish(ticket, null, failure = true)
    }

    // Never stall a successor inside the ready document. At its edge the
    // reader can supply an adjacent window before the complete stream.
    suspend fun await(edge: Boolean = false, direction: Int = 1): Boolean {
        val pending = starting
        if (pending != null && (edge || pending.completion.isCompleted)) {
            val full = pending.successor(direction)
            if (starting === pending) {
                if (full != null) update = full else if (edge) return false
            } else if (starting != null) {
                return false
            }
        }
        while (loading.value) loading.first { !it }
        return !failed
    }

    fun move(from: TtsChunk, direction: Int): Move? {
        val replacement = update ?: return null
        val range = requireNotNull(from.authored)
        val source = requireNotNull(from.sourceIndex)
        val units = replacement.units
        if (direction < 0) {
            val index = units.indexOfLast {
                val file = requireNotNull(it.sourceIndex)
                file < source || file == source && requireNotNull(it.authored).end <= range.start
            }
            return Move(units, index)
        }
        val index = units.indexOfFirst {
            val file = requireNotNull(it.sourceIndex)
            file > source || file == source && requireNotNull(it.authored).end > range.end
        }
        if (index < 0) return Move(units, units.size)
        val next = units[index]
        if (next.sourceIndex != source) return Move(units, index)
        val span = requireNotNull(next.authored)
        val delta = span.displayedAfter(range.end) ?: return Move(units, index + 1)
        if (delta == 0) return Move(units, index)
        val suffix = next.copy(
            text = next.text.drop(delta), authored = span.suffix(delta),
            visibleOffset = next.visibleOffset + delta,
            startOffsetInSource = next.startOffsetInSource + delta
        ).withTtsReplacements(replacement.rules, book)
        return Move(units.toMutableList().also { it[index] = suffix }, index)
    }

    companion object {
        // Cleared by the owning service on stop. Never retain a screen or a paginator.
        val session = androidx.compose.runtime.mutableStateOf<SpeechDispatch?>(null)
        fun forStream(book: String?, units: List<TtsChunk>): SpeechDispatch? {
            val masks = units.firstOrNull()?.masks ?: return null
            if (book == null || masks.isEmpty() && units !is StartingSpeech) return null
            return SpeechDispatch(book, masks).also { it.starting = units as? StartingSpeech }
        }
    }
}
