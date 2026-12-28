package io.github.fpqc.doxa

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import java.io.File
import java.security.KeyStore
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import io.github.fpqc.doxa.cloudlibrary.v3.*
import kotlinx.coroutines.*
import androidx.room.Room
import io.github.fpqc.doxa.data.AppDatabase
import io.github.fpqc.doxa.data.RecentFilesRepository

class CloudVaultStorageTest {
    @Test fun generatedKeySurvivesDirectoryMoveAndRejectsLegacyImports() = runBlocking {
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
        try {
            val key = before.generate(binding, Mode.SFTP)
            assertNull(keys.getKey(key.alias, null).encoded)
            assertTrue(key.line().startsWith("restrict,command=\"internal-sftp\" ecdsa-sha2-nistp256 "))
            val moved = CloudVault(directory("after"))
            assertTrue(moved.saved)
            assertFalse(moved.verified)
            moved.read(binding)
            assertTrue(runCatching { moved.read(binding.copy(port = 2222)) }.exceptionOrNull() is SetupFailure)
            moved.clear()
            assertFalse(keys.containsAlias(key.alias))
            assertTrue(prefs.all.isEmpty())
            check(prefs.edit().putString("sshAlias", key.alias).putString("sshPublic", key.publicData).commit())
            val legacy = CloudVault(directory("after"))
            assertTrue(legacy.legacy)
            assertFalse(legacy.verified)
            assertTrue(runCatching { legacy.read(binding) }.isFailure)
            legacy.clear()
            assertTrue(prefs.all.isEmpty())
            val secure = app.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
            val result = runCatching { before.generate(binding, Mode.SHELL) }
            if (secure) {
                val admin = result.getOrThrow()
                check(before.hasAdmin && !before.saved)
                check(runCatching { before.read(binding) }.isFailure)
                check(runCatching { before.fullLogin(binding) { error("locked") } }.isFailure)
                check(keys.getKey(admin.alias, null).encoded == null)
            } else {
                check(result.isFailure && !before.hasAdmin)
            }
            println("Full-access lock requirement checked. Secure lock present: $secure")
        } finally {
            before.clear(full = true)
            before.clear()
            app.deleteSharedPreferences(fixture)
        }
    }

    @Test fun deviceEnrollment() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        if (!args.containsKey("devicePhase")) return@runBlocking
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        check(app.packageName == "io.github.fpqc.doxa.libre.debug")
        val id = UUID.fromString(args.getString("library")).toString()
        val name = "grant-test-$id"
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(file: String, mode: Int): SharedPreferences =
                if (file == "cloud_library_v3") prefs else super.getSharedPreferences("$name-$file", mode)
            override fun getFilesDir() = File(app.cacheDir, name).also { it.mkdirs() }
            override fun getNoBackupFilesDir() = File(filesDir, "private").also { it.mkdirs() }
            override fun getCacheDir() = File(filesDir, "cache").also { it.mkdirs() }
        }
        val vault = CloudVault(context)
        val line = File(app.cacheDir, "$name.pub")
        val binding = Binding("127.0.0.1", args.getString("fixturePort")!!.toInt(),
            args.getString("account")!!, args.getString("pin")!!, args.getString("root")!!, id)
        val launcher = args.getString("launcher")!!
        val mode = if (launcher == "sftp") Mode.SFTP else Mode.RESTRICTED
        val phase = args.getString("devicePhase")
        if (phase == "generate") {
            check(prefs.all.isEmpty())
            val key = vault.generate(binding, mode, launcher.takeUnless { mode == Mode.SFTP })
            check(!vault.verified && !vault.hasAdmin)
            line.writeText(key.line())
            return@runBlocking
        }
        if (phase == "cleanup") {
            vault.clear()
            line.delete()
            app.deleteSharedPreferences(name)
            File(app.dataDir, "shared_prefs").listFiles().orEmpty()
                .filter { it.name.startsWith("$name-") && it.extension == "xml" }
                .forEach { app.deleteSharedPreferences(it.nameWithoutExtension) }
            context.filesDir.deleteRecursively()
            return@runBlocking
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val ui = LibrarySftp(context, RecentFilesRepository(context, db), scope) {}
        try {
            suspend fun settled() {
                withTimeout(45_000) { while (ui.busy || ui.client.working) delay(30) }
            }
            withContext(Dispatchers.Main) {
                if (phase == "deny") {
                    ui.onLibraryShown()
                    check(!ui.busy && !ui.connected && ui.message == null)
                }
                if (phase == "link" || phase == "deny") ui.reconnect() else ui.onLibraryShown()
            }
            settled()
            if (phase == "link" && mode == Mode.SFTP) {
                val prompt = requireNotNull(ui.remote.proposal) { ui.message ?: "Expected single-writer consent" }
                check(prompt.warning && !prompt.createsLibrary && !ui.connected)
                withContext(Dispatchers.Main) { ui.approveRemote(prompt, true) }
                settled()
            }
            if (phase == "revoke" || phase == "deny") {
                check(!ui.connected && ui.remote.provider == null)
                check((ui.reconnectError ?: ui.message) != null)
            } else {
                check(ui.connected && ui.vault.verified) { ui.message ?: ui.reconnectError ?: "Not connected" }
                check(ui.remote.state?.binding == binding && ui.remote.state?.mode == mode)
                withTimeout(30_000) { while (!ui.client.liveCatalog && ui.message == null) delay(25) }
                check(ui.client.liveCatalog) { ui.message ?: "Missing catalog" }
                settled()
                check(ui.catalog.value.books.size == 1)
                if (phase == "restart") {
                    val prior = requireNotNull(ui.remote.provider)
                    prior.close()
                    withContext(Dispatchers.Main) { ui.refresh() }
                    withTimeout(30_000) {
                        while ((ui.remote.provider === prior || !ui.client.liveCatalog) && ui.message == null) delay(25)
                    }
                    settled()
                    check(ui.connected && ui.remote.provider !== prior && ui.client.liveCatalog)
                }
            }
        } finally {
            ui.remote.disconnect()
            scope.cancel()
            db.close()
        }
    }
}
