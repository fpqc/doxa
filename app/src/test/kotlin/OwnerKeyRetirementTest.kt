package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class OwnerKeyRetirementTest : CloudTextFixture() {
    private val target = SftpDestination("books.example", 22, "reader", "/books", "SHA256:" + "B".repeat(43))
    private val imported = CloudKey(target.adminBinding(), UUID.randomUUID().toString(), Mode.SHELL, "fixture", "fixture")
    private val generated = imported.copy(generatedHere = true)
    private val promoted = imported.copy(requestedBy = UUID.randomUUID().toString())

    @Test fun removeOnlyDoxaGeneratedOwnerLinesBeforeLocalDeletion() = runTest {
        for (key in listOf(generated, promoted, imported, null)) {
            val steps = mutableListOf<String>()
            retireOwnerEntry(key, { key }, false, {
                assertEquals(key, it)
                steps.add("server")
            }) { steps.add("phone") }
            assertEquals(if (key == generated || key == promoted) listOf("server", "phone") else listOf("phone"), steps)
        }
        assertFalse(generated.copy(purpose = Mode.SFTP).ownsServerEntry)
        assertFalse(generated.copy(purpose = Mode.RESTRICTED).ownsServerEntry)
    }

    @Test fun retainKeyAfterDisconnectOrReplacement() = runTest {
        var live = generated
        val lost = runCatching {
            retireOwnerEntry(generated, { live }, false, { throw IOException("lost reply") }) { fail() }
        }.exceptionOrNull()
        assertTrue(lost is IOException)
        val replaced = runCatching {
            retireOwnerEntry(generated, { live }, false, { live = imported }) { fail() }
        }.exceptionOrNull()
        assertTrue(replaced is SetupFailure)
        val stale = runCatching {
            retireOwnerEntry(generated, { live }, false, { fail() }) { fail() }
        }.exceptionOrNull()
        assertTrue(stale is SetupFailure)
    }

    @Test fun aManuallyConfirmedAbsentLineAllowsLocalCompletion() = runTest {
        var cleared = false
        retireOwnerEntry(generated, { generated }, true, { fail() }) { cleared = true }
        assertTrue(cleared)
    }
}
