package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OwnerBootstrapTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("books.example", 2222, "owner", "SHA256:" + "A".repeat(43), "/books", id())
    private val profile = id()

    private fun setup(host: Host, endpoint: Binding = binding) =
        RemoteSetup(host, HelperBundle { error("Unexpected install") }, endpoint, TransferQueue())

    @Test fun unapprovedOrMismatchedSetupNeverContactsTheGate() {
        val host = object : ExecOnly() {
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T =
                error("Unapproved request")
        }
        setup(host).use {
            assertThrows(SetupFailure::class.java) { it.ownerAdmin(binding, false) }
            assertThrows(IllegalArgumentException::class.java) { it.ownerAdmin(binding.copy(port = 22), true) }
            val session = it.ownerAdmin(binding, true)
            val personal = OwnerStatus(binding, profile, "7-8", 0, false)
            val active = personal.copy(gated = true)
            val device = OwnerDevice(binding, profile, personal.rootId, id(), newDevicePublicKey())
            assertThrows(IllegalArgumentException::class.java) { session.initialize(profile, false) }
            assertThrows(IllegalArgumentException::class.java) { session.activate(personal, device, false, true) }
            assertThrows(IllegalArgumentException::class.java) { session.activate(personal, device, true, false) }
            assertThrows(SetupFailure::class.java) { session.activate(personal.copy(revision = 1), device, true, true) }
            assertThrows(IllegalArgumentException::class.java) {
                session.activate(personal, device.copy(rootId = "7-9"), true, true)
            }
            assertThrows(IllegalArgumentException::class.java) { session.enableLinks(active, true, false) }
            assertThrows(IllegalArgumentException::class.java) { session.enableLinks(active, false, true) }
            assertThrows(IllegalArgumentException::class.java) { session.recover(active, device, "Phone", false) }
            session.close()
            assertThrows(IllegalStateException::class.java) { session.inspect() }
        }
    }

    /** The real helper completes one command but the client doesn't get the reply. */
    private class DropReply(private val real: Host, private val drop: String) : Host by real {
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
            val bytes = request.readBytes()
            val result = real.execute(command, bytes.inputStream(), consume)
            if (bytes.inputStream().frame().text("command") == drop) throw IOException("Reply lost after $drop")
            return result
        }
    }

    @Test fun interruptedFirstDeviceAndManagedRecoveryReuseTheSameIdentity() = with(GateFixture(temp, binding)) {
        val assets = System.getProperty("doxa.catalog.fixture.assets")
        if (assets == null) install() else {
            // Use the production installer with the actual packaged x86-64 executable.
            val accountHost = object : Host by disk {
                override fun chmod(path: String, mode: Int) {
                    require(mode == 448 && java.io.File(path).canonicalFile.toPath().startsWith(account.resolve(".local").toPath()))
                    java.nio.file.Files.setPosixFilePermissions(java.io.File(path).toPath(),
                        java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
                }
                override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                    if (command == "uname -m") return consume("x86_64\n".byteInputStream())
                    return hostFor(null).execute(command, request, consume)
                }
            }
            val bundle = HelperBundle { java.io.File(assets, it).inputStream() }
            fun session() = RemoteSetup(accountHost, bundle, endpoint, TransferQueue())
            session().use { setup ->
                val plan = setup.planOwner(true)
                assertEquals(Approval.INSTALL, plan.action)
                assertTrue(plan.mayDeclineInstall && plan.createsLibrary)
                assertThrows(SetupFailure::class.java) { setup.administer(plan, false) }
                assertFalse(gate.exists())
                setup.administer(plan, true).close()
                assertEquals(plan.artifact!!.digest, gate.readBytes().sha())
            }
            session().use { setup ->
                val plan = setup.planOwner(true)
                assertEquals(Approval.EXECUTE, plan.action)
                assertFalse(plan.mayDeclineInstall)
                assertThrows(SetupFailure::class.java) { setup.planOwner(false) }
            }
        }
        fun session(drop: String? = null): OwnerBootstrap {
            val gate = hostFor(null)
            return setup(if (drop != null) DropReply(gate, drop) else gate, endpoint).use { it.ownerAdmin(endpoint, true) }
        }
        fun interrupt(command: String, action: (OwnerBootstrap) -> Unit) {
            val error = assertThrows(IOException::class.java) { session(command).use(action) }
            assertEquals("Reply lost after $command", error.message)
        }
        interrupt("init") { it.initialize(profile, true) }
        val initial = session().use { it.inspect() }
        assertEquals(profile, initial.profileId)
        assertEquals(0L, initial.revision)
        val phone = OwnerDevice(endpoint, profile, initial.rootId, id(), newDevicePublicKey())
        interrupt("grant") { it.activate(initial, phone, true, true) }
        session().use { admin ->
            assertFalse(admin.inspect().gated)
            assertEquals(phone.grantId, admin.roster(initial).single().grantId)
            val other = phone.copy(grantId = id(), publicData = newDevicePublicKey())
            assertThrows(SetupFailure::class.java) { admin.activate(initial, other, true, true) }
        }
        interrupt("activate") { it.activate(initial, phone, true, true) }
        val active = session().use { it.activate(initial, phone, true, true) }
        assertEquals(initial.copy(gated = true), active)
        assertFalse(folder.resolve("links").exists())
        assertEquals("", managed.readText())
        interrupt("enable links") { it.enableLinks(active, true, true) }
        assertEquals(active, session().use { it.enableLinks(active, true, true) })
        val tablet = phone.copy(grantId = id(), publicData = newDevicePublicKey())
        interrupt("recover") { it.recover(active, tablet, "Tablet", true) }
        val row = session().use { admin ->
            assertEquals(active, admin.recover(active, tablet, "Tablet", true))
            assertEquals(1, managed.readLines().map { it.substringBefore(" Doxa: ") }.count { it == tablet.line(account.path) })
            admin.roster(active).single { it.grantId == tablet.grantId }
        }
        assertEquals(tablet.fingerprint, row.fingerprint)
        assertEquals("manager", row.role)
        assertTrue(row.isOwner)
        assertEquals(profile, row.profileId)
        assertFalse(row.revoked)
        session().use { admin ->
            assertThrows(IllegalArgumentException::class.java) { admin.revoke(active, row, false) }
            assertFalse(admin.roster(active).any { it.revoked })
        }
        interrupt("revoke") { it.revoke(active, row, true) }
        session().use { admin ->
            assertEquals(active, admin.revoke(active, row, true))
            assertEquals(phone.grantId, admin.roster(active).single { !it.revoked }.grantId)
            assertFalse(managed.readLines().map { it.substringBefore(" Doxa: ") }.contains(tablet.line(account.path)))
        }
    }

    @Test fun existingPersonalLibraryPreservesItsOriginalProfileAndRejectsStaleApproval() =
        with(GateFixture(temp, binding)) {
            val identity = OwnerLibrary.connect(disk, endpoint, true, null).use { it.identity }
            install()
            setup(hostFor(null), endpoint).use { it.ownerAdmin(endpoint, true) }.use { admin ->
                val initial = admin.inspect()
                assertEquals(identity.profileId, initial.profileId)
                val phone = OwnerDevice(endpoint, initial.profileId, initial.rootId, id(), newDevicePublicKey())
                assertThrows(SetupFailure::class.java) {
                    admin.activate(initial.copy(revision = 2), phone, true, true)
                }
                assertTrue(admin.roster(initial).isEmpty())
                assertEquals(initial.copy(gated = true), admin.activate(initial, phone, true, true))
                assertThrows(SetupFailure::class.java) { admin.initialize(id(), true) }
                assertEquals(identity.profileId, admin.inspect().profileId)
            }
        }

    @Test fun preUserGateRequiresExplicitRecoveryBeforeHelperDiscovery() = with(GateFixture(temp, binding)) {
        val header = buildJsonObject {
            put("schema", 4)
            put("encoding", 1)
            put("layout", "bundle1")
            put("libraryId", endpoint.libraryId)
            put("ownerProfileId", profile)
            put("access", "gated")
        }.canonical()
        val published = folder.resolve("library.json")
        published.writeBytes(header)
        for (offer in listOf(false, true)) {
            val failure = assertThrows(SetupFailure::class.java) { setup(disk, endpoint).use { it.planOwner(offer) } }
            assertTrue(failure.reason.contains("incompatible access model"))
            assertArrayEquals(header, published.readBytes())
        }
    }

    /** Independent books may advance the revision after inspect and before an admin reply. */
    @Test fun rootBoundOperationsAcceptOnlyMonotonicRevisionsAndExactGrants() {
        val owner = OwnerIdentity(binding, profile)
        val first = GateStatus(owner, "1-2", 4, gated = true)
        val tablet = GateGrant(owner, first.rootId, newDevicePublicKey())
        val guest = GateGrant(OwnerIdentity(binding, id()), first.rootId, newDevicePublicKey(), role = "guest")
        var overwrite: Pair<String, JsonPrimitive>? = null
        val host = object : ExecOnly() {
            override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
                assertEquals("./.local/lib/doxa-remote/gate --admin", command)
                val query = request.frame()
                val action = query.text("command")
                if (action != "inspect") assertEquals(first.rootId, query.text("expectedRootId"))
                val grant = when (action) {
                    "recover" -> tablet
                    "assign" -> guest
                    "inspect", "enable links" -> null
                    else -> error("Unexpected command")
                }
                val payload = buildJsonObject {
                    put("protocol", "1.0")
                    put("requestId", query.getValue("requestId"))
                    put("ok", true)
                    putJsonObject("result") {
                        put("schema", 4)
                        put("accessModel", "users-v1")
                        put("access", "gated")
                        put("libraryId", binding.libraryId)
                        put("profileId", grant?.owner?.profileId ?: profile)
                        put("rootId", first.rootId)
                        put("revision", if (action == "inspect") 4 else 6)
                        if (grant != null) {
                            put("grantId", grant.grantId)
                            put("role", grant.access.role)
                            put("isOwner", grant.access.isOwner)
                            put("accessRevision", grant.access.accessRevision)
                            put("fingerprint", grant.fingerprint)
                            put("active", true)
                        }
                        if (action != "inspect") overwrite?.let { put(it.first, it.second) }
                    }
                }.canonical()
                val stream = ByteArrayOutputStream()
                DataOutputStream(stream).use { it.writeInt(payload.size); it.write(payload) }
                return consume(stream.toByteArray().inputStream())
            }
        }
        GateAdmin(host, binding).use { admin ->
            val advanced = first.copy(revision = 6)
            assertEquals(advanced, admin.enableLinks(first, true))
            assertEquals(advanced, admin.assign(guest, "Guest", true, true))
            assertEquals(advanced, admin.recover(tablet, "Tablet", true))
            for (mismatch in listOf(
                "revision" to JsonPrimitive(2), "rootId" to JsonPrimitive("2-3"),
                "access" to JsonPrimitive("personal"), "profileId" to JsonPrimitive(id()),
                "grantId" to JsonPrimitive(id()), "role" to JsonPrimitive("guest"),
                "fingerprint" to JsonPrimitive(guest.fingerprint), "active" to JsonPrimitive(false),
            )) {
                overwrite = mismatch
                assertThrows(IllegalArgumentException::class.java) { admin.recover(tablet, "Tablet", true) }
            }
        }
    }
}
