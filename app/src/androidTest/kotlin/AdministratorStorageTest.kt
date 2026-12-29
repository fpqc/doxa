package io.github.fpqc.doxa

import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AdministratorStorageTest {
    @Test fun optionalAdministratorNeverReplacesTheOwnerKey() = runBlocking {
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
        val device = owner.create(binding.copy(libraryId = id()), id(), "1-2", null, null)
        try {
            if (!app.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
                val error = runCatching { vault.generate(binding, Mode.SHELL, requestedBy = device.grantId) }.exceptionOrNull()
                assertTrue(error is SetupFailure && error.reason.contains("screen lock"))
                assertFalse(CloudVault(fixture).hasAdmin)
            } else {
                val admin = vault.generate(binding, Mode.SHELL, requestedBy = device.grantId)
                val restored = CloudVault(fixture)
                assertEquals(admin, restored.pendingAdministrator)
                assertNotEquals(device.publicData, admin.publicData)
                assertEquals(admin.publicData, owner.owner(device).requestAdministrator(admin.publicData).publicData)
                val error = runCatching { restored.fullLogin(binding) {} }.exceptionOrNull()
                assertTrue(error is SetupFailure && error.reason.contains("verify"))
                restored.markAdministratorVerified(admin)
                assertNull(CloudVault(fixture).pendingAdministrator)
            }
            vault.clear(full = true)
            assertFalse(CloudVault(fixture).hasAdmin)
            assertEquals(device, owner.owner(device).device)
        } finally {
            vault.clear(full = true)
            owner.read()?.let { owner.forget(it) }
            listOf("cloud_library_v4", "cloud_owner_v4").forEach { app.deleteSharedPreferences("$prefix-$it") }
        }
    }
}
