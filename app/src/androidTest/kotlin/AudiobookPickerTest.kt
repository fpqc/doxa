package io.github.fpqc.doxa

import android.content.ClipDescription
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudiobookPickerTest {
    @Test
    fun mp4ProviderTypesPassTheActualDocumentIntentForBothPickers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (listen in listOf(true, false)) {
            for (strict in listOf(true, false)) {
                val intent = OpenMultipleDocuments().createIntent(context, libraryImportMimeTypes(strict, listen))
                assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                val filters = requireNotNull(intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
                for (type in listOf("audio/mp4", "video/mp4", "application/mp4", "application/octet-stream", "video/x-unknown")) {
                    val accepted = filters.any { ClipDescription.compareMimeTypes(type, it) }
                    assertEquals(type, !strict || type != "video/x-unknown", accepted)
                }
                assertTrue(intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
            }
        }
    }
}
