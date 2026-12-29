package io.github.fpqc.doxa.cloudlibrary.v4

import com.jcraft.jsch.JSchException
import io.github.fpqc.doxa.cloudlibrary.FULL_ACCESS_PROOF
import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.UserAuthNoneFactory
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.shell.InvertedShellWrapper
import org.apache.sshd.server.shell.ProcessShell
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A separate disposable account per username. No real credential, shell home or SFTP subsystem. */
class PasswordProvisioningTest {
    @get:Rule val temp = TemporaryFolder()
    private val secret = UUID.randomUUID().toString()
    private val id = UUID.randomUUID().toString()
    private val grantId = UUID.randomUUID().toString()
    private val pair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"))
    }.generateKeyPair()
    private val key = PublicKeyEntry.toString(pair.public)
    private val blob = key.substringAfter(' ')
    private val fingerprint = deviceFingerprint(blob)
    private val line = "restrict $key doxa-full-$id\n"
    private val signer = SshSigner(pair.private, Base64.getDecoder().decode(blob))
    private val passwords = AtomicInteger()
    private val commands = AtomicInteger()
    private val server = SshServer.setUpDefaultServer()
    private lateinit var pin: String
    private lateinit var owner: File
    private lateinit var other: File
    private val ssh get() = owner.resolve(".ssh")
    private val keys get() = ssh.resolve("authorized_keys")
    @Volatile private var commandDenied = false
    @Volatile private var loseRemovalReply = false

    private fun password(user: String = "owner", portPin: String? = pin, input: String = secret) =
        SftpLibrary("127.0.0.1", server.port, user, "/books", portPin, input)
    private fun verify(user: String = "owner", serverPin: String = pin) =
        SftpLibrary("127.0.0.1", server.port, user, "/books", serverPin, "", signer = signer).verifyFullAccessKey()
    private fun add(login: SftpLibrary = password(), guard: () -> Unit = {}) =
        login.installFullAccessKey(id, blob, fingerprint, true, true, guard)

    private fun ownerLogin(serverPin: String = pin) =
        SftpLibrary("127.0.0.1", server.port, "owner", "/books", serverPin, "", signer = signer)
    private fun retire(login: SftpLibrary = ownerLogin(), requestedBy: String? = null, publicData: String = blob,
                       approved: String = fingerprint, confirmed: Boolean = true, exclusive: Boolean = true,
                       guard: () -> Unit = {}) =
        login.removeGeneratedOwnerKey(id, requestedBy, publicData, approved, confirmed, exclusive, guard)

    private fun fixture(noCredentials: Boolean = false, allowSetupLogin: Boolean = false, body: () -> Unit) {
        assumeTrue(System.getProperty("os.name") == "Linux" && File("/usr/bin/python3").canExecute())
        owner = temp.newFolder("owner").canonicalFile
        other = temp.newFolder("other").canonicalFile
        for (home in listOf(owner, other)) {
            Files.setPosixFilePermissions(home.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
        val homes = mapOf("owner" to owner, "other" to other)
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        if (noCredentials) server.setUserAuthFactories(listOf(UserAuthNoneFactory.INSTANCE))
        server.setPasswordAuthenticator { name, value, _ ->
            passwords.incrementAndGet()
            name in homes && value == secret
        }
        server.setPublickeyAuthenticator { name, publicKey, _ ->
            val file = homes.getValue(name).resolve(".ssh/authorized_keys")
            val prefix = "restrict " + PublicKeyEntry.toString(publicKey)
            file.exists() && file.readLines().any {
                it == "$prefix doxa-full-$id" || it == "$prefix doxa-admin-$grantId" ||
                    (allowSetupLogin && it == "$prefix manual-setup")
            }
        }
        server.setCommandFactory { channel, command ->
            val retiring = command == REMOVE_OWNER_COMMAND || command == REMOVE_PROMOTED_COMMAND
            require(retiring || command == PASSWORD_KEY_COMMAND || command == FULL_ACCESS_PROOF)
            commands.incrementAndGet()
            val action = when {
                commandDenied -> "printf unavailable"
                // Forward the readiness byte, drain the response but drop the commit acknowledgement.
                retiring && loseRemovalReply -> "{ $command; } | { dd bs=1 count=1 2>/dev/null; cat >/dev/null; }"
                else -> command
            }
            val home = homes.getValue(channel.session.username)
            InvertedShellWrapper(ProcessShell("/bin/sh", "-c",
                "cd \"\$1\" && export HOME=\"\$1\" && " + action, "fixture", home.path))
        }
        server.start()
        try {
            pin = assertThrows(UntrustedServer::class.java) {
                password(portPin = null).prepareRemote(HelperBundle { error("Installation") }, TransferQueue())
            }.fingerprint
            body()
        } finally {
            server.stop(true)
        }
    }

    @Test(timeout = 60_000) fun createsOnlyTheSelectedAccountAndRequiresIndependentKeyAndExecProof() = fixture {
        assertThrows(SetupFailure::class.java) { verify() }
        add()
        assertEquals(line, keys.readText())
        assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(ssh.toPath())))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keys.toPath())))
        assertFalse(other.resolve(".ssh").exists())
        val inode = Files.getAttribute(keys.toPath(), "unix:ino")
        add()
        assertEquals(inode, Files.getAttribute(keys.toPath(), "unix:ino"))
        val before = passwords.get()
        verify()
        assertThrows(SetupFailure::class.java) { verify("other") }
        assertThrows(UntrustedServer::class.java) { verify(serverPin = "other pin") }
        commandDenied = true
        assertThrows(SetupFailure::class.java) { verify() }
        assertEquals(before, passwords.get())
        assertEquals(line, keys.readText())
    }

    @Test(timeout = 60_000) fun noEditBeforeConsentPasswordPinAndFinalAuthorizationCheck() = fixture {
        assertThrows(IllegalArgumentException::class.java) {
            password().installFullAccessKey(id, blob, fingerprint, false, true) {}
        }
        assertThrows(IllegalArgumentException::class.java) {
            password().installFullAccessKey(id, blob, fingerprint, true, false) {}
        }
        assertThrows(IllegalArgumentException::class.java) {
            password().installFullAccessKey(id, blob, "wrong", true, true) {}
        }
        assertThrows(IllegalArgumentException::class.java) { password().verifyFullAccessKey() }
        assertThrows(IllegalArgumentException::class.java) { add(password(portPin = null)) }
        assertThrows(UntrustedServer::class.java) { add(password(portPin = "changed")) }
        assertEquals(0, passwords.get())
        assertThrows(JSchException::class.java) { add(password(input = "incorrect")) }
        assertEquals(0, commands.get())
        val expired = assertThrows(SetupFailure::class.java) {
            add { if (commands.get() > 0) throw SetupFailure("Expired before publication") }
        }
        assertEquals("Expired before publication", expired.reason)
        assertFalse(ssh.exists())
    }

    @Test(timeout = 60_000) fun acceptsNoAnonymousLoginAsProof() = fixture(noCredentials = true) {
        assertThrows(SetupFailure::class.java) {
            password().prepareRemote(HelperBundle { error("Installation") }, TransferQueue(), requireCredential = true)
        }
        assertThrows(SetupFailure::class.java) { add() }
        assertThrows(SetupFailure::class.java) { verify() }
        assertThrows(SetupFailure::class.java) { retire() }
        assertEquals(0, commands.get())
        assertFalse(ssh.exists())
    }

    @Test(timeout = 60_000) fun setupSignerAddsIndependentOwnerKeyAndPreservesOriginalLogin() = fixture(allowSetupLogin = true) {
        val setupPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val setupKey = PublicKeyEntry.toString(setupPair.public)
        val setupSigner = SshSigner(setupPair.private, Base64.getDecoder().decode(setupKey.substringAfter(' ')))
        val original = "restrict $setupKey manual-setup\n"
        Files.createDirectory(ssh.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        keys.writeText(original)
        Files.setPosixFilePermissions(keys.toPath(), PosixFilePermissions.fromString("rw-------"))
        fun login() = SftpLibrary("127.0.0.1", server.port, "owner", "/books", pin, "", signer = setupSigner)
        val before = passwords.get()
        assertThrows(IllegalArgumentException::class.java) { add(ownerLogin()) }
        repeat(2) { add(login()) }
        assertEquals(line + original, keys.readText())
        verify()
        assertEquals(before, passwords.get())
    }

    @Test(timeout = 60_000) fun retiresExactExportedAndPromotedLinesWithoutChangingOtherBytes() = fixture {
        add()
        val marker = "a".repeat(64)
        val body = "restrict,command=\"internal-sftp\" ecdsa-sha2-nistp256 ${newDevicePublicKey()} existing\n"
        val managed = "# BEGIN DOXA MANAGED KEYS v1 $marker ${body.encodeToByteArray().sha()}\n$body" +
            "# END DOXA MANAGED KEYS v1 $marker\n"
        val independent = "restrict ecdsa-sha2-nistp256 ${newDevicePublicKey()} doxa-full-${UUID.randomUUID()}\n"
        val tail = "# manual entry without final newline"
        val expected = (independent + managed + tail).encodeToByteArray()
        keys.writeText(independent + line + managed + tail)
        retire()
        assertArrayEquals(expected, keys.readBytes())
        assertThrows(SetupFailure::class.java) { verify() }
        keys.writeText(independent + managed + "restrict $key doxa-admin-$grantId\n" + tail)
        retire(requestedBy = grantId)
        assertArrayEquals(expected, keys.readBytes())
        assertFalse(other.resolve(".ssh").exists())
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(keys.toPath())))
    }

    @Test(timeout = 60_000) fun retirementRequiresTheExactSignerConsentAndUnchangedRemoteLine() = fixture {
        add()
        val before = commands.get()
        assertThrows(IllegalArgumentException::class.java) { retire(confirmed = false) }
        assertThrows(IllegalArgumentException::class.java) { retire(exclusive = false) }
        assertThrows(IllegalArgumentException::class.java) { retire(login = password()) }
        assertThrows(IllegalArgumentException::class.java) { retire(approved = "wrong") }
        val another = newDevicePublicKey()
        assertThrows(IllegalArgumentException::class.java) {
            retire(publicData = another, approved = deviceFingerprint(another))
        }
        assertThrows(UntrustedServer::class.java) { retire(login = ownerLogin("wrong pin")) }
        assertEquals(before, commands.get())
        val expired = assertThrows(SetupFailure::class.java) {
            retire { if (commands.get() > before) throw SetupFailure("Approval expired") }
        }
        assertEquals("Approval expired", expired.reason)
        assertThrows(SetupFailure::class.java) { retire(requestedBy = grantId) }
        assertEquals(line, keys.readText())

        val marker = "a".repeat(64)
        val managed = "# BEGIN DOXA MANAGED KEYS v1 $marker ${line.encodeToByteArray().sha()}\n$line" +
            "# END DOXA MANAGED KEYS v1 $marker\n"
        for (bad in listOf(line + line, line + line.replace(blob, another),
            line + line.replace("doxa-full-$id", "manual"), managed)) {
            keys.writeText(bad)
            assertThrows(SetupFailure::class.java) { retire() }
            assertEquals(bad, keys.readText())
        }
        keys.writeText(line)
        var checks = 0
        val edited = line.replace("restrict ", "restrict,command=\"internal-sftp\" ")
        assertThrows(SetupFailure::class.java) {
            retire { if (++checks == 2) keys.writeText(edited) }
        }
        assertEquals(edited, keys.readText())
    }

    @Test(timeout = 60_000) fun retirementDoesNotInferFailureAfterLosingTheAcknowledgement() = fixture {
        add()
        loseRemovalReply = true
        val failure = assertThrows(SetupFailure::class.java) { retire() }
        assertTrue(failure.reason.contains("another login"))
        assertEquals("", keys.readText())
    }

    @Test(timeout = 60_000) fun preservesManagedKeysAndRefusesConflictsOrLinks() = fixture {
        Files.createDirectory(ssh.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        add()
        assertEquals(line, keys.readText())
        val marker = "a".repeat(64)
        val body = "restrict,command=\"internal-sftp\" ecdsa-sha2-nistp256 ${newDevicePublicKey()} existing\n"
        val original = "# BEGIN DOXA MANAGED KEYS v1 $marker ${body.encodeToByteArray().sha()}\n$body" +
            "# END DOXA MANAGED KEYS v1 $marker\n# manual recovery line without final newline"
        keys.writeText(original)
        add()
        assertEquals(line + original, keys.readText())
        for (conflict in listOf(original.replace("existing", "changed"),
            "restrict,command=\"internal-sftp\" $key prior\n$original", line + line + original)) {
            keys.writeText(conflict)
            assertThrows(SetupFailure::class.java) { add() }
            assertEquals(conflict, keys.readText())
        }
        val alias = other.resolve("manual")
        Files.move(keys.toPath(), alias.toPath())
        Files.createSymbolicLink(keys.toPath(), alias.toPath())
        assertThrows(SetupFailure::class.java) { add() }
        assertEquals(line + line + original, alias.readText())
    }
}
