package io.github.fpqc.doxa

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.graphics.Color
import io.github.fpqc.doxa.pdf.PageTextLayout
import io.github.fpqc.doxa.pdf.PdfHighlightColor
import io.github.fpqc.doxa.pdf.PdfUserHighlight
import io.github.fpqc.doxa.pdf.PdfiumAnnotationExporter
import io.github.fpqc.doxa.pdf.data.PdfAnnotation
import io.github.fpqc.doxa.pdf.data.PdfTextBox
import io.github.fpqc.doxa.pdf.data.VirtualPage
import io.github.fpqc.doxa.shared.AndroidShareArtifactManager
import io.github.fpqc.doxa.shared.AnnotationExportDocument
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import io.github.fpqc.doxa.shared.AnnotationExportFormatter
import io.github.fpqc.doxa.shared.SharedFileCapabilities
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Freeze the editor's collections before a background save or share. */
internal class PdfExportEdits(
    ink: Map<Int, List<PdfAnnotation>>, layouts: List<PageTextLayout>?, boxes: List<PdfTextBox>?,
    highlights: List<PdfUserHighlight>?, colors: Map<PdfHighlightColor, Color>, pages: List<VirtualPage>?,
) {
    private val ink = ink.mapValues { it.value.toList() }
    private val layouts = layouts?.toList()
    private val boxes = boxes?.toList()
    private val highlights = highlights?.toList()
    private val colors = colors.toMap()
    private val pages = pages?.toList()

    suspend fun write(context: Context, source: Uri, output: OutputStream) {
        PdfiumAnnotationExporter.exportAnnotatedPdf(
            context, source, output, pages, ink, layouts, boxes, highlights, colors,
        )
    }
}

internal fun copyExportSource(source: InputStream?, output: OutputStream, pdf: Boolean) {
    val bytes = source?.use { it.copyTo(output) } ?: throw IOException("Could not open the source file.")
    if (pdf && bytes == 0L) throw IOException("The source PDF is empty.")
}

/** Saves survive screen recreation. Shares belong to the caller's activity scope. */
internal class ReaderFileExports(
    private val context: Context,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<ReaderScreenState>,
) {
    val annotations = LibraryAnnotationExports()
    private var saving = 0

    private fun banner(message: String, error: Boolean = false) {
        val delivery = BannerDelivery(message, error)
        state.update { it.copy(bannerDelivery = delivery) }
    }

    private fun failed(message: Int, failure: Exception) {
        if (failure is CancellationException) throw failure
        Timber.e(failure, "Document export failed")
        banner(context.getString(message, failure.localizedMessage ?: failure.message.orEmpty()), true)
    }

    // Count independent writes on the main thread. Finishing one must not dismiss another.
    suspend fun <T> busy(message: String, block: suspend () -> T): T {
        val progress = BannerDelivery(message)
        saving++
        state.update { it.copy(isLoading = true, bannerDelivery = progress) }
        try {
            return block()
        } finally {
            if (--saving == 0) state.update { it.copy(isLoading = false) }
        }
    }

    private fun save(progress: Int, success: Int, error: Int, write: suspend () -> Unit) {
        scope.launch {
            busy(context.getString(progress)) {
                try {
                    withContext(Dispatchers.IO) { write() }
                    banner(context.getString(success))
                } catch (failure: Exception) {
                    failed(error, failure)
                }
            }
        }
    }

    fun savePdf(source: Uri, destination: Uri, edits: PdfExportEdits? = null) {
        save(
            if (edits == null) R.string.banner_saving_original_pdf else R.string.banner_saving_pdf,
            if (edits == null) R.string.banner_original_pdf_saved else R.string.banner_pdf_saved,
            R.string.error_saving_pdf,
        ) {
            PdfiumAnnotationExporter.openNewCopy(context, source, destination).use { output ->
                writeDocument(source, output, true, edits)
            }
        }
    }

    fun saveOriginal(source: Uri, destination: Uri) {
        save(R.string.banner_saving_original_file, R.string.banner_original_file_saved, R.string.error_saving_file) {
            exportOriginal(context.contentResolver, source, destination)
        }
    }

    fun prepareAnnotations(format: AnnotationExportFormat, read: suspend () -> AnnotationExportDocument) {
        scope.launch {
            annotations.prepare {
                busy(context.getString(R.string.banner_exporting_annotations)) {
                    try {
                        val snapshot = withContext(Dispatchers.IO) {
                            val document = read()
                            val text = AnnotationExportFormatter.render(document, format)
                            if (text.isBlank()) null else LibraryAnnotationExports.Snapshot(
                                format, AnnotationExportFormatter.suggestedFileName(document.bookTitle, format), text,
                            )
                        }
                        if (snapshot == null) banner(context.getString(R.string.banner_no_annotations_to_export), true)
                        snapshot
                    } catch (failure: Exception) {
                        failed(R.string.error_exporting_annotations, failure)
                        null
                    }
                }
            }
        }
    }

    fun saveAnnotations(contents: String, destination: Uri) {
        if (contents.isBlank()) return banner(context.getString(R.string.banner_no_annotations_to_export), true)
        save(R.string.banner_exporting_annotations, R.string.banner_annotations_exported, R.string.error_exporting_annotations) {
            context.contentResolver.openOutputStream(destination)?.use { it.write(contents.toByteArray(Charsets.UTF_8)) }
                ?: throw IOException("Could not open destination file.")
        }
    }

    private suspend fun writeDocument(source: Uri, output: OutputStream, pdf: Boolean, edits: PdfExportEdits?) {
        if (edits != null) edits.write(context, source, output)
        else copyExportSource(context.contentResolver.openInputStream(source), output, pdf)
    }

    suspend fun share(
        activity: Context, source: Uri, filename: String, type: FileType, title: Int, edits: PdfExportEdits? = null,
    ) {
        try {
            val chooser = withContext(Dispatchers.IO) {
                val artifact = AndroidShareArtifactManager.createSuspending(context, filename, write = { output ->
                    writeDocument(source, output, type == FileType.PDF, edits)
                })
                val intent = AndroidShareArtifactManager.buildShareIntent(
                    artifact, SharedFileCapabilities.mimeTypeFor(type) ?: "application/octet-stream",
                    subject = context.getString(R.string.share_subject, artifact.fileName),
                )
                Intent.createChooser(intent, context.getString(title))
            }
            if (activity !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            withContext(Dispatchers.Main) { activity.startActivity(chooser) }
        } catch (failure: Exception) {
            failed(R.string.error_share_failed, failure)
        }
    }
}
