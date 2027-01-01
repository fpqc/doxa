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

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import io.github.fpqc.doxa.MediaNotificationBitmapLoader
import io.github.fpqc.doxa.paginatedreader.TtsChunk
import java.io.File
import kotlin.math.roundToInt

private val notificationWhitespace = Regex("\\s+")

/** One publication identity per chapter start, shared by direct and generated speech. */
internal class TtsBookMetadata(
    val bookId: String? = null,
    val bookTitle: String? = null,
    val chapterTitle: String? = null,
    val coverImageUri: String? = null,
    val chapterIndex: Int? = null,
    val totalChapters: Int? = null,
    val pageIndex: Int? = null,
) {
    constructor(args: Bundle) : this(
        bookId = args.getString(KEY_BOOK_ID),
        bookTitle = args.getString(KEY_BOOK_TITLE),
        chapterTitle = args.getString(KEY_CHAPTER_TITLE),
        coverImageUri = args.getString(KEY_COVER_IMAGE_URI),
        chapterIndex = args.getInt(KEY_CHAPTER_INDEX, -1).takeIf { it >= 0 },
        totalChapters = args.getInt(KEY_TOTAL_CHAPTERS, -1).takeIf { it > 0 },
        pageIndex = args.getInt(KEY_PAGE_INDEX, -1).takeIf { it >= 0 },
    )

    fun progress(textChunks: List<TtsChunk>, chunkIndex: Int): Int? {
        if (textChunks is StartingSpeech) return null
        if (textChunks.firstOrNull()?.sentenceId != null) {
            return (100.0 * (chunkIndex + 1).coerceIn(0, textChunks.size) / textChunks.size).roundToInt()
        }
        val chapter = chapterIndex ?: return null
        val chapterCount = totalChapters?.takeIf { it > 0 } ?: return null
        val safeChunkProgress = if (textChunks.isNotEmpty() && chunkIndex >= 0) {
            ((chunkIndex + 1).toDouble() / textChunks.size.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        return (((chapter.toDouble() + safeChunkProgress) / chapterCount.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
    }

    /** A direct utterance uses a metadata-only URI. Only generated audio gets a file and timing extras. */
    @UnstableApi
    fun mediaItem(
        appContext: Context,
        chunk: TtsChunk,
        index: Int,
        chunks: List<TtsChunk>,
        audioFile: File?,
    ): MediaItem {
        val artwork = coverImageUri?.toUri()
        MediaNotificationBitmapLoader.prewarm(appContext, artwork)
        val label = buildTtsNotificationContextLabel(
            chapterTitle = chunk.sectionTitle ?: chapterTitle,
            chapterIndex = chunk.sourceIndex ?: chapterIndex,
            totalChapters = totalChapters,
            bookProgressPercent = progress(chunks, index),
        )
        val title = if (audioFile == null) bookTitle else bookTitle ?: label
        val preview = chunk.text.replace(notificationWhitespace, " ").trim().take(180)
        val extras = Bundle().apply {
            putString("ttsText", chunk.text)
            putString("sourceCfi", chunk.sourceCfi)
            putInt("startOffset", chunk.startOffsetInSource)
            if (audioFile != null) {
                putString("bookId", bookId)
                putInt("pageIndex", pageIndex ?: -1)
                if (chunk.timedWords.isNotEmpty()) {
                    putDoubleArray(KEY_WORD_TIMESTAMPS, DoubleArray(chunk.timedWords.size) { chunk.timedWords[it].startTime })
                    putIntArray(KEY_WORD_OFFSETS, IntArray(chunk.timedWords.size) { chunk.timedWords[it].startOffset })
                }
            }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setArtist(label)
            .setSubtitle(preview)
            .setArtworkUri(artwork)
            .setExtras(extras)
        val item = MediaItem.Builder().setMediaId(index.toString())
        if (audioFile == null) {
            item.setUri("tts-local://chunk/$index")
        } else {
            item.setUri(Uri.fromFile(audioFile))
            metadata.setDescription(preview).setTrackNumber(index + 1).setTotalTrackCount(chunks.size)
            resolveWavFileDurationMs(audioFile)?.let { metadata.setDurationMs(it) }
        }
        return item.setMediaMetadata(metadata.build()).build()
    }
}
