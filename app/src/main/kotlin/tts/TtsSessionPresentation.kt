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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import io.github.fpqc.doxa.MainActivity
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsMode
import io.github.fpqc.doxa.tts.TtsPlaybackManager.TtsState

private const val TTS_SESSION_ACTIVITY_REQUEST_CODE = 4207

/** The initial controller connection and subsequent updates use the same layout and return target. */
@UnstableApi
internal class TtsSessionPresentation(private val appContext: Context) {
    private var attached: MediaSession? = null
    private var invalidator: (() -> Unit)? = null

    // Media3's legacy bridge can index past the end of a custom transport list. Keep only
    // Doxa's state payload here. Skip and stop remain available as session commands.
    val buttonPreferences: List<CommandButton> = emptyList()

    fun attach(session: MediaSession) {
        attached = session
    }

    fun observeLocalPlayer(invalidate: () -> Unit) {
        invalidator = invalidate
        invalidate()
    }

    fun detach() {
        attached = null
        invalidator = null
    }

    fun update(state: TtsState, chunks: List<TtsChunk>, directState: Int?) {
        attached?.let { session ->
            session.setMediaButtonPreferences(buttonPreferences)
            session.setCustomLayout(layout(state, chunks, directState))
            session.setSessionActivity(sessionActivity(state))
        }
        invalidator?.invoke()
    }

    fun allowedCommands(controllerUid: Int) = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
            .add(ttsSessionCommand(START_TTS_COMMAND))
            .apply { if (controllerUid == android.os.Process.myUid()) add(ttsSessionCommand(READER_SYNC_TRANSPORT)) }
            .add(ttsSessionCommand(STOP_TTS_COMMAND))
            .add(ttsSessionCommand(CHANGE_LISTEN_VOICE_COMMAND))
            .add(ttsSessionCommand(CHANGE_DEVICE_VOICE_COMMAND))
            .add(ttsSessionCommand(CHANGE_SPEAKER_COMMAND))
            .add(ttsSessionCommand(CHANGE_TTS_MODE_COMMAND))
            .add(ttsSessionCommand(FLUSH_PREFETCH_COMMAND))
            .add(ttsSessionCommand(SLICE_CURRENT_AND_RELOAD_COMMAND))
            .add(ttsSessionCommand(SET_PLAYBACK_PARAMS_COMMAND))
            .add(ttsSessionCommand(SKIP_TO_PREVIOUS_TTS_CHUNK_COMMAND))
            .add(ttsSessionCommand(SKIP_TO_NEXT_TTS_CHUNK_COMMAND))
            .build()

    fun connect(
        session: MediaSession,
        controllerUid: Int,
        state: TtsState,
        chunks: List<TtsChunk>,
        directState: Int?,
    ): MediaSession.ConnectionResult =
        MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(allowedCommands(controllerUid))
            .setAvailablePlayerCommands(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS)
            .setMediaButtonPreferences(buttonPreferences)
            .setCustomLayout(layout(state, chunks, directState))
            .setSessionActivity(sessionActivity(state))
            .build()

    fun activityIntent(state: TtsState): Intent {
        val targetCfi = state.currentWordSourceCfi?.takeIf { it.isNotBlank() }
            ?: state.sourceCfi?.takeIf { it.isNotBlank() }
        val targetOffset = state.currentWordStartOffset.takeIf { it >= 0 }
            ?: state.startOffsetInSource.takeIf { it >= 0 }

        return Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!state.bookId.isNullOrBlank()) {
                action = ACTION_OPEN_TTS_SESSION
                putExtra(EXTRA_TTS_BOOK_ID, state.bookId)
                state.chapterIndex?.let { putExtra(EXTRA_TTS_CHAPTER_INDEX, it) }
                state.pageIndex?.let { putExtra(EXTRA_TTS_PAGE_INDEX, it) }
                targetCfi?.let { putExtra(EXTRA_TTS_SOURCE_CFI, it) }
                targetOffset?.let { putExtra(EXTRA_TTS_START_OFFSET, it) }
                state.playbackSource?.let { putExtra(EXTRA_TTS_PLAYBACK_SOURCE, it) }
                putExtra(
                    EXTRA_TTS_REQUEST_ID,
                    "tts:${state.bookId}:${targetCfi.orEmpty()}:${targetOffset ?: -1}:" +
                        "${state.chapterIndex ?: -1}:${state.pageIndex ?: -1}",
                )
            } else {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
        }
    }

    private fun sessionActivity(state: TtsState): PendingIntent =
        PendingIntent.getActivity(
            appContext,
            TTS_SESSION_ACTIVITY_REQUEST_CODE,
            activityIntent(state),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    @Suppress("Deprecation")
    fun layout(state: TtsState, textChunks: List<TtsChunk>, directState: Int?): List<CommandButton> {
        val transcriptRange = if (
            state.playbackSource == "AUDIOBOOK_TTS" && state.ttsMode == TtsMode.BASE.name
        ) resolveTtsTranscriptWindow(
            currentIndex = state.currentChunkIndex,
            chunkCount = textChunks.size
        ) else 0 to IntRange.EMPTY
        val bundle = Bundle().apply {
            putBoolean("isPlaying", state.isPlaying)
            putBoolean("isLoading", state.isLoading)
            putInt("playbackState", directState ?: state.playbackState)
            putString("errorMessage", state.errorMessage)
            putString("bookId", state.bookId)
            putString("bookTitle", state.bookTitle)
            putString("chapterTitle", state.chapterTitle)
            putInt("chapterIndex", state.chapterIndex ?: -1)
            putInt("totalChapters", state.totalChapters ?: -1)
            putInt("pageIndex", state.pageIndex ?: -1)
            putInt("currentChunkIndex", state.currentChunkIndex)
            putInt("totalChunks", state.totalChunks)
            putInt("bookProgressPercent", state.bookProgressPercent ?: -1)
            putString("speakerId", state.speakerId)
            putString("sourceCfi", state.sourceCfi)
            putInt("startOffset", state.startOffsetInSource)
            putBoolean("sessionEndedByStop", state.sessionEndedByStop)
            putString("currentWordSourceCfi", state.currentWordSourceCfi)
            putInt("currentWordStartOffset", state.currentWordStartOffset)
            putInt("currentWordEndOffset", state.currentWordEndOffset)
            putBoolean("sessionFinished", state.sessionFinished)
            putBoolean("bookStream", state.bookStream)
            if (state.bookStream) putString("streamText", state.currentText)
            putLong("completionCount", state.completionCount)
            state.completionRequest?.let { putLong("completionRequest", it) }
            putString("playbackSource", state.playbackSource)
            putString("ttsMode", state.ttsMode)
            putInt("transcriptStartIndex", transcriptRange.first)
            putStringArrayList(
                "transcriptChunks",
                ArrayList(transcriptRange.second.map { textChunks[it].text })
            )
        }
        val button = CommandButton.Builder()
            .setSessionCommand(SessionCommand("com.aryan.reader.tts.STATE_UPDATE", Bundle.EMPTY))
            .setDisplayName("TtsState")
            .setExtras(bundle)
            .build()
        return listOf(button)
    }
}
