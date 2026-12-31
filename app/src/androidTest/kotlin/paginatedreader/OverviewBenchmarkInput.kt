package io.github.fpqc.doxa.paginatedreader

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Optional input for the queued, external overview benchmark. Flashing a signed APK
 * over an older one must preserve its library. Supply a temporary EPUB from Debug's
 * shared_files cache instead, with the same scoped read grant as Android's picker.
 * The caller verifies both APKs and the fixture, removes the input after the reader
 * closes and takes measurements only after this instrumentation process exits.
 */
class OverviewBenchmarkInput {
    @Test fun openTemporaryEpubInLibre() {
        val name = InstrumentationRegistry.getArguments().getString("overviewFixture")
        assumeTrue(name != null)
        require(name != null && Regex("overview-[a-f0-9]{32}\\.epub").matches(name))
        // Only the two reader packages may receive this temporary file grant.
        val reader = when (InstrumentationRegistry.getArguments().getString("overviewTarget")) {
            null, "libre" -> "io.github.fpqc.doxa.libre"
            "fast" -> "io.github.fpqc.doxa.fast"
            else -> error("Expected overviewTarget to be libre or fast")
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName in setOf("io.github.fpqc.doxa.debug", "io.github.fpqc.doxa.libre.debug"))
        val input = File(context.cacheDir, "shared_files/$name")
        check(input.isFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", input)
        // ActivityScenario closes by foregrounding a test activity. Use a plain activity
        // so the selected reader stays in front after the sender has finished.
        val test = InstrumentationRegistry.getInstrumentation()
        val sender = test.startActivitySync(
            Intent(context, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            // Match this temporary input to the signed reader’s DoxaPagination log on the same clock.
            android.util.Log.i("DoxaFixture", "launch $name")
            sender.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setClassName(reader, "io.github.fpqc.doxa.MainActivity")
                setDataAndType(uri, "application/epub+zip")
                putExtra(io.github.fpqc.doxa.EXTRA_TEMPORARY_EXTERNAL_OPEN, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            })
            // The runner stops Debug (including its provider) at exit. Allow the
            // recipient to finish opening the file before the provider goes away.
            Thread.sleep(10_000)
        } finally {
            test.runOnMainSync { sender.finish() }
        }
    }
}
