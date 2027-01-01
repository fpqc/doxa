package io.github.fpqc.doxa

import android.content.Intent
import io.github.fpqc.doxa.shared.ExternalDocumentOpenMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalFileOpenRouteDeciderTest {
    @Test
    fun `temporary behavior routes only a single document to the temporary activity`() {
        assertEquals(
            TemporaryExternalFileActivity::class.java,
            ExternalFileOpenRouteDecider.targetActivityClass("TEMPORARY", ExternalDocumentOpenMode.OPEN_SINGLE)
        )
        assertEquals(
            MainActivity::class.java,
            ExternalFileOpenRouteDecider.targetActivityClass("TEMPORARY", ExternalDocumentOpenMode.IMPORT_BATCH)
        )
    }

    @Test
    fun `existing behaviors route to main activity`() {
        listOf(null, "ASK", "KEEP", "COPY", "DELETE", "temporary", "unknown").forEach { behavior ->
            for (mode in ExternalDocumentOpenMode.entries) {
                assertEquals(MainActivity::class.java, ExternalFileOpenRouteDecider.targetActivityClass(behavior, mode))
            }
        }
    }

    @Test
    fun `internal forward keeps uri grants but drops source task flags`() {
        val sourceFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
            Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS

        val forwardedFlags = ExternalFileOpenRouteDecider.flagsForInternalForward(sourceFlags)

        assertEquals(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
                Intent.FLAG_ACTIVITY_NEW_TASK,
            forwardedFlags
        )
    }

}
