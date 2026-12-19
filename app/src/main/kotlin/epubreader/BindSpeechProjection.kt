package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import io.github.fpqc.doxa.paginatedreader.BookPaginator
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences
import io.github.fpqc.doxa.tts.ReaderSpeechRequests
import io.github.fpqc.doxa.tts.SpeechDispatch
import io.github.fpqc.doxa.withTtsReplacements
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import timber.log.Timber

@Composable
internal fun BindSpeechProjection(
    book: String, paginator: BookPaginator?, speech: ReaderSpeechBook?,
    preferences: ReaderTtsReplacementPreferences
) {
    val dispatch = SpeechDispatch.session.value?.takeIf { it.book == book } ?: return
    val request = ReaderSpeechRequests.generation.collectAsState().value
    LaunchedEffect(dispatch, paginator, request) {
        if (paginator == null || speech == null) return@LaunchedEffect
        val changed = dispatch.needsRebind(speech.identity) || paginator.changesSpeech(dispatch.masks)
        val ticket = dispatch.begin(changed)
        if (!changed) {
            dispatch.finish(ticket, null)
            return@LaunchedEffect
        }
        val current = { ReaderSpeechRequests.valid(request) && SpeechDispatch.session.value === dispatch }
        try {
            snapshotFlow { paginator.isLoading }.first { !it }
            if (!current()) return@LaunchedEffect
            val units = speech.project(current)
            val updated = units?.let {
                withContext(Dispatchers.Default) { it.withTtsReplacements(preferences, book) }
            }
            if (current() && updated != null) {
                dispatch.finish(ticket, SpeechDispatch.Update(updated, preferences))
                return@LaunchedEffect
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Timber.w(error, "Could not refresh conditional speech")
        } finally {
            dispatch.abandon(ticket)
        }
    }
}
