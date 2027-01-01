package io.github.fpqc.doxa

import android.app.Application
import io.github.fpqc.doxa.shared.AndroidShareArtifactManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE, application = Application::class)
class ReaderFileExportsTest {
    @Test fun cancelledSaveCannotFinishAnotherWrite() = runTest {
        val state = MutableStateFlow(ReaderScreenState())
        val exports = ReaderFileExports(RuntimeEnvironment.getApplication(), this, state)
        val gate = CompletableDeferred<Unit>()
        val first = async(start = CoroutineStart.UNDISPATCHED) { exports.busy("first") { awaitCancellation() } }
        val second = async(start = CoroutineStart.UNDISPATCHED) { exports.busy("second") { gate.await() } }
        val latest = state.value.bannerDelivery
        first.cancel()
        first.join()
        assertTrue(first.isCancelled)
        assertTrue(state.value.isLoading)
        assertSame(latest, state.value.bannerDelivery)
        gate.complete(Unit)
        second.await()
        assertFalse(state.value.isLoading)
    }

    @Test fun failedOriginalPdfCannotLeaveAShareArtifact() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val root = File(context.cacheDir, AndroidShareArtifactManager.SHARE_ROOT_DIRECTORY)
        val before = root.listFiles().orEmpty().toSet()
        for (input in listOf(null, ByteArrayInputStream(byteArrayOf()))) {
            val failure = runCatching {
                AndroidShareArtifactManager.createSuspending(context, "test.pdf", write = { output ->
                    copyExportSource(input, output, pdf = true)
                })
            }.exceptionOrNull()
            assertTrue(failure.toString(), failure is IOException)
            assertEquals(before, root.listFiles().orEmpty().toSet())
        }
    }

    @Test fun originalCopyClosesOnlyInputAndAllowsEmptyText() {
        var closed = false
        val bytes = byteArrayOf(3, 0, -1, 42)
        val input = object : ByteArrayInputStream(bytes) {
            override fun close() { closed = true }
        }
        val output = object : ByteArrayOutputStream() {
            override fun close() { error("destination belongs to caller") }
        }
        copyExportSource(input, output, pdf = true)
        assertTrue(closed)
        assertArrayEquals(bytes, output.toByteArray())
        copyExportSource(ByteArrayInputStream(byteArrayOf()), output, pdf = false)
    }
}
