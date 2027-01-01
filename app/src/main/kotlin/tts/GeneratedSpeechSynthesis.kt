/*
 * Episteme Reader - A native Android document reader.
 * Copyright (C) 2026 Episteme
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * mail: epistemereader@gmail.com
 */
package io.github.fpqc.doxa.tts

import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.BuildConfig
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Result
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Use
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

private const val PREFETCH_LOOKAHEAD = 5
private const val MISSING_CHUNK_RETRY_MS = 1_000L

/** One producer group per player. A stop retires every loop, including a delayed retry. */
@UnstableApi
internal class GeneratedSpeechSynthesis(
    private val lifetime: TtsPlaybackLifetime,
    private val cache: GeneratedSpeechCache,
    private val playlist: GeneratedSpeechPlaylist,
    private val state: StateFlow<TtsPlaybackManager.TtsState>,
    private val generator: suspend (String, String?, Int, Int, String, String, TtsMode) -> TtsAudioData,
    private val unknownTitle: () -> String,
    private val failed: (Result) -> Unit,
    private val playerDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val group = SupervisorJob(lifetime.scope.coroutineContext[Job])
    private val scope = CoroutineScope(group + playerDispatcher)
    private val jobs = ConcurrentHashMap<Int, Job>()
    val pending: Map<Int, Job> get() = jobs
    private var loop: Job? = null
    @Volatile var lastIndex = -1
        private set
    private val failures = mutableMapOf<Int, Int>()

    fun cancel() {
        group.cancelChildren()
        jobs.clear()
        loop = null
        lastIndex = -1
    }

    fun retire() {
        failures.clear()
        cache.clear()
    }

    fun accepted(index: Int) {
        failures.remove(index)
    }

    /** Synthesis runs on IO. Only the player looper may adopt a failure or a file. */
    suspend fun prepare(plan: GeneratedSpeechPlan, use: Use, current: () -> Boolean): Result? {
        if (!current()) return null
        val data = plan.generate(plan.metadata.bookTitle ?: unknownTitle(), generator)
        if (!current()) {
            cache.discardUnpublished(data.audioFile)
            return null
        }
        val result = plan.resolve(data, use)
        if (result is Result.Ready) return result
        cache.discardUnpublished(data.audioFile)
        cache.onPlayer(current) {
            if (result is Result.Missing) {
                val count = (failures[plan.index] ?: 0) + 1
                failures[plan.index] = count
                if (BuildConfig.DEBUG && shouldGiveUpTtsChunkGeneration(count)) {
                    Timber.tag(TTS_CHUNK_NAV_DIAG_TAG).w("required-chunk-still-missing chunk=${plan.index} use=$use failureCount=$count")
                }
                if (use == Use.PREFETCH) return@onPlayer
            }
            failed(result)
        }
        if (result is Result.Blocked && result.retryMs != null && current()) {
            delay(result.retryMs)
            if (current()) return result
        }
        return null
    }

    fun prefetch(
        from: Int,
        count: Int,
        current: () -> Boolean,
        planAt: (Int) -> GeneratedSpeechPlan,
        publish: (Int, TtsChunk) -> Unit,
    ) {
        if (lifetime.released || !current()) return
        val next = resolveNextPlayableTtsChunkIndex(from, count) ?: return
        if (shouldSkipExistingTtsPrefetchLoop(
                from, lastIndex, loop?.isActive == true, cache.contains(next), jobs.containsKey(next),
            )
        ) return
        lastIndex = from
        loop = scope.launch {
            for (distance in 1..PREFETCH_LOOKAHEAD) {
                if (!current()) return@launch
                val index = from + distance
                if (!shouldGenerateAhead(index, count, jobs.keys, cache.indices)) continue
                val plan = planAt(index)
                val job = launch(io) produce@{
                    val ready = prepare(plan, Use.PREFETCH, current) as? Result.Ready ?: return@produce
                    cache.publish(index, ready.file, current) {
                        accepted(index)
                        publish(index, ready.unit)
                    }
                }
                jobs[index] = job
                job.invokeOnCompletion { jobs.remove(index, job) }
                if (distance != 1) continue
                job.join()
                if (!current()) return@launch
                if (shouldStopTtsPrefetchAfterMissingChunk(cache.contains(index), playlist.position(index))) {
                    delay(MISSING_CHUNK_RETRY_MS)
                    if (current() && !cache.contains(index) && !jobs.containsKey(index) &&
                        playlist.currentIndex == from && state.value.isLoading
                    ) {
                        lastIndex = -1
                        prefetch(from, count, current, planAt, publish)
                    }
                    return@launch
                }
            }
        }
    }
}
