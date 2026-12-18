package io.github.fpqc.doxa.epubreader

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.AnnotationExportDocument
import io.github.fpqc.doxa.shared.FileType
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import io.github.fpqc.doxa.shared.AnnotationExportFormatter
import io.github.fpqc.doxa.shared.ui.SharedAnnotationExportFormatDialog
import io.github.fpqc.doxa.shared.ui.sharedAnnotationExportFormatOptions
import kotlinx.coroutines.launch

/** Keep the exact snapshot that was offered to the picker, even if the reader changes. */
internal class PendingAnnotationExport {
    private var contents: String? = null

    fun begin(
        document: AnnotationExportDocument,
        format: AnnotationExportFormat,
        error: (Int) -> Unit,
        launch: (String) -> Unit,
    ) {
        if (contents != null) return
        val text = AnnotationExportFormatter.render(document, format)
        if (text.isBlank()) {
            error(R.string.banner_no_annotations_to_export)
            return
        }
        contents = text
        try {
            launch(AnnotationExportFormatter.suggestedFileName(document.bookTitle, format))
        } catch (_: ActivityNotFoundException) {
            contents = null
            error(R.string.document_picker_unavailable)
        }
    }

    fun finish(uri: Uri?, save: (String, Uri) -> Unit) {
        val text = contents ?: return
        contents = null
        if (uri != null) save(text, uri)
    }
}

@Composable
internal fun EpubAnnotationExport(
    visible: Boolean,
    dismiss: () -> Unit,
    annotations: AnnotationSession,
    title: String,
    sourceType: () -> FileType,
    save: (String, Uri) -> Unit,
    error: (Int) -> Unit,
) {
    // The format dialog closes before Android returns a URI. Keep launchers registered.
    val pending = remember(annotations) { PendingAnnotationExport() }
    val scope = rememberCoroutineScope()
    val launchers = mutableMapOf<AnnotationExportFormat, (String) -> Unit>()
    for (format in AnnotationExportFormat.entries) {
        val launcher = rememberLauncherForActivityResult(remember { CreateDocument(format.mimeType) }) {
            pending.finish(it, save)
        }
        launchers[format] = { launcher.launch(it) }
    }
    if (!visible) return
    SharedAnnotationExportFormatDialog(
        title = stringResource(R.string.dialog_export_annotations_title),
        cancelLabel = stringResource(R.string.action_cancel),
        options = sharedAnnotationExportFormatOptions(
            markdownLabel = stringResource(R.string.export_annotations_markdown),
            markdownDescription = stringResource(R.string.export_annotations_markdown_description),
            textLabel = stringResource(R.string.export_annotations_text),
            textDescription = stringResource(R.string.export_annotations_text_description),
            jsonLabel = stringResource(R.string.export_annotations_json),
            jsonDescription = stringResource(R.string.export_annotations_json_description),
            csvLabel = stringResource(R.string.export_annotations_csv),
            csvDescription = stringResource(R.string.export_annotations_csv_description)
        ),
        onDismiss = dismiss,
        onExport = { format ->
            dismiss()
            scope.launch {
                val highlights = annotations.export()
                val document = AnnotationExportFormatter.fromEpubHighlights(title, sourceType(), highlights)
                pending.begin(document, format, error, launchers.getValue(format))
            }
        },
    )
}
