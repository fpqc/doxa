package io.github.fpqc.doxa

import android.content.Context
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class CloudUpgradeFixtureTest : CloudTextFixture() {
    private fun original(name: String) =
        requireNotNull(javaClass.getResource("/cloud-upgrade/$name.json")).readText()

    @Test fun frozenReadingState() {
        val current = Json.decodeFromString<SavedStream>(original("current"))
        val old = Json.decodeFromString<SavedStream>(original("legacy"))
        val event = LibraryEvent.read(old.pending.single().encodeToByteArray())
        assertEquals(current.journal.scope, event.scope)
        assertEquals(old.journal.scope, event.scope)
        assertEquals(event.id, current.fingerprints[event.item])
        assertTrue(current.journal.segments.isEmpty())
        assertEquals("revision", current.consumed["intent"])
        assertEquals(JsonPrimitive(9), old.position?.get("sequence"))
        assertEquals(JsonPrimitive("b".repeat(64)), Json.parseToJsonElement(current.profile!!).jsonObject["key"])
    }

    @Test fun upgradeKeepsOriginalUntilAValidatedWrite() {
        val file = android.util.AtomicFile(java.io.File(RuntimeEnvironment.getApplication().cacheDir, "checkpoint"))
        val old = Json.decodeFromString<SavedStream>(original("current"))
        val store = ReadingCheckpointFile(file, old.journal.scope, "b".repeat(64))
        file.baseFile.writeText(original("current"))
        assertEquals(old, store.read())
        assertEquals(original("current"), file.baseFile.readText())
        repeat(2) {
            store.write(store.read())
            file.startWrite().use { it.write(0) }
            assertEquals(old, store.read())
        }
        val wrong = ReadingCheckpointFile(file, old.journal.scope, "c".repeat(64))
        assertThrows(SetupFailure::class.java) { wrong.read() }
        for (value in listOf(original("legacy"), original("current").take(50))) {
            file.baseFile.writeText(value)
            assertThrows(SetupFailure::class.java) { store.read() }
            assertEquals(value, file.baseFile.readText())
        }
    }

    @Test fun pendingUploadRemainsBoundToItsReader() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
        val binding = original("binding")
        val queue = original("readerQueue")
        prefs.edit().putString("binding", binding).putString("readerQueue", queue).commit()
        val restored = RemoteLibrarySetup(context, this)
        assertNull(restored.restoreError)
        val work = restored.queue.snapshot().single()
        assertTrue(work.uncertain)
        assertEquals("018bcfe5-6800-4000-8000-000000000005", work.operationId)
        assertEquals(restored.state!!.profileKey, work.profileKey)
        for (invalid in listOf(queue.take(80), queue.replace("b".repeat(64), "c".repeat(64)))) {
            prefs.edit().putString("readerQueue", invalid).commit()
            assertNotNull(RemoteLibrarySetup(context, this).restoreError)
            assertEquals(invalid, prefs.getString("readerQueue", null))
        }
    }
}
