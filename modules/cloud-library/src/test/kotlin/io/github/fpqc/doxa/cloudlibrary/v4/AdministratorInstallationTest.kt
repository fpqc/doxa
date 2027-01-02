package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SftpLibrary
import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.shell.InvertedShellWrapper
import org.apache.sshd.server.shell.ProcessShell
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AdministratorInstallationTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val endpoint = Binding("127.0.0.1", 22, "owner", "SHA256:" + "A".repeat(43), "/books", id())

    private class Key {
        private val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val blob = PublicKeyEntry.toString(pair.public).substringAfter(' ')
        val signer = SshSigner(pair.private, Base64.getDecoder().decode(blob))
    }

    private inner class Fixture(val files: GateFixture, val binding: Binding, val adminKey: Key, managedLinks: Boolean = true) {
        val issuer: OwnerDevice
        val recipient: OwnerEnrollment
        val candidate = Key()
        val invitation: OwnerKeyInvitation
        val request: AdministratorRequest
        val status: OwnerStatus
        val line get() = "restrict ecdsa-sha2-nistp256 ${candidate.blob} doxa-admin-${recipient.device.grantId}\n"
        val original: ByteArray

        init {
            files.install()
            val admin = admin(files.hostFor(null))
            val initial = admin.initialize(id(), true)
            issuer = administratorPhone(binding, initial.profileId, initial.rootId).device
            recipient = administratorPhone(binding, initial.profileId, initial.rootId)
            invitation = OwnerKeyInvitation.create(issuer, linkedUpgrade = true)
            request = recipient.requestAdministrator(candidate.blob, invitation)
            files.managed.writeText("restrict ecdsa-sha2-nistp256 ${adminKey.blob} doxa-full-${id()}\n" +
                (if (managedLinks) issuer.line(files.account.path) + "\n" else "") +
                "# independent recovery login without trailing newline")
            files.managed.appendBytes(byteArrayOf(-1))
            status = admin.activate(initial, issuer, true, true)
            if (managedLinks) {
                admin.enableLinks(status, true, true)
                admin.recover(status, recipient.device, "Tablet", true)
            }
            admin.close()
            original = files.managed.readBytes()
        }

        fun admin(host: Host): OwnerBootstrap = OwnerBootstrap(GateAdmin(host, binding) { FIXTURE_GATE }, binding)

        fun add(admin: OwnerBootstrap, confirmed: Boolean = true, exclusive: Boolean = true,
                fingerprint: String = request.fingerprint) {
            admin.addAdministrator(status, request, issuer, fingerprint, confirmed, exclusive, invitation)
        }

        // Mirror an SSH exec duplex channel. Every process runs in the disposable account.
        fun local(before: () -> Unit = {}, ready: () -> Unit = {}, loseReply: Boolean = false): Host {
            val gate = files.hostFor(null)
            return object : Host by gate {
                override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                    if (command !in setOf("admin", "owner", "companion").map { "$FIXTURE_GATE --key-transaction $it" })
                        return gate.execute(command, request, consume)
                    before()
                    val child = ProcessBuilder("/bin/sh", "-c", command).directory(files.account).apply {
                        environment()["HOME"] = files.account.path
                    }.start()
                    val copy = kotlin.concurrent.thread(isDaemon = true) {
                        try {
                            child.outputStream.use { out ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = request.read(buffer)
                                    if (count < 0) break
                                    out.write(buffer, 0, count)
                                    out.flush()
                                }
                            }
                        } catch (_: IOException) {
                            // The caller closed an unapproved channel.
                        }
                    }
                    return try {
                        val reply = child.inputStream
                        val first = reply.read()
                        if (first == 'R'.code) ready()
                        val result = consume(java.io.SequenceInputStream(byteArrayOf(first.toByte()).inputStream(), reply))
                        assertEquals(0, child.waitFor())
                        if (loseReply) throw IOException("Lost after commit")
                        result
                    } finally {
                        child.destroyForcibly()
                        request.close()
                        copy.join(2000)
                    }
                }
            }
        }
    }

    private fun fixture(): Fixture {
        val files = GateFixture(temp, endpoint)
        return Fixture(files, files.endpoint, Key())
    }

    @Test(timeout = 60_000) fun firstCompanionRequiresApprovalAndKeepsExistingLoginsAcrossLostReply() {
        val files = GateFixture(temp, endpoint)
        with(Fixture(files, files.endpoint, Key(), managedLinks = false)) {
            val home = files.account.path
            admin(local()).use { setup ->
                assertThrows(IllegalArgumentException::class.java) {
                    setup.installCompanion(status, issuer, home, false)
                }
                assertThrows(SetupFailure::class.java) {
                    setup.installCompanion(status, issuer, home, true) { throw SetupFailure("Expired") }
                }
                assertThrows(SetupFailure::class.java) {
                    setup.installCompanion(status, issuer, "$home/other", true)
                }
                assertArrayEquals(original, files.managed.readBytes())
            }
            admin(local(loseReply = true)).use { setup ->
                assertThrows(SetupFailure::class.java) { setup.installCompanion(status, issuer, home, true) }
            }
            val line = issuer.line(home) + "\n"
            assertFalse(line.contains("--role"))
            val installed = line.encodeToByteArray() + original
            assertArrayEquals(installed, files.managed.readBytes())
            val inode = Files.getAttribute(files.managed.toPath(), "unix:ino")
            admin(local()).use { setup ->
                setup.installCompanion(status, issuer, home, true)
                assertEquals(inode, Files.getAttribute(files.managed.toPath(), "unix:ino"))
                setup.enableLinks(status, true, true)
                val marked = files.managed.readBytes()
                setup.installCompanion(status, issuer, home, true)
                assertArrayEquals(marked, files.managed.readBytes())
                assertTrue(marked.takeLast(installed.size).toByteArray().contentEquals(installed))
            }
        }
    }

    @Test fun companionCannotDuplicateAnExistingManagedGrantOrBypassMissingSection() = with(fixture()) {
        admin(local()).use { setup ->
            assertThrows(SetupFailure::class.java) {
                setup.installCompanion(status, recipient.device, files.account.path, true)
            }
            assertArrayEquals(original, files.managed.readBytes())
            files.managed.writeText("# lost section\n")
            assertThrows(SetupFailure::class.java) {
                setup.installCompanion(status, issuer, files.account.path, true)
            }
            assertEquals("# lost section\n", files.managed.readText())
        }
    }

    @Test(timeout = 60_000) fun preservesTheRecoveryLoginAndProvesNewSignInOnSeparatePinnedSshSession() {
        val files = GateFixture(temp, endpoint)
        val first = Key()
        val server = SshServer.setUpDefaultServer()
        server.host = "127.0.0.1"
        server.port = 0
        server.keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        server.setPublickeyAuthenticator { name, key, _ ->
            val prefix = "restrict " + PublicKeyEntry.toString(key) + " doxa-"
            name == "owner" && files.managed.readLines().any {
                it.startsWith(prefix + "full-") || it.startsWith(prefix + "admin-")
            }
        }
        server.fixtureHomes(files.account.parentFile, files.account.name)
        val bundle = keyFixtureBundle()
        server.setCommandFactory { _, command ->
            require(command in setOf("uname -m", "$FIXTURE_GATE --key-transaction admin", "$FIXTURE_GATE --admin"))
            InvertedShellWrapper(ProcessShell("/bin/sh", "-c",
                "cd \"\$1\" && export HOME=\"\$1\" && " + command, "fixture", files.account.path))
        }
        server.start()
        try {
            fun login(pin: String?, key: Key) = SftpLibrary("127.0.0.1", server.port,
                "owner", files.folder.path, pin, "", signer = key.signer)
                .prepareRemote(bundle, TransferQueue(), libraryId = endpoint.libraryId, requireCredential = pin != null)
            val pin = assertThrows(UntrustedServer::class.java) { login(null, first) }.fingerprint
            val live = files.endpoint.copy(port = server.port, fingerprint = pin)
            with(Fixture(files, live, first)) {
                assertThrows(com.jcraft.jsch.JSchException::class.java) { login(pin, candidate) }
                login(pin, first).use { it.ownerAdmin(live, true).use { admin -> add(admin) } }
                assertArrayEquals(line.encodeToByteArray() + original, files.managed.readBytes())
                listOf(candidate, first).forEach { key ->
                    login(pin, key).use { setup ->
                        setup.ownerAdmin(live, true).use { assertEquals(status, it.inspect()) }
                    }
                }
                // Subsequent changes inside the marked section still preserve the independent logins.
                admin(files.hostFor(null)).use { admin ->
                    admin.recover(status, administratorPhone(live, status.profileId, status.rootId).device, "Reader", true)
                }
                assertTrue(files.managed.readText().startsWith(line))
                assertTrue(files.managed.readText().contains(first.blob))
            }
        } finally {
            server.stop(true)
        }
    }

    @Test(timeout = 60_000) fun ownerInvitationAddsOnlyTheApprovedShellKeyAndRetriesAfterLostReply() = with(fixture()) {
        val reply = OwnerKeyInvitation.create(issuer).request(candidate.signer, id(), "New phone")
        fun enroll(setup: OwnerBootstrap, confirmed: Boolean = true, exclusive: Boolean = true,
                   fingerprint: String = reply.fingerprint, guard: () -> Unit = {}) =
            setup.enrollOwnerKey(status, reply, issuer, fingerprint, confirmed, exclusive, guard)
        val roster = admin(local(before = { error("Unexpected command") })).use { setup ->
            assertThrows(IllegalArgumentException::class.java) { enroll(setup, confirmed = false) }
            assertThrows(IllegalArgumentException::class.java) { enroll(setup, exclusive = false) }
            assertThrows(IllegalArgumentException::class.java) { enroll(setup, fingerprint = issuer.fingerprint) }
            setup.roster(status).map { it.grantId to it.fingerprint }
        }
        var locked = false
        admin(local(ready = { locked = true })).use { setup ->
            val failure = assertThrows(SetupFailure::class.java) {
                enroll(setup) { if (locked) throw SetupFailure("Approval expired") }
            }
            assertEquals("Approval expired", failure.reason)
        }
        assertArrayEquals(original, files.managed.readBytes())
        admin(local(loseReply = true)).use { setup ->
            assertTrue(assertThrows(SetupFailure::class.java) { enroll(setup) }.reason.contains("same code"))
        }
        val inode = Files.getAttribute(files.managed.toPath(), "unix:ino")
        admin(local()).use { setup ->
            enroll(setup)
            assertEquals(roster, setup.roster(status).map { it.grantId to it.fingerprint })
        }
        assertEquals(inode, Files.getAttribute(files.managed.toPath(), "unix:ino"))
        val login = "restrict ecdsa-sha2-nistp256 ${candidate.blob} doxa-full-${reply.keyId}\n"
        assertArrayEquals(login.encodeToByteArray() + original, files.managed.readBytes())
    }

    @Test fun ownerInvitationNeedsManagedLinksBeforeAddingAnyKey() {
        val files = GateFixture(temp, endpoint)
        with(Fixture(files, files.endpoint, Key(), managedLinks = false)) {
            val reply = OwnerKeyInvitation.create(issuer).request(candidate.signer, id(), "New phone")
            admin(local()).use { setup ->
                val failure = assertThrows(SetupFailure::class.java) {
                    setup.enrollOwnerKey(status, reply, issuer, reply.fingerprint, true, true)
                }
                assertTrue(failure.reason.contains("enable QR invitations"))
            }
            assertArrayEquals(original, files.managed.readBytes())
        }
    }

    @Test fun confirmsExactKeyAndReconcilesLostReplyWithoutRepeatingTheEdit() = with(fixture()) {
        val refused = local(before = { error("Unexpected command") })
        admin(refused).use { admin ->
            assertThrows(SetupFailure::class.java) {
                admin.addAdministrator(status, request, issuer, request.fingerprint, true, true,
                    OwnerKeyInvitation.create(issuer, linkedUpgrade = true))
            }
            assertThrows(IllegalArgumentException::class.java) { add(admin, confirmed = false) }
            assertThrows(IllegalArgumentException::class.java) { add(admin, exclusive = false) }
            assertThrows(IllegalArgumentException::class.java) { add(admin, fingerprint = issuer.fingerprint) }
        }
        admin(local()).use { admin ->
            val failure = assertThrows(SetupFailure::class.java) {
                admin.addAdministrator(status, request, issuer, request.fingerprint, true, true, invitation) {
                    throw SetupFailure("Approval expired")
                }
            }
            assertEquals("Approval expired", failure.reason)
            assertArrayEquals(original, files.managed.readBytes())
        }
        admin(local(loseReply = true)).use { admin ->
            assertTrue(assertThrows(SetupFailure::class.java) { add(admin) }.reason.contains("same code"))
        }
        val inode = Files.getAttribute(files.managed.toPath(), "unix:ino")
        admin(local()).use { add(it) }
        assertEquals(inode, Files.getAttribute(files.managed.toPath(), "unix:ino"))
        assertArrayEquals(line.encodeToByteArray() + original, files.managed.readBytes())
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(files.managed.toPath())))
    }

    @Test fun refusesEditedManagedSectionDuplicatesAndUnsafePaths() = with(fixture()) {
        fun refuse(prefix: String = "", body: ByteArray = original) {
            val bytes = prefix.encodeToByteArray() + body
            files.managed.writeBytes(bytes)
            admin(local()).use { admin -> assertThrows(SetupFailure::class.java) { add(admin) } }
            assertArrayEquals(bytes, files.managed.readBytes())
        }
        refuse(line + line)
        refuse(line.replace("restrict ", "restrict,command=\"internal-sftp\" "))
        val renamed = line.replace("doxa-admin-", "another-comment-") +
            original.decodeToString().replace("doxa-device-", "other-")
        files.managed.writeText(renamed)
        admin(local()).use { add(it) }
        assertEquals(renamed, files.managed.readText())
        val unrelated = line.replace(candidate.blob, newDevicePublicKey())
        files.managed.writeBytes(unrelated.encodeToByteArray() + original)
        admin(local()).use { add(it) }
        assertTrue(files.managed.readText().contains(unrelated))
        assertTrue(files.managed.readText().contains(line))
        refuse("# BEGIN DOXA MANAGED KEYS v1 invalid\n")
        refuse(body = original.decodeToString()
            .replace(" --grant ", " --invalid ").encodeToByteArray())
        refuse("#".repeat(65535 - original.size) + "\n")
        val path = files.managed.toPath()
        val alias = files.ssh.resolve("alias").toPath()
        Files.createLink(alias, path)
        refuse()
        Files.delete(path)
        Files.createSymbolicLink(path, alias)
        refuse()
        Files.delete(path)
        Files.move(alias, path)
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-r--r--"))
        refuse()
    }

    @Test fun refusesAnInterveningEditAndRechecksRevocationWithBothLocksHeld() = with(fixture()) {
        val intervening = original + "# edited".encodeToByteArray()
        admin(local(ready = { files.managed.writeBytes(intervening) })).use { admin ->
            assertThrows(SetupFailure::class.java) { add(admin) }
        }
        assertArrayEquals(intervening, files.managed.readBytes())
        admin(local(ready = {
            admin(local()).use { nested ->
                assertTrue(assertThrows(SetupFailure::class.java) { add(nested) }.reason.contains("progress"))
            }
        })).use { add(it) }
        val target = recipient.device.grantId
        val revoked = local(before = {
            admin(files.hostFor(null)).use { other ->
                other.revoke(status, other.roster(status).single { it.grantId == target }, true)
            }
            files.managed.writeBytes(original)
        })
        admin(revoked).use { admin ->
            assertTrue(assertThrows(SetupFailure::class.java) { add(admin) }.reason.contains("active owner"))
        }
        assertArrayEquals(original, files.managed.readBytes())
    }
}
