package io.github.fpqc.doxa.tts

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.paginatedreader.TimedWord
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.shared.parseSpendGuardSentinel
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import java.io.File

/** A worker needs one chunk and the original count, not a reference to the whole book. */
@UnstableApi
internal class GeneratedSpeechPlan(
    val index: Int,
    private val chunk: TtsChunk,
    private val count: Int,
    val metadata: TtsBookMetadata,
    private val speaker: String,
    private val mode: TtsMode,
) {
    enum class Use { FIRST, RETRY, PREFETCH }

    sealed interface Result {
        class Ready(val file: File, val unit: TtsChunk) : Result
        class Missing(val message: String?) : Result
        class Blocked(val message: String, val retryMs: Long?) : Result
    }

    suspend fun generate(
        title: String,
        generator: suspend (String, String?, Int, Int, String, String, TtsMode) -> TtsAudioData,
    ): TtsAudioData = generator(
        title, metadata.chapterTitle, index, count, chunk.spokenText.ifBlank { chunk.text }, speaker, mode,
    )

    /** The initial user request gets one rate-limit retry. Speculation must never retry a spend guard. */
    fun resolve(data: TtsAudioData, use: Use): Result {
        val guard = parseSpendGuardSentinel(data.error)
        if (guard != null) {
            val retry = if (use == Use.FIRST && guard.first == "RATE_LIMITED") {
                guard.second.coerceIn(1, 120) * 1000L
            } else null
            return Result.Blocked(requireNotNull(data.error), retry)
        }
        val file = data.audioFile
        if (file == null || data.serverText == null) return Result.Missing(data.error)
        return Result.Ready(file, timedChunk(data.wordTimings))
    }

    private fun timedChunk(timings: List<WordTimingInfo>?): TtsChunk {
        // An untimed replacement must not inherit the previous voice's timing.
        if (timings.isNullOrEmpty() || chunk.spokenText != chunk.text) {
            return if (chunk.timedWords.isEmpty()) chunk else chunk.copy(timedWords = emptyList())
        }
        val words = ArrayList<TimedWord>(timings.size)
        var from = 0
        for (timing in timings) {
            val offset = chunk.text.indexOf(timing.word, from)
            if (offset < 0) continue
            words.add(TimedWord(timing.word, timing.startTime, chunk.startOffsetInSource + offset))
            from = offset + timing.word.length
        }
        return chunk.copy(timedWords = words)
    }
}

/** Evaluate on each pass, including after waiting for the immediate successor. */
internal fun shouldGenerateAhead(
    index: Int,
    count: Int,
    pending: Set<Int>,
    ready: Set<Int>,
): Boolean = index in 0 until count && index !in pending && index !in ready
