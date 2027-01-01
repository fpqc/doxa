package io.github.fpqc.doxa.epubreader

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import io.github.fpqc.doxa.loadBookReplacementPreferences
import io.github.fpqc.doxa.loadTtsReplacementPreferences
import io.github.fpqc.doxa.saveBookReplacementPreferences
import io.github.fpqc.doxa.saveTtsReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences

/** One book's searcher and both renderers must see the same published text rules. */
internal class EpubReplacementRules(private val context: Context, private val bookId: String) {
    private var saved = loadBookReplacementPreferences(context)
    private val published = mutableStateOf(saved)
    val text: State<ReaderBookReplacementPreferences> get() = published
    val signature by derivedStateOf(structuralEqualityPolicy()) { published.value.signatureForFile(bookId) }
    var speech by mutableStateOf(loadTtsReplacementPreferences(context))
        private set

    fun saveText(next: ReaderBookReplacementPreferences) {
        saveBookReplacementPreferences(context, next)
        saved = next
    }

    fun updateSpeech(next: ReaderTtsReplacementPreferences) {
        saveTtsReplacementPreferences(context, next)
        speech = next
    }

    // Saves are durable immediately. Repaginate once when the editor closes, including
    // when another sheet replaces it without invoking the drawer's own Close action.
    fun publish() { published.value = saved }

    @Composable
    fun Drawer(sheets: EpubReaderSheets, place: Place, title: String) {
        val request = sheets.request(EpubSheet.Replacements) ?: return
        key(request) {
            fun current() = sheets.request(EpubSheet.Replacements) === request
            DisposableEffect(request) { onDispose(::publish) }
            ReplacementsDrawer(
                place, bookId, title, saved, speech,
                { if (current()) saveText(it) },
                { if (current()) publish() },
                { if (current()) updateSpeech(it) },
                dismiss = request::dismiss,
            )
        }
    }
}
