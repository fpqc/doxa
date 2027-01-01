package io.github.fpqc.doxa

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import io.github.fpqc.doxa.shared.AnnotationExportFormat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LibraryAnnotationExportsTest {
    private val owner = LibraryAnnotationExports()
    private val destination = Uri.parse("content://test/target")
    private val writes = mutableListOf<Pair<String, Uri>>()

    private class Picker : ActivityResultRegistry() {
        val launches = mutableListOf<Pair<Int, Intent>>()
        var unavailable = false

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (unavailable) throw ActivityNotFoundException()
            launches += requestCode to contract.createIntent(RuntimeEnvironment.getApplication(), input)
        }

        fun restored(): Picker {
            val state = Bundle()
            onSaveInstanceState(state)
            return Picker().apply { onRestoreInstanceState(state) }
        }
    }

    private fun bind(registry: Picker, current: LibraryAnnotationExports = owner) =
        registerAnnotationPicker(registry, current, requireNotNull(current.pending),
            { text, uri -> writes += text to uri }, { throw it })

    private fun snapshot(text: String, format: AnnotationExportFormat = AnnotationExportFormat.TEXT) =
        LibraryAnnotationExports.Request(format, "Book-annotations.${format.extension}", text)

    @Test fun rotationKeepsEveryFormatAndConsumesTheReturnedDestinationOnce() = runBlocking {
        for (format in AnnotationExportFormat.entries) {
            val old = Picker()
            val request = snapshot(format.name, format)
            owner.prepare { request }
            val first = bind(old)
            val (code, intent) = old.launches.single()
            assertEquals(format.mimeType, intent.type)
            assertEquals(request.fileName, intent.getStringExtra(Intent.EXTRA_TITLE))
            val restored = old.restored()
            first.unregister()
            val second = bind(restored)
            assertTrue(restored.launches.isEmpty())
            repeat(2) { restored.dispatchResult(code, Activity.RESULT_OK, Intent().setData(destination)) }
            assertNull(owner.pending)
            assertEquals(listOf(format.name to destination), writes)
            writes.clear()
            second.unregister()
        }
    }

    @Test fun preparationAndPickerEachExcludeASecondRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val request = snapshot("first")
        val job = launch { owner.prepare { started.complete(Unit); release.await(); request } }
        started.await()
        owner.prepare { error("duplicate preparation") }
        release.complete(Unit)
        job.join()
        assertSame(request, owner.pending)
        val picker = Picker()
        val launcher = bind(picker)
        owner.prepare { error("duplicate picker") }
        picker.dispatchResult(picker.launches.single().first, Activity.RESULT_CANCELED, null)
        launcher.unregister()
        assertNull(owner.pending)
        assertTrue(writes.isEmpty())
    }

    @Test fun staleResultAfterProcessLossCannotWriteNewContents() = runBlocking {
        val original = Picker()
        owner.prepare { snapshot("old") }
        val first = bind(original)
        val oldCode = original.launches.single().first
        val restored = original.restored()
        first.unregister()
        val fresh = LibraryAnnotationExports()
        assertNull(fresh.pending)
        val request = snapshot("new")
        fresh.prepare { request }
        val second = bind(restored, fresh)
        restored.dispatchResult(oldCode, Activity.RESULT_OK, Intent().setData(destination))
        assertTrue(writes.isEmpty())
        assertSame(request, fresh.pending)
        val newTarget = Uri.parse("content://test/new")
        restored.dispatchResult(restored.launches.single().first, Activity.RESULT_OK, Intent().setData(newTarget))
        assertEquals(listOf("new" to newTarget), writes)
        second.unregister()
    }

    @Test fun unavailablePickerAndEmptyPreparationPermitRetry() = runBlocking {
        owner.prepare { null }
        val failed = snapshot("unavailable")
        owner.prepare { failed }
        val failures = mutableListOf<Exception>()
        val missing = Picker().apply { unavailable = true }
        registerAnnotationPicker(missing, owner, failed, { _, _ -> error("unexpected write") }, { failures.add(it) })
            .unregister()
        assertTrue(failures.single() is ActivityNotFoundException)
        assertNull(owner.pending)
        val next = snapshot("retry")
        owner.prepare { next }
        assertSame(next, owner.pending)
    }
}
