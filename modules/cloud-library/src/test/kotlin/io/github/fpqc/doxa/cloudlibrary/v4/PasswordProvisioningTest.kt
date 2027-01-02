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

/** A separate disposable account per username. The shell and SFTP use only temporary files. */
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
    private val bundle by lazy { keyFixtureBundle() }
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
        login.installFullAccessKey(id, blob, fingerprint, true, true, bundle, true, guard)

    private fun ownerLogin(serverPin: String = pin) =
        SftpLibrary("127.0.0.1", server.port, "owner", "/books", serverPin, "", signer = signer)
    private fun retire(login: SftpLibrary = ownerLogin(), requestedBy: String? = null, publicData: String = blob,
                       approved: String = fingerprint, confirmed: Boolean = true, exclusive: Boolean = true,
                       guard: () -> Unit = {}) =
        login.removeGeneratedOwnerKey(id, requestedBy, publicData, approved, confirmed, exclusive, bundle, true, guard)

    private fun fixture(noCredentials: Boolean = false, allowSetupLogin: Boolean = false, body: () -> Unit) {
        assumeTrue(!System.getenv("DOXA_GATE_BINARY").isNullOrBlank())
        owner = temp.newFolder("owner").canonicalFile
        other = temp.newFolder("other").canonicalFile
        for (home in listOf(owner, other)) {
            Files.setPosixFilePermissions(home.toPath(), PosixFilePermissions.fromString("rwx------"))
        }
        val homes = mapOf("owner" to owner, "other" to other)
        server.fixtureHomes(owner.parentFile, owner.name)
        val digest = bundle.artifact(Architecture.X64).digest
        val tool = "./.local/lib/doxa-key-setup/$digest/doxa-remote --key-transaction"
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
                    (allowSetupLogin && it == "${PublicKeyEntry.toString(publicKey)} manual-setup")
            }
        }
        server.setCommandFactory { channel, command ->
            val retiring = command == "$tool remove-owner" || command == "$tool remove-promoted"
            require(retiring || command in setOf("uname -m", "$tool bootstrap", "$tool inspect-setup",
                "$tool remove-setup", FULL_ACCESS_PROOF))
            if (command != "uname -m") commands.incrementAndGet()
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
            password().installFullAccessKey(id, blob, fingerprint, false, true, bundle, true) {}
        }
        assertThrows(IllegalArgumentException::class.java) {
            password().installFullAccessKey(id, blob, fingerprint, true, false, bundle, true) {}
        }
        assertThrows(IllegalArgumentException::class.java) {
            password().installFullAccessKey(id, blob, "wrong", true, true, bundle, true) {}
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
        val original = "$setupKey manual-setup\n"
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

    @Test fun setupInspectionAcceptsOnlyOneBoundedCanonicalResponse() {
        val digest = "a".repeat(64)
        val comment = "Personal laptop"
        val encoded = Base64.getEncoder().encodeToString(comment.encodeToByteArray())
        val setup = newDevicePublicKey()
        fun inspect(reply: String) = object : ExecOnly() {
            override fun <T> execute(command: String, request: java.io.InputStream, consume: (java.io.InputStream) -> T): T {
                assertEquals("$FIXTURE_GATE --key-transaction inspect-setup", command)
                assertEquals("$id\n$blob\n$setup\n", request.readBytes().decodeToString())
                return consume(reply.byteInputStream())
            }
        }.inspectSetupLine(FIXTURE_GATE, id, blob, setup)
        val ok = "I$digest\n$encoded\n"
        assertEquals(digest to comment, inspect(ok))
        for (bad in listOf("I", "C", ok + "extra", ok.trimEnd(), ok.replace(digest, digest.uppercase()),
            "I$digest\nCg==\n", "I$digest\n/w==\n", "I$digest\n" + "A".repeat(5468) + "\n")) {
            assertThrows(SetupFailure::class.java) { inspect(bad) }
        }
    }

    @Test(timeout = 60_000) fun onlyAnApprovedStandaloneUtilityMayBootstrapAndNeverActivatesTheGate() = fixture {
        assertThrows(SetupFailure::class.java) {
            password().installFullAccessKey(id, blob, fingerprint, true, true, bundle, false) {}
        }
        assertFalse(ssh.exists())
        val gate = owner.resolve(".local/lib/doxa-remote")
        assertFalse(gate.exists())
        add()
        val digest = bundle.artifact(Architecture.X64).digest
        val tool = owner.resolve(".local/lib/doxa-key-setup/$digest/doxa-remote")
        assertEquals(digest, tool.readBytes().sha())
        password().installFullAccessKey(id, blob, fingerprint, true, true, bundle, false) {}
        assertFalse(gate.exists())
        assertEquals(line, keys.readText())
    }

    @Test(timeout = 60_000) fun setupRemovalRequiresFreshOwnerProofConsentAndAnExactUnchangedLine() = fixture(allowSetupLogin = true) {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val setup = PublicKeyEntry.toString(pair.public)
        val setupBlob = setup.substringAfter(' ')
        val setupSigner = SshSigner(pair.private, Base64.getDecoder().decode(setupBlob))
        val original = "$setup manual-setup\n"
        Files.createDirectory(ssh.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
        keys.writeText(original)
        Files.setPosixFilePermissions(keys.toPath(), PosixFilePermissions.fromString("rw-------"))
        val login = SftpLibrary("127.0.0.1", server.port, "owner", "/books", pin, "", signer = setupSigner)
        add(login)
        assertEquals(line + original, keys.readText())
        fun inspect() = ownerLogin().inspectSetupKey(id, blob, setupBlob, bundle, false) {}
        val review = inspect()
        assertEquals("manual-setup", review.comment)
        assertEquals(original.encodeToByteArray().sha(), review.lineDigest)
        assertEquals("owner", review.user)
        assertEquals(server.port, review.port)
        assertTrue(review.setupFingerprint.startsWith("SHA256:"))
        assertEquals(line + original, keys.readText())
        fun remove(auth: SftpLibrary = ownerLogin(), confirmed: Boolean = true, exclusive: Boolean = true) =
            auth.removeSetupKey(review, confirmed, exclusive, bundle, false) {}
        assertThrows(IllegalArgumentException::class.java) { remove(password()) }
        assertThrows(IllegalArgumentException::class.java) { remove(login) }
        assertThrows(IllegalArgumentException::class.java) { remove(ownerLogin("wrong pin")) }
        assertThrows(IllegalArgumentException::class.java) { remove(confirmed = false) }
        assertThrows(IllegalArgumentException::class.java) { remove(exclusive = false) }
        assertEquals(line + original, keys.readText())
        for (replacement in listOf("restrict $original", original + original, "$setup new label\n", original.trimEnd())) {
            keys.writeText(line + replacement)
            assertThrows(SetupFailure::class.java) { remove() }
            assertEquals(line + replacement, keys.readText())
        }
        keys.writeText(line + original)
        val before = commands.get()
        val expired = assertThrows(SetupFailure::class.java) {
            ownerLogin().removeSetupKey(review, true, true, bundle, false) {
                if (commands.get() > before) throw SetupFailure("Approval expired")
            }
        }
        assertEquals("Approval expired", expired.reason)
        assertEquals(line + original, keys.readText())
        remove()
        assertEquals(line, keys.readText())
        verify()
        assertThrows(JSchException::class.java) { add(login) }
        assertEquals(0, passwords.get())
    }

    @Test(timeout = 60_000) fun setupInspectionHandlesAnEmptyCommentAndPreservesIndependentP256Keys() = fixture {
        add()
        val setup = newDevicePublicKey()
        val plain = "ecdsa-sha2-nistp256 $setup"
        val other = "ecdsa-sha2-nistp256 ${newDevicePublicKey()} personal\n"
        keys.writeText(other + line + plain)
        fun inspect() = ownerLogin().inspectSetupKey(id, blob, setup, bundle, false) {}
        val review = inspect()
        assertEquals("", review.comment)
        assertEquals(plain.encodeToByteArray().sha(), review.lineDigest)
        keys.writeText(other + line + "restrict $plain")
        assertThrows(SetupFailure::class.java) { inspect() }
        keys.writeText(other + line + plain)
        ownerLogin().removeSetupKey(review, true, true, bundle, false) {}
        assertEquals(other + line, keys.readText())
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
        // The tag is a comment. Match only this signer and its actual SSH options.
        val unrelated = line.replace(blob, another)
        keys.writeText(line + unrelated)
        retire(requestedBy = grantId)
        assertEquals(unrelated, keys.readText())
        keys.writeText(line)
        assertEquals(line, keys.readText())

        val marker = "a".repeat(64)
        val managed = "# BEGIN DOXA MANAGED KEYS v1 $marker ${line.encodeToByteArray().sha()}\n$line" +
            "# END DOXA MANAGED KEYS v1 $marker\n"
        for (bad in listOf(line + line,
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
