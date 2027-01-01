package io.github.fpqc.doxa

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.github.fpqc.doxa.cloudlibrary.v3.BookGeneration
import io.github.fpqc.doxa.data.RecentFileItem
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryOriginalPickerTest {
    private class Picker : ActivityResultRegistry() {
        val launches = mutableListOf<Pair<Int, String>>()
        var missing = false

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: ActivityOptionsCompat?,
        ) {
            if (missing) throw ActivityNotFoundException()
            launches += requestCode to (input as String)
        }

        fun restored(): Picker {
            val state = Bundle()
            onSaveInstanceState(state)
            return Picker().apply { onRestoreInstanceState(state) }
        }
    }

    private val store = ViewModelStore()
    private fun owner(store: ViewModelStore = this.store) =
        ViewModelProvider.create(store, ViewModelProvider.NewInstanceFactory())[LibraryOriginalPicker::class]
    private val local = RecentFileItem("first", "content://source/first", FileType.EPUB, "first.epub", 1L)
    private val cloud = local.copy(bookId = "cloud", uriString = null)
    private val generation = BookGeneration(
        "00112233-4455-4677-8899-aabbccddeeff", "a".repeat(64), "00112233-4455-7677-8899-aabbccddeeff",
    )
    private val destination = Uri.parse("content://dest/export")
    private val writes = mutableListOf<Pair<LibraryOriginalPicker.Request, Uri>>()
    private fun bind(registry: Picker, current: LibraryOriginalPicker = owner()) =
        current.bind(registry, requireNotNull(current.pending), { source, uri -> writes += source to uri }) { throw it }

    @Test fun rotationPreservesLocalSourceAndExcludesSecondRequest() {
        val original = Picker()
        owner().start(local, null)
        val first = bind(original)
        val (code, name) = original.launches.single()
        assertEquals("first.epub", name)
        owner().start(cloud, generation)
        val rotated = original.restored()
        first.unregister()
        val second = bind(rotated)
        assertTrue(rotated.launches.isEmpty())
        rotated.dispatchResult(code, Activity.RESULT_OK, Intent().setData(destination))
        assertSame(local, writes.single().first.item)
        assertEquals(destination, writes.single().second)
        assertNull(owner().pending)
        second.unregister()
    }

    @Test fun cloudDestinationBeforeRebindOnlyMatchesOriginalGeneration() {
        val original = Picker()
        owner().start(cloud, generation)
        val first = bind(original)
        val rotated = original.restored()
        first.unregister()
        rotated.dispatchResult(original.launches.single().first, Activity.RESULT_OK, Intent().setData(destination))
        assertTrue(writes.isEmpty())
        val second = bind(rotated)
        assertTrue(rotated.launches.isEmpty())
        val (source, result) = writes.single()
        assertSame(cloud, source.item)
        assertEquals(destination, result)
        assertTrue(source.stillMatches(generation.copy()))
        assertFalse(source.stillMatches(null))
        assertFalse(source.stillMatches(generation.copy(generationId = "00112233-4455-7677-8899-aabbccddee00")))
        assertFalse(source.stillMatches(generation.copy(libraryId = "00112233-4455-4677-8899-aabbccddee00")))
        assertNull(owner().pending)
        second.unregister()
    }

    @Test fun resultAfterProcessDeathCannotWriteAnotherBook() {
        val original = Picker()
        owner().start(local, null)
        val first = bind(original)
        val fresh = owner(ViewModelStore())
        val restored = original.restored()
        first.unregister()
        assertNull(fresh.pending)
        fresh.start(cloud, generation)
        val next = bind(restored, fresh)
        restored.dispatchResult(original.launches.single().first, Activity.RESULT_OK, Intent().setData(destination))
        assertTrue(writes.isEmpty())
        assertSame(cloud, fresh.pending?.item)
        restored.dispatchResult(restored.launches.single().first, Activity.RESULT_CANCELED, null)
        assertNull(fresh.pending)
        assertTrue(writes.isEmpty())
        next.unregister()
    }

    @Test fun missingPickerAllowsRetry() {
        val picker = Picker().apply { missing = true }
        owner().start(local, null)
        val errors = mutableListOf<Exception>()
        owner().bind(picker, requireNotNull(owner().pending), { _, _ -> error("unexpected write") }) { errors += it }
            .unregister()
        assertTrue(errors.single() is ActivityNotFoundException)
        assertNull(owner().pending)
        owner().start(cloud, generation)
        assertSame(cloud, owner().pending?.item)
    }
}
