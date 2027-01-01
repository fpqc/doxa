package io.github.fpqc.doxa.audiobook

import android.os.Handler
import io.github.fpqc.doxa.PlaybackHandoff
import io.github.fpqc.doxa.PlaybackHost
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

internal const val EXTRA_AUDIOBOOK_CHAPTER_STARTS = "audiobook_chapter_starts_ms"

internal fun AudiobookPlaybackRequest.chapterStarts(): LongArray =
    chapters.asSequence().map { it.startMs }
        .filter { it >= 0 && (durationMs <= 0 || it < durationMs) }
        .distinct().sorted().toList().toLongArray()

/** A prologue before the first named chapter returns -1, just as in Listen. */
internal fun LongArray.chapterIndex(positionMs: Long): Int {
    val found = binarySearch(positionMs)
    return if (found >= 0) found else -found - 2
}

/**
 * ExoPlayer's playlist represents files. The system's skip actions represent chapters.
 * Keep the playlist intact for continuous decoding and indexed seeks from Listen.
 */
@OptIn(UnstableApi::class)
internal class AudiobookSessionPlayer(delegate: Player) : ForwardingSimpleBasePlayer(delegate) {
    private val handler = Handler(delegate.applicationLooper)
    private val boundary = Runnable { invalidateState() }

    private fun partStart(index: Int): Long =
        player.getMediaItemAt(index).mediaMetadata.extras?.getLong(EXTRA_AUDIOBOOK_PART_START_MS) ?: 0L

    private fun chapterStarts(): LongArray? {
        if (player.mediaItemCount == 0) return null
        return player.getMediaItemAt(0).mediaMetadata.extras
            ?.getLongArray(EXTRA_AUDIOBOOK_CHAPTER_STARTS)?.takeIf { it.isNotEmpty() }
    }

    private fun bookPosition() = partStart(player.currentMediaItemIndex) + player.currentPosition

    override fun getState(): State {
        val state = super.getState()
        handler.removeCallbacks(boundary)
        val starts = chapterStarts() ?: return state
        val position = bookPosition()
        val current = starts.chapterIndex(position)
        val next = starts.getOrNull(current + 1)
        // Advancing within one M4B fires no media-item transition. Recompute at
        // the boundary, rescheduling on speed changes, buffering or manual seeks.
        if (player.isPlaying && next != null) {
            val delay = ((next - position) / player.playbackParameters.speed.toDouble()).toLong()
            handler.postDelayed(boundary, delay.coerceAtLeast(1L))
        }
        val commands = state.availableCommands.buildUpon().removeAll(
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
        )
        if (current > 0) commands.addAll(Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        if (next != null) commands.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        return state.buildUpon().setAvailableCommands(commands.build()).build()
    }

    // A MediaController command can reach the player after another host's Play.
    override fun handlePrepare(): ListenableFuture<*> =
        if (PlaybackHandoff.canPublish(PlaybackHost.LISTEN)) super.handlePrepare()
        else Futures.immediateVoidFuture()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> =
        if (!playWhenReady || PlaybackHandoff.canPublish(PlaybackHost.LISTEN)) super.handleSetPlayWhenReady(playWhenReady)
        else Futures.immediateVoidFuture()

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val direction = when (seekCommand) {
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> -1
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> 1
            else -> return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        }
        val starts = chapterStarts() ?: return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
        val target = starts.getOrNull(starts.chapterIndex(bookPosition()) + direction)
            ?: return Futures.immediateVoidFuture()
        val index = (player.mediaItemCount - 1 downTo 0).firstOrNull { partStart(it) <= target } ?: 0
        player.seekTo(index, (target - partStart(index)).coerceAtLeast(0L))
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        handler.removeCallbacks(boundary)
        return super.handleRelease()
    }
}
