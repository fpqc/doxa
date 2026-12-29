package io.github.fpqc.doxa.shared.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState

/** Keep the callback, scope and writer together. A different target must never
 * receive the previous editor's draft, even during the disposal callback. */
@Composable
fun rememberReaderNoteAutosave(
    targetId: String,
    initialText: String,
    onSave: (String) -> Unit,
): SharedReaderNoteAutosave = key(targetId) {
    val scope = rememberCoroutineScope()
    val save by rememberUpdatedState(onSave)
    val writer = remember { SharedReaderNoteAutosave(scope, initialText) { save(it) } }
    DisposableEffect(writer) {
        onDispose { writer.flushPending() }
    }
    writer
}
