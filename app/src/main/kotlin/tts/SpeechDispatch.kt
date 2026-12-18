package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.paginatedreader.SpeechMask
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Main-looper handoff. The service keeps playing its current audio. A new
 * projection can replace the successor only at a dispatch boundary. */
internal class SpeechDispatch(val book: String, private var currentMasks: Set<SpeechMask>) {
    val masks get() = currentMasks
    fun accepted(units: List<TtsChunk>) {
        units.firstOrNull()?.masks?.let { currentMasks = it }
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
        if (changed) audioRevision++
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

    suspend fun await(): Boolean {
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
            return if (book == null || masks.isEmpty()) null else SpeechDispatch(book, masks)
        }
    }
}
