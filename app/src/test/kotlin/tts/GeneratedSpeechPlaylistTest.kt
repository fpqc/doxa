package io.github.fpqc.doxa.tts

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.github.fpqc.doxa.paginatedreader.TimedWord
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.GeneratedSpeechPlan.Result.Ready
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = android.app.Application::class)
class GeneratedSpeechPlaylistTest {
    private fun audio(index: Int) = Ready(File("cached_chunk_$index"), TtsChunk("line", "cfi", index))

    private fun item(index: Int) = MediaItem.Builder().setMediaId(index.toString()).build()
    private val items = mutableListOf(item(0))
    private var reads = 0
    private var active = 0
    private var generation = 1
    private val player = Proxy.newProxyInstance(
        Player::class.java.classLoader, arrayOf(Player::class.java),
    ) { _, method, args ->
        when (method.name) {
            "getMediaItemCount" -> items.size
            "getMediaItemAt" -> {
                reads++
                items[args[0] as Int]
            }
            "getCurrentMediaItemIndex" -> active
            "getCurrentMediaItem" -> items[active]
            "addMediaItem" -> items.add(args[0] as Int, args[1] as MediaItem)
            "seekTo" -> {
                active = args[0] as Int
                assertEquals(0L, args[1])
            }
            "removeMediaItems" -> items.subList(args[0] as Int, args[1] as Int).clear()
            else -> error(method.name)
        }
    } as Player

    @Test fun pendingSuccessorPublishesItsOwnAlignedAudioAfterGapCloses() = runTest {
        val cache = GeneratedSpeechCache(TtsPlaybackLifetime(), StandardTestDispatcher(testScheduler))
        val successor = Ready(File("cached_chunk_2"), audio(2).unit.copy(
            timedWords = listOf(TimedWord("line", 0.75, 2)),
        ))
        val published = mutableListOf<Ready>()
        val playlist = GeneratedSpeechPlaylist(player, cache, { true }) { index, ready ->
            published.add(ready)
            item(index)
        }
        cache.publish(2, successor, { true }) { playlist.insertReady(2, generation) }
        assertTrue(published.isEmpty())
        cache.publish(1, audio(1), { true }) { playlist.insertReady(1, generation) }
        assertSame(successor, published.last())
        assertEquals(0.75, published.last().unit.timedWords.single().startTime, 0.0)
    }

    @Test fun latePredecessorPublishesContiguousTailOnceAndReverseSkipRebuilds() = runTest {
        val cache = GeneratedSpeechCache(TtsPlaybackLifetime(), StandardTestDispatcher(testScheduler))
        val list = GeneratedSpeechPlaylist(player, cache, { it == generation }) { index, _ -> item(index) }
        suspend fun ready(index: Int) = cache.publish(index, audio(index), { true }) {
            list.insertReady(index, 1)
        }
        ready(2)
        assertEquals(listOf("0"), items.map { it.mediaId })
        ready(1)
        ready(2)
        assertEquals(listOf("0","1","2"), items.map { it.mediaId })
        val forward = list.skip(1, 3, 0, emptyMap())!!
        assertEquals(1, forward.index)
        assertTrue(forward.reusable)
        assertTrue(list.seek(forward.index, 1))
        assertEquals(1, list.currentIndex)
        val reverse = list.skip(-1, 3, 1, emptyMap())!!
        assertEquals(0, reverse.index)
        assertFalse(reverse.reusable)
        list.dropSuccessors()
        assertEquals(listOf("0","1"), items.map { it.mediaId })
        generation++
        list.insertReady(2, 1)
        assertFalse(list.seek(0, 1))
        assertEquals(1, active)
        assertEquals(2, items.size)
    }

    @Test fun appendInspectsEachExistingSlotOnceAndNeverGuessesPastAnUnknownId() = runTest {
        val cache = GeneratedSpeechCache(TtsPlaybackLifetime(), StandardTestDispatcher(testScheduler))
        val list = GeneratedSpeechPlaylist(player, cache, { it == generation }) { index, _ -> item(index) }
        for (id in 1 until 512) items.add(item(id))
        cache.publish(512, audio(512), { true }) { list.insertReady(512, generation) }
        assertEquals(512, reads)
        assertEquals("512", items.last().mediaId)
        items[300] = MediaItem.Builder().setMediaId("unknown").build()
        cache.publish(513, audio(513), { true }) { list.insertReady(513, generation) }
        assertEquals(513, items.size)
    }

    @Test fun pendingSkipCanRetryOnceButNeverAfterFenceOrReplacement() = runTest {
        val cache = GeneratedSpeechCache(TtsPlaybackLifetime(), StandardTestDispatcher(testScheduler))
        val list = GeneratedSpeechPlaylist(player, cache, { it == generation }) { index, _ -> item(index) }
        fun pending() = list.skip(1, 3, 0, mapOf(1 to CompletableDeferred<Unit>()))!!
        val stale = pending()
        val next = pending()
        assertFalse(list.takeWaiting(stale, 1))
        assertTrue(list.takeWaiting(next, 1))
        assertFalse(list.takeWaiting(next, 1))
        val fenced = pending()
        list.cancelWaiting()
        assertFalse(list.takeWaiting(fenced, 1))
        val replaced = pending()
        generation++
        assertFalse(list.takeWaiting(replaced, 1))
    }

    @Test fun autoGapRecoversMissingIndexWhileDeliberateSeekIsAccepted() {
        val cache = GeneratedSpeechCache(TtsPlaybackLifetime())
        val list = GeneratedSpeechPlaylist(player, cache, { it == generation }) { index, _ -> item(index) }
        items.add(item(2))
        active = 1
        assertEquals(1, list.transition(items[1], Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, 3)?.missing)
        assertNull(list.transition(items[1], Player.MEDIA_ITEM_TRANSITION_REASON_SEEK, 3)?.missing)
        assertNull(list.transition(null, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, 3))
        assertNull(list.transition(item(1), Player.MEDIA_ITEM_TRANSITION_REASON_AUTO, 3))
    }
}
