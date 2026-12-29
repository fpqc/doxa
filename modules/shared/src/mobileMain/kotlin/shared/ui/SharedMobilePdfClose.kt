package io.github.fpqc.doxa.shared.ui

import io.github.fpqc.doxa.shared.pdf.SharedPdfReaderState
import io.github.fpqc.doxa.shared.pdf.SharedPdfRichTextController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal fun CoroutineScope.saveAndCloseSharedMobilePdfReader(
    richTextController: SharedPdfRichTextController,
    readerState: SharedPdfReaderState,
    currentRichTextJson: () -> String,
    onReaderStateChange: (SharedPdfReaderState) -> Unit,
    onClose: () -> Unit,
) {
    launch {
        richTextController.saveImmediate()
        onReaderStateChange(readerState.copy(richTextDocumentJson = currentRichTextJson()))
        onClose()
    }
}
