package io.github.fpqc.doxa

import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdministratorStorageTest {
    @Test fun onlyAVerifiedPromotionPairsTheExistingReadingKey() = runBlocking<Unit> {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "administrator-test-" + UUID.randomUUID()
        val fixture = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int) =
                app.getSharedPreferences("$prefix-$name", mode)
        }
        val owner = AndroidEnrollmentKeys(fixture)
        val vault = CloudVault(fixture)
        val binding = SftpDestination("books.example", 22, "reader", "/books", "SHA256:" + "A".repeat(43)).adminBinding()
        fun id() = UUID.randomUUID().toString()
        try {
            val device = try {
                owner.create(binding.copy(libraryId = id()), id(), "1-2", null, null)
            } catch (failure: SetupFailure) {
                assertEquals(cloudText(R.string.cl_setup_hardware_required), failure.reason)
                val prefs = fixture.getSharedPreferences("cloud_owner_v4", Context.MODE_PRIVATE)
                val alias = requireNotNull(prefs.getString("creating", null))
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                assertFalse(store.containsAlias(alias))
                assertNull(owner.read())
                assertFalse(vault.hasAdmin)
                assertSoftwareEnrollmentStore(store)
                return@runBlocking
            }
            val protection = owner.security(device)
            assertTrue(protection in setOf("Hardware-backed", "StrongBox"))
            assertEquals(protection, AndroidEnrollmentKeys(fixture).security(device))
            assertThrows(IllegalStateException::class.java) { owner.security(device.copy(grantId = id())) }
            if (!app.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                val error = runCatching { vault.generate(binding, Mode.SHELL, requestedBy = device.grantId) }.exceptionOrNull()
                assertTrue(error is SetupFailure && error.reason.contains("screen lock"))
                assertFalse(CloudVault(fixture).hasAdmin)
            } else {
                val result = runCatching { vault.generate(binding, Mode.SHELL, requestedBy = device.grantId) }
                val failure = result.exceptionOrNull()
                if (failure is SetupFailure && failure.reason == cloudText(R.string.cl_setup_hardware_required)) {
                    assertFalse(CloudVault(fixture).hasAdmin)
                    assertEquals(device, owner.owner(device).device)
                } else {
                    val admin = result.getOrThrow()
                    vault.checkOwnerHardware(admin)
                    val restored = CloudVault(fixture)
                    assertEquals(admin, restored.pendingAdministrator)
                    assertNotEquals(device.publicData, admin.publicData)
                    assertEquals(admin.publicData, owner.owner(device).requestAdministrator(admin.publicData).publicData)
                    val error = runCatching { restored.fullLogin(binding) {} }.exceptionOrNull()
                    assertTrue(error is SetupFailure && error.reason.contains("verify"))
                    // Cancelling before verification cannot take away a standalone reading key.
                    restored.clear(full = true)
                    assertEquals(device, owner.owner(device).device)
                    val retry = restored.generate(binding, Mode.SHELL, requestedBy = device.grantId)
                    assertNotEquals(admin.alias, retry.alias)
                    assertThrows(IllegalStateException::class.java) {
                        restored.bindCompanion(retry, device, verified = true)
                    }
                    val before = requireNotNull(owner.read())
                    owner.save(before, before.copy(verified = true))
                    restored.bindCompanion(retry, device, verified = true)
                    val paired = CloudVault(fixture)
                    assertTrue(paired.pairedWith(device))
                    assertEquals(protection, paired.companionSecurity(device))
                    assertNull(paired.pendingAdministrator)
                    assertThrows(SetupFailure::class.java) { owner.forget(requireNotNull(owner.read())) }
                    // Simulate process death after deleting the reading alias and before clearing the pair.
                    val prefs = fixture.getSharedPreferences("cloud_library_v4", Context.MODE_PRIVATE)
                    check(prefs.edit().putBoolean(OWNER_FORGET, true).commit())
                    owner.eraseCompanion(device)
                    val resumed = CloudVault(fixture)
                    assertTrue(resumed.forgettingOwner)
                    resumed.clear(full = true)
                    assertNull(owner.read())
                    assertThrows(IllegalStateException::class.java) { owner.security(device) }
                    assertFalse(CloudVault(fixture).hasAdmin)
                    assertThrows(SetupFailure::class.java) { owner.owner(device) }
                }
            }
            owner.read()?.let { owner.forget(it) }
            val recovered = owner.createRecovery(device.binding, device.profileId, device.rootId, "Replacement")
            val reopened = AndroidEnrollmentKeys(fixture)
            assertNotEquals(device.grantId, recovered.grantId)
            assertNotEquals(device.publicData, recovered.publicData)
            assertEquals(EnrollmentRecord(recovered, recoveryLabel = "Replacement"), reopened.read())
            assertEquals(recovered, reopened.owner(recovered).device)
        } finally {
            CloudVault(fixture).clear(full = true)
            owner.read()?.let { owner.forget(it) }
            listOf("cloud_library_v4", "cloud_owner_v4").forEach { app.deleteSharedPreferences("$prefix-$it") }
        }
    }
}
