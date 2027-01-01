package io.github.fpqc.doxa

import android.content.ClipData
import android.content.ContentResolver
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import io.github.fpqc.doxa.shared.ExternalDocumentOpenMode
import io.github.fpqc.doxa.shared.ExternalDocumentRejectionReason
import io.github.fpqc.doxa.shared.ExternalDocumentSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ExternalDocumentIntentMapperTest {
    @Test
    fun `send multiple merges stream and clip uri carriers in stable order and deduplicates`() {
        val first = Uri.parse("content://books/first.pdf")
        val second = Uri.parse("content://books/second.epub")
        val third = Uri.parse("content://books/third.md")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("application/octet-stream")
            .addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            .putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(first, second),
            )
            .putExtra(Intent.EXTRA_TEXT, "this is not a document")
            .apply {
                clipData = ClipData.newRawUri("documents", second).apply {
                    addItem(ClipData.Item(third))
                }
            }

        val result = ExternalDocumentIntentMapper.map(intent)

        assertEquals(listOf(first.toString(), second.toString(), third.toString()), result?.uris)
        assertEquals(ExternalDocumentOpenMode.IMPORT_BATCH, result?.request?.openMode)
        assertEquals(ExternalDocumentSource.EXTRA_STREAM, result?.documents?.first()?.source)
        assertTrue(result?.request?.grantCapabilities?.read == true)
        assertTrue(result?.request?.grantCapabilities?.persistable == true)
        assertEquals(
            listOf(ExternalDocumentRejectionReason.DUPLICATE),
            result?.rejections?.map { it.reason },
        )
    }

    @Test
    fun `send text only does not become a document`() {
        val result = ExternalDocumentIntentMapper.map(
            Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "plain text shared by another app"),
        )

        assertTrue(result?.documents.isNullOrEmpty())
        assertNull(result?.request)
        assertTrue(result?.rejections.orEmpty().isEmpty())
    }

    @Test
    fun `view data remains a single open request`() {
        val uri = Uri.parse("content://books/chapter.xhtml")
        val result = ExternalDocumentIntentMapper.map(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/xhtml+xml"),
        )

        assertEquals(listOf(uri.toString()), result?.uris)
        assertEquals(ExternalDocumentOpenMode.OPEN_SINGLE, result?.request?.openMode)
        assertEquals(ExternalDocumentSource.DATA, result?.documents?.single()?.source)
    }

    @Test
    fun `unsupported stream is rejected through shared capabilities`() {
        val result = ExternalDocumentIntentMapper.map(
            Intent(Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://books/archive.zip")),
        )

        assertNull(result?.request)
        assertEquals(
            listOf(ExternalDocumentRejectionReason.UNSUPPORTED),
            result?.rejections?.map { it.reason },
        )
    }

    @Test
    fun `internal forward sets temporary state and recents from the selected destination`() {
        val context = RuntimeEnvironment.getApplication()
        val uri = Uri.parse("content://books/one.pdf")
        for (mode in ExternalDocumentOpenMode.entries) {
            val temporary = mode == ExternalDocumentOpenMode.OPEN_SINGLE
            val source = Intent(Intent.ACTION_VIEW, uri)
                .putExtra(EXTRA_TEMPORARY_EXTERNAL_OPEN, !temporary)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            val result = ExternalFileOpenRouteDecider.forwardIntent(context, source, "TEMPORARY", mode)
            val expected = if (temporary) TemporaryExternalFileActivity::class.java else MainActivity::class.java
            assertEquals(expected.name, result.component?.className)
            assertEquals(temporary, result.getBooleanExtra(EXTRA_TEMPORARY_EXTERNAL_OPEN, !temporary))
            assertEquals(temporary, result.flags and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS != 0)
            assertTrue(result.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(uri, result.data)
            assertEquals(!temporary, source.getBooleanExtra(EXTRA_TEMPORARY_EXTERNAL_OPEN, temporary))
        }
    }

    @Test
    fun `single data view routes without consulting the provider`() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getContentResolver(): ContentResolver = error("Routing must not query the provider")
        }
        val view = Intent(Intent.ACTION_VIEW, Uri.parse("content://books/opaque-id"))

        assertEquals(
            ExternalDocumentOpenMode.OPEN_SINGLE,
            ExternalFileOpenRouteDecider.openModeForIntent(view, context),
        )
    }

    @Test
    fun `additional streams and clips still make view and send batches`() {
        val first = Uri.parse("content://books/one.pdf")
        val second = Uri.parse("content://books/two.pdf")
        for (action in listOf(Intent.ACTION_VIEW, Intent.ACTION_SEND)) {
            val view = Intent(action).setDataAndType(first, "application/pdf")
            val stream = Intent(view).putExtra(Intent.EXTRA_STREAM, second)
            val clip = Intent(view).apply { clipData = ClipData.newRawUri("books", second) }

            assertEquals(ExternalDocumentOpenMode.IMPORT_BATCH, ExternalFileOpenRouteDecider.openModeForIntent(stream))
            assertEquals(ExternalDocumentOpenMode.IMPORT_BATCH, ExternalFileOpenRouteDecider.openModeForIntent(clip))
        }
    }

    @Test
    fun `route mode normalizes view and falls back to direct uri when metadata is unusable`() {
        val supportedView = Intent(Intent.ACTION_VIEW).setDataAndType(
            Uri.parse("content://books/book.pdf"),
            "application/pdf",
        )
        assertEquals(
            ExternalDocumentOpenMode.OPEN_SINGLE,
            ExternalFileOpenRouteDecider.openModeForIntent(supportedView),
        )

        val metadataFreeView = Intent(Intent.ACTION_VIEW).setDataAndType(
            Uri.parse("content://books/provider-id"),
            "application/octet-stream",
        )
        assertEquals(
            ExternalDocumentOpenMode.OPEN_SINGLE,
            ExternalFileOpenRouteDecider.openModeForIntent(metadataFreeView),
        )
    }

    @Test
    fun `route mode accepts data-less send stream and batches send multiple`() {
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://books/book.pdf"))
        assertEquals(
            ExternalDocumentOpenMode.OPEN_SINGLE,
            ExternalFileOpenRouteDecider.openModeForIntent(send),
        )

        val multiple = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("application/pdf")
            .putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    Uri.parse("content://books/one.pdf"),
                    Uri.parse("content://books/two.pdf"),
                ),
            )
        assertEquals(
            ExternalDocumentOpenMode.IMPORT_BATCH,
            ExternalFileOpenRouteDecider.openModeForIntent(multiple),
        )
        assertNull(
            ExternalFileOpenRouteDecider.openModeForIntent(
                Intent(Intent.ACTION_SEND)
                    .setType("application/zip")
                    .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://books/archive.zip")),
            )
        )
    }
}
