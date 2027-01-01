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

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.io.File
import kotlinx.coroutines.Job

/** Main looper only. The live Media3 timeline is the only source of playlist positions. */
internal class GeneratedSpeechPlaylist(
    private val player: Player,
    private val cache: GeneratedSpeechCache,
    private val current: (Int) -> Boolean,
    private val item: (Int, File) -> MediaItem?,
) {
    val currentIndex get() = player.currentMediaItem?.mediaId?.toIntOrNull() ?: player.currentMediaItemIndex

    fun position(index: Int): Int? = (0 until player.mediaItemCount).firstOrNull {
        player.getMediaItemAt(it).mediaId.toIntOrNull() == index
    }

    fun dropSuccessors() {
        val index = player.currentMediaItemIndex
        if (index >= 0 && index + 1 < player.mediaItemCount) player.removeMediaItems(index + 1, player.mediaItemCount)
    }

    fun discardAfter(index: Int) {
        cache.discardAfter(index)
        for (slot in player.mediaItemCount - 1 downTo 0) {
            if ((player.getMediaItemAt(slot).mediaId.toIntOrNull() ?: -1) > index) player.removeMediaItem(slot)
        }
    }

    fun insertReady(first: Int, generation: Int) {
        var index = first
        while (current(generation)) {
            val file = cache[index] ?: return
            val ids = buildList {
                for (slot in 0 until player.mediaItemCount) {
                    add(player.getMediaItemAt(slot).mediaId.toIntOrNull() ?: return)
                }
            }
            val slot = resolveContiguousTtsPlaylistInsertPosition(index, ids) ?: return
            player.addMediaItem(slot, item(index, file) ?: return)
            index++
        }
    }

    fun seek(index: Int, generation: Int): Boolean {
        if (!current(generation)) return false
        val slot = position(index) ?: return false
        player.seekTo(slot, 0L)
        return true
    }

    class Skip(val index: Int, val reusable: Boolean, val pending: Job?)

    private var waiting: Skip? = null

    fun skip(direction: Int, count: Int, fallback: Int, jobs: Map<Int, Job>): Skip? {
        val from = currentIndex.takeUnless { it == C.INDEX_UNSET } ?: fallback
        val index = resolveTtsChunkSkipTarget(from, count, direction) ?: return null
        val slot = resolveReusableTtsPlaylistIndex(position(index), direction)
        val job = jobs[index]
        val wait = shouldWaitForInFlightTtsSkip(direction, job != null, slot)
        return Skip(index, slot != null, job.takeIf { wait }).also { waiting = it.takeIf { wait } }
    }

    // A rules fence can retire a pending skip without replacing the playing generation.
    fun cancelWaiting(): Boolean {
        if (waiting == null) return false
        waiting = null
        return true
    }

    fun takeWaiting(skip: Skip, generation: Int): Boolean {
        if (waiting !== skip) return false
        waiting = null
        return current(generation)
    }

    class Transition(val index: Int, val previous: Int?, val missing: Int?)

    fun transition(media: MediaItem?, reason: Int, count: Int): Transition? {
        val slot = player.currentMediaItemIndex
        if (slot !in 0 until player.mediaItemCount || media != player.currentMediaItem) return null
        val index = media?.mediaId?.toIntOrNull() ?: return null
        val previous = if (slot > 0 && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            player.getMediaItemAt(slot - 1).mediaId.toIntOrNull()
        } else null
        val missing = if (previous != null && !shouldAdvanceToTtsPlaylistChunk(previous, index)) {
            resolveNextPlayableTtsChunkIndex(previous, count) ?: return null
        } else null
        return Transition(index, previous, missing)
    }
}
