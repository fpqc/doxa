package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CloudVaultStorageTest {
    @Test fun freshImportSurvivesDirectoryMoveAndOnlyClearsItsOwnKey() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val fixture = "vault-test-" + UUID.randomUUID()
        val prefs = app.getSharedPreferences(fixture, Context.MODE_PRIVATE)
        fun directory(suffix: String) = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir() = File(app.cacheDir, "$fixture-$suffix")
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                check(name == "cloud_library_v3")
                return prefs
            }
        }
        val before = CloudVault(directory("before"))
        val binding = Binding("fixture.invalid", 22, "test", "SHA256:fixture", "/books", UUID.randomUUID().toString())
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 2048)
        try {
            val passphrase = UUID.randomUUID().toString()
            val pem = ByteArrayOutputStream().also {
                pair.writePrivateKey(it, passphrase.encodeToByteArray())
            }.toByteArray()
            val identity = try { requireNotNull(importSshIdentity(pem, passphrase)) } finally { pem.fill(0) }
            before.save(binding, identity)
            val namespace = requireNotNull(prefs.getString("sshNamespace", null))
            assertEquals(4, UUID.fromString(namespace).version())
            val alias = cloudSshAlias(binding, namespace)
            assertEquals(alias, prefs.getString("sshAlias", null))
            assertTrue(keys.containsAlias(alias))
            assertNull(requireNotNull(keys.getKey(alias, null)).encoded)

            val moved = CloudVault(directory("after"))
            assertTrue(moved.saved)
            moved.read(binding) // Construct the signer only. No SSH session.
            assertTrue(runCatching { moved.read(binding.copy(port = 2222)) }.exceptionOrNull() is SetupFailure)
            moved.clear()
            assertFalse(keys.containsAlias(alias))
            assertTrue(prefs.all.isEmpty())

            // A process can die after committing the lookup but before setEntry.
            check(prefs.edit().putString("sshNamespace", namespace).putString("sshAlias", alias)
                .putString("sshPublic", "fixture").commit())
            val interrupted = CloudVault(directory("after"))
            assertTrue(runCatching { interrupted.read(binding) }.exceptionOrNull() is SetupFailure)
            interrupted.clear()
            assertTrue(prefs.all.isEmpty())
        } finally {
            pair.dispose()
            before.clear()
            app.deleteSharedPreferences(fixture)
        }
    }
}
