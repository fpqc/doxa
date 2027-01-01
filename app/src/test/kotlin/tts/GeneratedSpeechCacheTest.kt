package io.github.fpqc.doxa.tts

import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Result.Ready
import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GeneratedSpeechCacheTest {
    @get:Rule val temp = TemporaryFolder()

    private fun File.ready() = Ready(this, TtsChunk(name, "test", 0))

    private fun chunk() = File.createTempFile("tts_audio_chunk_", ".wav", temp.root)

    // Keep IO disposal queued while the test drives the player and replaces the playlist.
    private fun TestScope.fixture(): Pair<TtsPlaybackLifetime, GeneratedSpeechCache> {
        val lifetime = TtsPlaybackLifetime(StandardTestDispatcher(testScheduler, "io"))
        return lifetime to GeneratedSpeechCache(lifetime, StandardTestDispatcher(testScheduler, "player"))
    }

    @Test fun stopThenStartOnTheSameIndexDisposesOnlyTheDetachedBook() = runTest {
        val (lifetime, cache) = fixture()
        val old = chunk()
        val replacement = chunk()
        cache.publish(0, old.ready(), { true }) {}
        // Queue the new publication first, then stop the old session before the player runs.
        val publish = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.publish(0, replacement.ready(), { true }) {
                assertTrue(old.exists())
                assertEquals(replacement, cache[0]?.file)
            }
        }
        cache.clear()
        assertNull(cache[0])
        assertTrue(old.exists())
        publish.join()
        testScheduler.advanceUntilIdle()
        assertFalse(old.exists())
        assertTrue(replacement.exists())
        assertEquals(replacement, cache[0]?.file)
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
        assertFalse(replacement.exists())
    }

    @Test fun aGenerationChangeBeforeTheMainHandoffRejectsFileAndTimedTextTogether() = runTest {
        val (lifetime, cache) = fixture()
        val current = chunk()
        val stale = chunk()
        cache.publish(2, current.ready(), { true }) {}
        var generation = 7
        var text = "current"
        val producer = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.publish(2, stale.ready(), { generation == 7 }) { text = "stale" }
        }
        generation++
        producer.join()
        assertEquals("current", text)
        assertEquals(current, cache[2]?.file)
        assertEquals(current.name, cache[2]?.unit?.text)
        assertTrue(current.exists())
        assertFalse(stale.exists())
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
    }

    @Test fun delayedSkipCannotTrimOrStartPrefetchForAReplacementPlaylist() = runTest {
        val (lifetime, cache) = fixture()
        val replacement = chunk()
        cache.publish(0, replacement.ready(), { true }) {}
        var generation = 1
        val registrations = mutableListOf<Int>()
        fun resume(index: Int, request: Int) = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.onPlayer({ generation == request }) {
                cache.retainOnly(index)
                registrations += index
            }
        }

        val late = resume(4, generation)
        generation++
        val live = resume(0, generation)
        late.join()
        live.join()
        assertEquals(listOf(0), registrations)
        assertEquals(replacement, cache[0]?.file)
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
        assertFalse(replacement.exists())
    }

    @Test fun cancellationBeforePlayerAdoptionDiscardsTheUnpublishedFile() = runTest {
        val (lifetime, cache) = fixture()
        val pending = chunk()
        val producer = launch(start = CoroutineStart.UNDISPATCHED) {
            cache.publish(1, pending.ready(), { true }) { error("cancelled producer published") }
        }
        producer.cancel()
        producer.join()
        assertFalse(pending.exists())
        assertNull(cache[1])
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
    }

    @Test fun cancellationAfterAdoptionLeavesThePlayerFileUntilRelease() = runTest {
        val (lifetime, cache) = fixture()
        val accepted = chunk()
        val producer = launch(start = CoroutineStart.UNDISPATCHED) {
            val job = coroutineContext[kotlinx.coroutines.Job]!!
            cache.publish(1, accepted.ready(), { true }) { job.cancel() }
        }
        producer.join()
        assertTrue(producer.isCancelled)
        assertEquals(accepted, cache[1]?.file)
        assertTrue(accepted.exists())
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
        assertFalse(accepted.exists())
    }

    @Test fun transitionsFlushAndSkipKeepExactlyTheRequiredFiles() = runTest {
        val (lifetime, cache) = fixture()
        val files = List(5) { chunk() }
        files.forEachIndexed { i, file -> cache.publish(i, file.ready(), { true }) {} }
        cache.remove(0)
        cache.discardAfter(2)
        assertEquals(setOf(1, 2), cache.indices)
        cache.retainOnly(2)
        assertEquals(setOf(2), cache.indices)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(files[2]), files.filter { it.exists() })
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
        assertFalse(files.any { it.exists() })
    }

    @Test fun persistentVoiceCacheSurvivesReplacementAndFinalRelease() = runTest {
        val (lifetime, cache) = fixture()
        val persistent = temp.newFile("cached_chunk_voice_hash.mp3")
        val replacement = chunk()
        cache.publish(2, persistent.ready(), { true }) {}
        cache.publish(2, replacement.ready(), { true }) {}
        cache.publish(3, persistent.ready(), { true }) {}
        lifetime.release({}, { cache.finish() })
        testScheduler.advanceUntilIdle()
        assertTrue(persistent.exists())
        assertFalse(replacement.exists())
    }
}
