package io.github.fpqc.doxa

import android.content.Context
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.widget.Button
import java.security.KeyFactory
import java.security.PrivateKey
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.importSshIdentity
import java.io.ByteArrayOutputStream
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
        val companionPrefs = app.getSharedPreferences("$fixture-companion", Context.MODE_PRIVATE)
        fun directory(suffix: String) = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir() = File(app.cacheDir, "$fixture-$suffix")
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                check(mode == Context.MODE_PRIVATE)
                return when (name) {
                    "cloud_library_v4" -> prefs
                    "cloud_owner_v4" -> companionPrefs
                    else -> error("Unexpected preferences file: $name")
                }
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
            // The original vault predates moved.clear() and still holds the old device state.
            val reopened = CloudVault(directory("after"))
            check(!reopened.saved && !reopened.hasAdmin)
            val secure = app.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure
            InstrumentationRegistry.getArguments().getString("expectedSecure")?.let {
                assertEquals("Unexpected screen-lock state", it.toBooleanStrict(), secure)
            }
            val result = runCatching { reopened.generate(binding, Mode.SHELL) }
            val failure = result.exceptionOrNull()
            if (secure && failure is SetupFailure && failure.reason == cloudText(R.string.cl_setup_hardware_required)) {
                // A software-only Keystore must leave no Owner key behind, even with a PIN.
                check(!reopened.hasAdmin && prefs.all.isEmpty())
                val invitation = runCatching {
                    reopened.generate(binding, Mode.SHELL, invitedKeyId = UUID.randomUUID().toString())
                }.exceptionOrNull()
                check(invitation is SetupFailure && invitation.reason == cloudText(R.string.cl_setup_hardware_required))
                check(!CloudVault(directory("after")).hasAdmin && prefs.all.isEmpty())
            } else if (secure) {
                val admin = result.getOrThrow()
                check(reopened.hasAdmin && !reopened.saved)
                check(runCatching { reopened.read(binding) }.isFailure)
                check(runCatching { reopened.fullLogin(binding) { error("locked") } }.isFailure)
                val handle = keys.getKey(admin.alias, null) as PrivateKey
                check(handle.encoded == null)
                val info = KeyFactory.getInstance(handle.algorithm, "AndroidKeyStore")
                    .getKeySpec(handle, KeyInfo::class.java)
                check(info.isUserAuthenticationRequired)
                check(info.userAuthenticationValidityDurationSeconds == 900)
                check(info.userAuthenticationType ==
                    (KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL))
                val hardware = info.securityLevel == KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT ||
                    info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
                check(hardware)
                reopened.checkOwnerHardware(admin)
                // Simulate a missing alias without touching the device lock or any real account.
                keys.deleteEntry(admin.alias)
                assertTrue(runCatching { reopened.checkOwnerHardware(admin) }.exceptionOrNull() is SetupFailure)
                val unavailable = runCatching { reopened.fullLogin(binding) {} }.exceptionOrNull()
                check(unavailable is SetupFailure && unavailable.message.orEmpty().contains("Remove"))
                reopened.clear(full = true)
                check(!reopened.hasAdmin && prefs.all.isEmpty())
            } else {
                check(result.isFailure && !reopened.hasAdmin)
            }
            // Standalone SFTP and Owner keys must never claim a companion without enrollment.
            assertTrue(companionPrefs.all.isEmpty())
            println("Owner key lock requirement checked. Secure lock present: $secure")
        } finally {
            CloudVault(directory("after")).clear(full = true)
            before.clear()
            app.deleteSharedPreferences(fixture)
            app.deleteSharedPreferences("$fixture-companion")
        }
    }

    @Test fun oneTimeKeyLoginDoesNotSaveOrModifyTheSetupKey() = runBlocking {
        val target = SftpDestination("fixture.invalid", 22, "tester", "/books", "SHA256:" + "A".repeat(43))
        val passphrase = UUID.randomUUID().toString()
        val pair = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 2048)
        val source = try {
            ByteArrayOutputStream().also { pair.writePrivateKey(it, passphrase.encodeToByteArray()) }.toByteArray()
        } finally { pair.dispose() }
        val expected = source.copyOf()
        try {
            var checks = 0
            // Construct only the session credential. No connection or Android Keystore import.
            target.setupKeyLogin(source, passphrase) { checks++ }
            assertTrue(checks > 0)
            assertArrayEquals(expected, source)
            assertTrue(runCatching { target.setupKeyLogin(source, "wrong") {} }.exceptionOrNull() is SetupFailure)
            assertTrue(runCatching {
                target.copy(fingerprint = null).setupKeyLogin(source, passphrase) {}
            }.isFailure)
            assertArrayEquals(expected, source)
        } finally {
            source.fill(0)
            expected.fill(0)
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
                if (file == "cloud_library_v4") prefs else super.getSharedPreferences("$name-$file", mode)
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
        val target = SftpDestination(binding.host, binding.port, binding.account, binding.root, binding.fingerprint)
        if (phase == "admin-import") {
            check(mode == Mode.SFTP && prefs.all.isEmpty())
            val pass = UUID.randomUUID().toString()
            val pair = KeyPair.genKeyPair(JSch(), KeyPair.RSA, 2048)
            val bytes = try {
                ByteArrayOutputStream().also { pair.writePrivateKey(it, pass.encodeToByteArray()) }.toByteArray()
            } finally { pair.dispose() }
            try {
                check(runCatching { importSshIdentity(bytes, "wrong") }.exceptionOrNull() is SetupFailure)
                val identity = checkNotNull(importSshIdentity(bytes, pass))
                target.setupKeyLogin(bytes, pass) {}
                check(prefs.all.isEmpty())
                val key = vault.generate(target.adminBinding(), Mode.SHELL)
                vault.checkOwnerHardware(key)
                check(key.publicData != java.util.Base64.getEncoder().encodeToString(identity.blob))
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                check(store.getKey(key.alias, null).encoded == null)
                check(prefs.all.keys == setOf("sshAdminV1"))
                check(!vault.saved && !vault.verified)
                line.writeText(key.line())
            } finally { bytes.fill(0) }
            return@runBlocking
        }
        if (phase == "generate") {
            check(prefs.all.isEmpty())
            val key = vault.generate(binding, mode, launcher.takeUnless { mode == Mode.SFTP })
            check(!vault.verified && !vault.hasAdmin)
            line.writeText(key.line())
            return@runBlocking
        }
        if (phase == "cleanup") {
            val alias = vault.admin?.alias
            vault.clear(full = true)
            if (alias != null) check(!KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(alias))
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
            if (phase == "replace-lost") {
                val old = requireNotNull(ui.vault.device)
                check(ui.vault.verified && old.binding == binding && ui.remote.state?.binding == binding)
                KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(old.alias)
                withContext(Dispatchers.Main) { ui.onLibraryShown() }
                settled()
                check(!ui.connected && ui.remote.provider == null)
                check(ui.reconnectError.orEmpty().contains("Remove"))
                withContext(Dispatchers.Main) { ui.clearSignIn() }
                settled()
                check(!ui.vault.saved && !ui.vault.verified && ui.remote.state?.binding == binding)
                check(mode == Mode.SFTP && old.purpose == Mode.SFTP)
                withContext(Dispatchers.Main) { ui.createDevice(binding) }
                settled()
                val replacement = requireNotNull(ui.vault.device) { ui.message ?: "Missing replacement" }
                check(!ui.vault.verified && replacement.publicData != old.publicData)
                line.writeText(replacement.line())
                return@runBlocking
            }
            if (phase == "admin-login") {
                check(mode == Mode.SFTP && vault.hasAdmin && !vault.saved)
                check(vault.admin?.binding == target.adminBinding())
                check(runCatching { vault.read(binding) }.exceptionOrNull() is SetupFailure)
                check(runCatching {
                    vault.fullLogin(target.adminBinding(), ui.authorization.guard(target))
                }.exceptionOrNull() is SetupFailure)
                val accepted = CompletableDeferred<Unit>()
                ActivityScenario.launch(ComponentActivity::class.java).use { screen ->
                    screen.onActivity { activity ->
                        ui.setup = true
                        activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        activity.setContentView(Button(activity).apply {
                            text = "After cancelling the first prompt, tap here to authenticate"
                            setOnClickListener {
                                isEnabled = false
                                if (ui.authorization.active()) {
                                    accepted.completeExceptionally(AssertionError("Cancel the first prompt"))
                                } else ui.authenticate(activity, target) { accepted.complete(Unit) }
                            }
                        })
                        ui.authenticate(activity, target) {
                            accepted.completeExceptionally(AssertionError("Cancel the first prompt"))
                        }
                    }
                    withTimeout(150_000) { accepted.await() }
                    val access = ui.authorization.guard(target)
                    access()
                    check(!ui.authorization.authorized(target.copy(folder = "/elsewhere")))
                    withContext(Dispatchers.Main) {
                        ui.connect(target, "", mode = Mode.SFTP, reuse = true) { error("Unexpected key challenge") }
                    }
                    settled()
                    val proposal = requireNotNull(ui.remote.proposal) { ui.message ?: "No setup proposal" }
                    check(proposal.warning && !proposal.createsLibrary)
                    withContext(Dispatchers.Main) { ui.approveRemote(proposal, acknowledged = true, links = false) }
                    settled()
                    check(ui.remote.state?.binding == binding) { ui.message ?: "Wrong library" }
                    check(!ui.connected && ui.remote.provider == null && !ui.vault.saved)
                    check(runCatching { access() }.exceptionOrNull() is SetupFailure)
                }
                return@runBlocking
            }
            if (phase == "deny" && mode == Mode.SFTP && ui.remote.state == null) {
                // Without a saved profile, reconnect would fail locally before testing the grant.
                withContext(Dispatchers.Main) { ui.onLibraryShown() }
                check(!ui.busy && !ui.connected && ui.message == null)
                val login = vault.read(binding)
                check(runCatching { ui.remote.prepare(login, offerHelper = false) }.isFailure)
                check(ui.remote.provider == null && ui.remote.proposal == null && !ui.vault.verified)
                return@runBlocking
            }
            if (phase == "link" && mode == Mode.SFTP && ui.remote.state == null) {
                // A v4 personal key reconnects only to a previously reviewed owner profile.
                // The disposable fixture grants this key directly, so perform that review
                // before exercising the same reconnect path as a saved device.
                ui.remote.prepare(vault.read(binding), offerHelper = false)
                val prompt = requireNotNull(ui.remote.proposal)
                check(prompt.binding == binding && prompt.warning && !prompt.createsLibrary && !ui.connected)
                ui.remote.approvePersonal(prompt, acknowledged = true, setupOnly = true, recovery = emptyMap())
                ui.remote.cancelProposal()
                check(ui.remote.state?.profileId == prompt.profileId && ui.remote.provider == null)
            }
            withContext(Dispatchers.Main) {
                if (phase == "deny") {
                    ui.onLibraryShown()
                    check(!ui.busy && !ui.connected && ui.message == null)
                }
                if (phase == "link" || phase == "deny" || phase == "relink") ui.reconnect() else ui.onLibraryShown()
            }
            settled()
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
