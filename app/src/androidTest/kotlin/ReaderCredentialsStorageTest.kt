package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.ReaderDevice
import java.security.KeyStore
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ReaderCredentialsStorageTest {
    private fun id() = UUID.randomUUID().toString()

    @Test fun requestSurvivesReopenAndForgetOnlyTouchesTheConfirmedReaderAlias() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = "reader-credential-test-" + id()
        val prefs = app.getSharedPreferences(fixture, Context.MODE_PRIVATE)
        val context = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                check(name == "cloud_owner_v4")
                return prefs
            }
        }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val created = mutableSetOf<String>()
        try {
            check(prefs.edit().putString("owner", "unrelated").commit())
            val first = try {
                ReaderCredentials(context).create("Reader")
            } catch (failure: SetupFailure) {
                assertEquals(cloudText(R.string.cl_setup_hardware_required), failure.reason)
                val id = requireNotNull(prefs.getString("reader.creating", null))
                assertFalse(keys.containsAlias("doxa.reader.v4.$id"))
                assertNull(ReaderCredentials(context).read())
                assertEquals("unrelated", prefs.getString("owner", null))
                assertSoftwareEnrollmentStore(keys)
                return
            }
            created.add(first.alias)
            assertNull(keys.getKey(first.alias, null).encoded)
            val reader = ReaderCredentials(context)
            assertEquals(first, reader.read())
            assertThrows(SetupFailure::class.java) { reader.create("Replacement") }
            val approval = ReaderDevice(
                Binding("fixture.invalid", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id()),
                id(), "1-2", id(), "guest", first.request.publicData
            )
            val bound = reader.accept(first, approval)
            assertFalse(bound.verified)
            assertEquals(approval, reader.enrollment(bound).device)
            val protection = reader.security(approval.linkIdentity())
            assertTrue(protection in setOf("Hardware-backed", "StrongBox"))
            assertThrows(IllegalStateException::class.java) {
                reader.security(approval.copy(grantId = id()).linkIdentity())
            }
            var verified = reader.markVerified(bound)
            assertTrue(verified.verified)
            assertEquals(verified, reader.markVerified(bound))
            assertEquals(verified, ReaderCredentials(context).read())

            // Reopening after a permission change keeps the same grant and non-exportable key.
            val original = verified
            for ((index, role) in listOf("friend", "manager", "guest", "manager").withIndex()) {
                val live = approval.copy(role = role, accessRevision = index + 2L)
                verified = reader.refreshAccess(verified, live)
                val reopened = ReaderCredentials(context)
                assertEquals(verified, reopened.read())
                assertEquals(first.alias, verified.alias)
                assertEquals(live, reopened.enrollment(verified).device)
                assertEquals(protection, reopened.security(live.linkIdentity()))
                assertTrue(verified.verified)
                assertNull(keys.getKey(verified.alias, null).encoded)
                assertThrows(SetupFailure::class.java) { reopened.enrollment(original) }
                assertThrows(SetupFailure::class.java) { reopened.refreshAccess(verified, approval) }
                assertThrows(SetupFailure::class.java) {
                    reopened.refreshAccess(verified, live.copy(grantId = id(), accessRevision = live.accessRevision + 1))
                }
                assertThrows(IllegalArgumentException::class.java) {
                    reopened.enrollment(verified).links().requestAdministrator(first.request.publicData)
                }
                assertEquals(verified, reopened.read())
            }

            // A damaged alias ID must not sign or delete a different Android key.
            val wrong = verified.copy(keyId = id())
            generateEnrollmentKey(keys, wrong.alias)
            created.add(wrong.alias)
            check(prefs.edit().putString("reader", Json.encodeToString(wrong)).commit())
            assertThrows(SetupFailure::class.java) { reader.enrollment(wrong) }
            assertThrows(IllegalStateException::class.java) { reader.security(approval.linkIdentity()) }
            assertThrows(SetupFailure::class.java) { reader.forget() }
            assertTrue(keys.containsAlias(wrong.alias))
            check(prefs.edit().putString("reader", Json.encodeToString(verified)).commit())
            reader.forget()
            assertFalse(keys.containsAlias(first.alias))
            assertTrue(keys.containsAlias(wrong.alias))
            assertNull(reader.read())
            assertThrows(IllegalArgumentException::class.java) { reader.security(approval.linkIdentity()) }
            assertThrows(SetupFailure::class.java) { reader.enrollment(verified) }
            assertEquals(mapOf("owner" to "unrelated"), prefs.all)
        } finally {
            created.forEach { keys.deleteEntry(it) }
            app.deleteSharedPreferences(fixture)
        }
    }
}
