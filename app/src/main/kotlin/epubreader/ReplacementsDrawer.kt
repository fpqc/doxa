package io.github.fpqc.doxa.epubreader

import androidx.compose.runtime.*
import io.github.fpqc.doxa.BookWordReplacementsSheet
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.TtsWordReplacementsSheet
import io.github.fpqc.doxa.shared.ReaderBookReplacementPreferences
import io.github.fpqc.doxa.shared.ReaderTtsReplacementPreferences

private enum class RulesTab(val label: Int) {
    Speech(R.string.action_read_aloud), Text(R.string.replacement_text)
}

@Composable
internal fun ReplacementsDrawer(
    place: Place,
    bookId: String,
    title: String?,
    text: ReaderBookReplacementPreferences,
    speech: ReaderTtsReplacementPreferences,
    saveText: (ReaderBookReplacementPreferences) -> Unit,
    applyText: (ReaderBookReplacementPreferences) -> Unit,
    updateSpeech: (ReaderTtsReplacementPreferences) -> Unit,
    fromSettings: Boolean = false,
    speechFirst: Boolean = true,
    dismiss: () -> Unit,
) {
    // Persist each Save immediately, but publish only the final list to the renderer.
    var draft by remember(bookId) { mutableStateOf(text) }
    val updateText: (ReaderBookReplacementPreferences) -> Unit = {
        draft = it
        saveText(it)
    }
    val close = {
        if (draft != text) applyText(draft)
        dismiss()
    }
    // Global scope must be chosen explicitly on each visit.
    var global by remember(bookId) { mutableStateOf<RulesTab?>(null) }
    ReaderToolDrawer(
        place, R.string.reader_replacements, "Replacements", "epub_replacement_tab",
        RulesTab.entries, { it.label }, R.string.replacement_local, { R.string.replacement_global },
        local = { global != it },
        changeLocal = { tab, local -> global = if (local) null else tab },
        dismiss = close,
        initialTab = if (!fromSettings) null else if (speechFirst) RulesTab.Speech else RulesTab.Text,
        globalOnly = bookId.isBlank(),
    ) { tab ->
        DisposableEffect(tab) { onDispose { global = null } }
        val local = bookId.isNotBlank() && global != tab
        key(bookId, local) {
            when (tab) {
                RulesTab.Text -> BookWordReplacementsSheet(true, bookId, title, draft, updateText, close, local)
                RulesTab.Speech -> TtsWordReplacementsSheet(true, bookId, title, speech, updateSpeech, close, local)
            }
        }
    }
}
