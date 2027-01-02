package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.SshSigner
import io.github.fpqc.doxa.cloudlibrary.UntrustedServer
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.uuid.Uuid
import kotlinx.serialization.json.*
import org.apache.sshd.common.AttributeRepository.AttributeKey
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.command.AbstractCommandSupport
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderEnrollmentTest {
    @get:Rule val temp = TemporaryFolder()
    private fun id() = UUID.randomUUID().toString()
    private val binding = Binding("127.0.0.1", 22, "reader", "SHA256:" + "A".repeat(43), "/books", id())
    private val status = OwnerStatus(binding, id(), "1-2", 4L, true)

    private class Phone(label: String) {
        private val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val request = ReaderRequest(PublicKeyEntry.toString(pair.public).substringAfter(' '), label)
        val signer = SshSigner(pair.private, Base64.getDecoder().decode(request.publicData))
    }

    private fun frame(render: ((ByteArray) -> Unit) -> Unit): ByteArray {
        lateinit var original: ByteArray
        lateinit var copy: ByteArray
        render { original = it; copy = it.copyOf() }
        assertTrue(original.all { it == 0.toByte() })
        return copy
    }

    @Test fun publicCodesBindTheLocalKeyAndNeverRequestOrOfferOwnerPermissions() {
        val phone = Phone("טלפון")
        val request = phone.request
        val raw = frame(request::render)
        val input = ByteBuffer.wrap(raw)
        val header = decode(ByteArray(input.int).also { input.get(it) })
        assertEquals(setOf("schema", "kind", "label"), header.keys)
        assertArrayEquals(Base64.getDecoder().decode(request.publicData), raw.copyOfRange(input.position(), raw.size))
        assertEquals(request, ReaderRequest.parse(raw))
        assertTrue(raw.all { it == 0.toByte() })
        val plan = ReaderAssignment.create(status, request, "friend")
        val device = plan.device
        assertNotEquals(status.profileId, device.profileId)
        assertEquals(request.fingerprint, device.fingerprint)
        val approval = frame(device::render)
        assertEquals(device, ReaderDevice.parse(approval, request))
        assertTrue(approval.all { it == 0.toByte() })
        assertThrows(SetupFailure::class.java) { OwnerJoin.parse(frame(device::render)) }
        assertThrows(SetupFailure::class.java) { ReaderDevice.parse(frame(request::render), request) }
        assertThrows(SetupFailure::class.java) { ReaderDevice.parse(frame(device::render), Phone("Other").request) }
        assertThrows(SetupFailure::class.java) { ReaderEnrollment(device, Phone("Other").signer).verify() }
        assertThrows(IllegalArgumentException::class.java) { request.copy(label = "one\ntwo") }
        assertThrows(IllegalArgumentException::class.java) { request.copy(label = "א".repeat(33)) }
        assertThrows(IllegalArgumentException::class.java) { device.copy(role = "owner") }
        assertThrows(IllegalArgumentException::class.java) { device.copy(grantId = device.profileId) }
        assertThrows(IllegalArgumentException::class.java) { device.copy(binding = binding.copy(root = "/" + "x".repeat(2048))) }
        assertThrows(IllegalArgumentException::class.java) { ReaderAssignment.create(status.copy(gated = false), request, "guest") }
        assertThrows(IllegalArgumentException::class.java) { ReaderAssignment.create(status.copy(revision = 5), request, "friend") }
        assertThrows(IllegalArgumentException::class.java) { ReaderAssignment.create(status, request, "owner") }
        val bad = frame(request::render)
        for (bytes in listOf(frame(device::render), bad + 0.toByte(), bad.dropLast(1).toByteArray(),
                bad.copyOf().apply { this[lastIndex - 64] = 0 }, ByteArray(4), ByteArray(4096))) {
            assertThrows(SetupFailure::class.java) { ReaderRequest.parse(bytes) }
            assertTrue(bytes.all { it == 0.toByte() })
        }
    }

    @Test fun offlineReconnectRequiresTheCompletePersistedGrant() {
        val request = ReaderRequest(newDevicePublicKey(), "Reader")
        val owner = ConnectionState(binding, Mode.RESTRICTED, rootId = status.rootId, profileId = status.profileId)
        val legacy = Json.encodeToString(ConnectionState.serializer(), owner)
        assertFalse("readerRole" in Json.parseToJsonElement(legacy).jsonObject)
        assertNull(Json.decodeFromString(ConnectionState.serializer(), legacy).readerRole)
        for (role in listOf("guest", "friend", "manager")) {
            val device = ReaderAssignment.create(status, request, role).device
            val state = owner.copy(profileId = device.profileId, readerRole = role,
                grantId = device.grantId, grantFingerprint = device.fingerprint, accessRevision = device.accessRevision,
                profileKey = ProfileReader.key(device.grant.access))
            val stored = Json.encodeToString(ConnectionState.serializer(), state)
            assertTrue(device.matches(Json.decodeFromString(ConnectionState.serializer(), stored)))
            assertFalse(device.copy(grantId = id()).matches(state))
            val changed = device.grant.access.copy(role = if (role == "friend") "guest" else "friend", accessRevision = 2)
            assertTrue(device.matches(state.copy(readerRole = changed.role, accessRevision = 2,
                profileKey = ProfileReader.key(changed))))
            for (other in listOf(
                owner, state.copy(mode = Mode.SFTP), state.copy(mode = Mode.SHELL),
                state.copy(binding = binding.copy(port = 2222)), state.copy(binding = binding.copy(libraryId = id())),
                state.copy(rootId = "1-3"), state.copy(profileId = id()), state.copy(profileKey = null),
                state.copy(readerRole = null), state.copy(readerRole = "owner"),
                state.copy(readerRole = if (role == "friend") "guest" else "friend"),
            )) assertFalse(device.matches(other))
        }
    }

    private class DropAssignmentReply(private val host: Host) : Host by host {
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
            val bytes = request.readBytes()
            val result = host.execute(command, bytes.inputStream(), consume)
            if (bytes.inputStream().frame().text("command") == "assign") throw IOException("Lost approval")
            return result
        }
    }

    /** Only the public key of an installed managed line can reach that grant's forced command. */
    private fun GateFixture.restrictedServer(grants: Map<String, GateGrant>) = SshServer.setUpDefaultServer().apply {
        host = binding.host
        port = 0
        keyPairProvider = SimpleGeneratorHostKeyProvider(temp.root.resolve("host").toPath())
        val selected = AttributeKey<Host>()
        setPublickeyAuthenticator { user, presented, session ->
            val key = PublicKeyEntry.toString(presented)
            val grant = grants[key.substringAfter(' ')]
            val lines = managed.readLines().map { it.substringBefore(" Doxa: ") }
            val invitation = lines.singleOrNull { " --invite " in it && " $key doxa-invite-" in it }
                ?.substringAfter(" --invite ")?.substringBefore(' ')
            val route = when {
                user != binding.account -> null
                grant != null && grant.line(account.path) in lines -> hostFor(grant)
                invitation != null -> hostFor(null, invitation)
                else -> null
            }
            if (route != null) session.setAttribute(selected, route)
            route != null
        }
        setCommandFactory { channel, command ->
            check(command == "false")
            val route = requireNotNull(channel.session.getAttribute(selected))
            object : AbstractCommandSupport(command, null) {
                override fun run() {
                    try {
                        route.execute(command, inputStream) { it.copyTo(outputStream) }
                        outputStream.flush()
                        onExit(0)
                    } catch (e: Throwable) {
                        onExit(1)
                        throw e
                    }
                }
            }
        }
        start()
    }

    private fun linkTablet(reader: ReaderEnrollment, grants: MutableMap<String, GateGrant>, singleScan: Boolean = false) {
        val issuer = reader.links()
        val tablet = Phone("Tablet")
        val qr = frame { draw -> issuer.issue(id(), true, singleScan, draw) }
        lateinit var local: ReaderDevice
        val invitation = OwnerJoin.parse(qr)
        invitation.use { join ->
            assertFalse(join.ownerProfile)
            assertEquals(singleScan, join.singleScan)
            assertEquals(reader.device.role, join.role)
            join.redeem(true, tablet.request.label) {
                OwnerDevice(it.binding, it.profileId, it.rootId, id(), tablet.request.publicData).also { fresh ->
                    // The receiving phone persists a reader binding before the network claim.
                    local = it.readerDevice(fresh)
                }
            }
        }
        assertEquals(reader.device.profileId, local.profileId)
        grants[local.publicData] = local.grant
        val receipt = issuer.status(invitation.invitationId)
        assertEquals(singleScan, receipt.singleScan)
        if (singleScan) assertEquals(LinkState.CONFIRMED, receipt.state)
        else assertEquals(LinkState.CONFIRMED, issuer.confirm(receipt, local.fingerprint, true).state)
        val linked = ReaderEnrollment(local, tablet.signer)
        assertEquals(local, linked.verify())
        assertThrows(IllegalArgumentException::class.java) { linked.links().requestAdministrator(newDevicePublicKey()) }
        val row = issuer.devices().single { it.grantId == local.grantId }
        assertEquals(reader.device.grantId, row.issuer)
        assertFalse(row.isOwner)
        issuer.revoke(row, true)
        assertTrue(issuer.devices().single { it.grantId == row.grantId }.revoked)
    }

    @Test fun onlyAnOwnerSponsoredSingleScanCanIssueAGuestTicket() {
        val reader = OwnerIdentity(binding, id())
        val temporary = deviceFingerprint(newDevicePublicKey())
        val link = LinkIdentity(reader, status.rootId, "admin", id(), 1L, temporary,
            "guest", 1L, isOwner = false, singleScan = true)
        assertThrows(IllegalArgumentException::class.java) { link.copy(issuerId = id()) }
        assertThrows(IllegalArgumentException::class.java) { link.copy(singleScan = false) }
        assertThrows(IllegalArgumentException::class.java) { link.copy(role = "manager", isOwner = true) }
        val qr = frame { draw ->
            OwnerTicket.issue { link.copy(temporaryFingerprint = deviceFingerprint(it)) }.use { it.render(draw) }
        }
        OwnerJoin.parse(qr).use {
            assertTrue(it.singleScan)
            assertEquals("guest", it.role)
            assertFalse(it.ownerProfile)
            assertEquals(reader.profileId, it.profileId)
        }
    }

    @Test fun singleScanAuthorizesAnExactReaderAndVerifiesWithoutAnotherApproval() {
        with(GateFixture(temp, binding)) {
            install()
            val grants = ConcurrentHashMap<String, GateGrant>()
            val server = restrictedServer(grants)
            try {
                val phone = Phone("Owner")
                val probe = OwnerDevice(endpoint.copy(port = server.port), id(), "1-2", id(), phone.request.publicData)
                val pin = assertThrows(UntrustedServer::class.java) { OwnerEnrollment(probe, phone.signer).verify() }
                val origin = probe.binding.copy(fingerprint = pin.fingerprint)
                OwnerBootstrap(GateAdmin(hostFor(null), origin), origin).use { admin ->
                    val fresh = admin.initialize(probe.profileId, true)
                    val first = probe.copy(binding = origin, rootId = fresh.rootId)
                    managed.writeText(first.line(account.path) + "\n")
                    val active = admin.enableLinks(admin.activate(fresh, first, true, true), true, true)
                    grants[first.publicData] = first.grant
                    val owner = OwnerEnrollment(first, phone.signer)
                    val tablet = Phone("Reader only")
                    val reduced = frame { draw -> owner.issue(id(), true, singleScan = true, draw = draw) }
                    val linked = OwnerJoin.parse(reduced).use { join ->
                        assertTrue(join.ownerProfile && join.singleScan)
                        join.redeem(true, tablet.request.label) {
                            OwnerDevice(it.binding, it.profileId, it.rootId, id(), tablet.request.publicData)
                        }
                    }
                    grants[linked.publicData] = linked.grant
                    OwnerEnrollment(linked, tablet.signer).verify()
                    assertEquals(first.profileId, linked.profileId)

                    val cancelled = id()
                    admin.inviteReader(active, cancelled, "Unused", "guest", null, true) {}
                    assertEquals(LinkState.CANCELLED, admin.cancelReaderInvitation(active, cancelled).state)
                    assertEquals(1, admin.users(active).size)
                    assertThrows(IllegalArgumentException::class.java) {
                        admin.inviteReader(active, id(), "User", "manager", null, false) { fail() }
                    }
                    val ownerRow = admin.users(active).single()
                    assertThrows(IllegalArgumentException::class.java) {
                        admin.inviteReader(active, id(), ownerRow.displayName, ownerRow.role, ownerRow, true) { fail() }
                    }

                    fun add(name: String, role: String, existing: LibraryUser? = null): ReaderEnrollment {
                        val invitationId = id()
                        val qr = frame { draw ->
                            val issued = admin.inviteReader(active, invitationId, name, role, existing, true, draw)
                            assertTrue(issued.singleScan)
                            assertEquals(LinkState.ISSUED, issued.state)
                        }
                        val receiver = Phone("Phone")
                        val device = OwnerJoin.parse(qr).use { join ->
                            assertTrue(join.singleScan && !join.ownerProfile)
                            assertEquals(role, join.role)
                            assertEquals(existing?.accessRevision ?: 1L, join.accessRevision)
                            if (existing != null) assertEquals(existing.profileId, join.profileId)
                            val saved = join.redeem(true, receiver.request.label) {
                                OwnerDevice(it.binding, it.profileId, it.rootId, id(), receiver.request.publicData)
                            }
                            join.readerDevice(saved)
                        }
                        assertTrue(qr.all { it == 0.toByte() })
                        assertFalse(managed.readLines().any { " --invite $invitationId " in it })
                        grants[device.publicData] = device.grant
                        val reader = ReaderEnrollment(device, receiver.signer)
                        assertEquals(device, reader.verify())
                        val receipt = admin.readerInvitation(active, invitationId)
                        assertEquals(LinkState.CONFIRMED, receipt.state)
                        assertEquals(LinkCandidate(device.grantId, device.fingerprint, receiver.request.label), receipt.candidate)
                        return reader
                    }
                    for (role in listOf("guest", "friend", "manager")) {
                        val name = "New $role"
                        val reader = add(name, role)
                        val user = admin.users(active).single { it.profileId == reader.device.profileId }
                        assertEquals(name, user.displayName)
                        assertEquals(1, user.deviceCount)
                        if (role != "guest") linkTablet(reader, grants, singleScan = true)
                        val second = add(name, role, user)
                        assertNotEquals(reader.device.grantId, second.device.grantId)
                        assertEquals(reader.device.profileId, second.device.profileId)
                        if (role == "friend") {
                            admin.changeUser(active, user, "manager", id(), true)
                            assertThrows(SetupFailure::class.java) {
                                admin.inviteReader(active, id(), name, role, user, true) { fail() }
                            }
                            val updated = admin.users(active).single { it.profileId == user.profileId }
                            assertTrue(updated.accessRevision > user.accessRevision)
                            add(name, updated.role, updated)
                        }
                    }
                }
            } finally { server.stop(true) }
        }
    }

    @Test fun eachReaderRoleResumesLostAssignmentAndVerifiesOverFreshPinnedRestrictedSsh() =
        with(GateFixture(temp, binding)) {
            install()
            val grants = ConcurrentHashMap<String, GateGrant>()
            val server = restrictedServer(grants)
            try {
                val probe = Phone("Probe")
                val target = ReaderDevice(endpoint.copy(port = server.port), id(), "1-2", id(), "guest",
                    probe.request.publicData)
                val pin = assertThrows(UntrustedServer::class.java) { ReaderEnrollment(target, probe.signer).verify() }
                val origin = target.binding.copy(fingerprint = pin.fingerprint)
                fun admin(drop: Boolean = false): OwnerBootstrap {
                    val host = hostFor(null)
                    return OwnerBootstrap(GateAdmin(if (drop) DropAssignmentReply(host) else host, origin), origin)
                }
                val active = admin().use { session ->
                    val fresh = session.initialize(id(), true)
                    val first = OwnerDevice(origin, fresh.profileId, fresh.rootId, id(), newDevicePublicKey())
                    val gated = session.activate(fresh, first, true, true)
                    GateProvider.open(hostFor(first.grant), first.grant).use { assertNull(it.state.readerRole) }
                    session.enableLinks(gated, true, true)
                }
                val bytes = "Shared original".encodeToByteArray()
                val book = BookGeneration(origin.libraryId, bytes.sha(), Uuid.generateV7().toString())
                val record = EntryRecord.create(book, bytes.size.toLong(), "book.epub", "EPUB", buildJsonObject {}, 1)
                val profiles = mutableSetOf(active.profileId)
                // The manager's upload advances the revision between the original inspect and later grants.
                for (role in listOf("manager", "friend", "guest")) {
                    val phone = Phone("$role phone")
                    val request = ReaderRequest.parse(frame(phone.request::render))
                    val plan = ReaderAssignment.create(active, request, role)
                    val saved = Json.encodeToString(ReaderAssignment.serializer(), plan)
                    val fingerprint = phone.request.fingerprint
                    admin().use { session ->
                        assertThrows(IllegalArgumentException::class.java) { session.assignReader(plan, fingerprint, false) }
                        assertThrows(IllegalArgumentException::class.java) { session.assignReader(plan, "other", true) }
                        assertFalse(session.roster(active).any { it.grantId == plan.grantId })
                    }
                    val lost = assertThrows(IOException::class.java) {
                        admin(drop = true).use { it.assignReader(plan, fingerprint, true) }
                    }
                    assertEquals("Lost approval", lost.message)
                    val resumed = Json.decodeFromString(ReaderAssignment.serializer(), saved)
                    val approved = admin().use { it.assignReader(resumed, fingerprint, true) }
                    assertTrue(profiles.add(approved.profileId))
                    assertEquals(plan.device, approved)
                    assertEquals(1, managed.readLines().map { it.substringBefore(" Doxa: ") }.count { it == approved.grant.line(account.path) })
                    val device = ReaderDevice.parse(frame(approved::render), phone.request)
                    grants[device.publicData] = device.grant
                    val reader = ReaderEnrollment(device, phone.signer)
                    reader.verify()
                    val wrong = OwnerDevice(origin, device.profileId, device.rootId, device.grantId, device.publicData)
                    assertThrows(IllegalArgumentException::class.java) { OwnerEnrollment(wrong, phone.signer).verify() }
                    reader.openProvider().use { provider ->
                        assertEquals(Mode.RESTRICTED, provider.state.mode)
                        assertEquals(device.profileId, provider.state.profileId)
                        assertEquals(role, provider.state.readerRole)
                        assertTrue(device.matches(provider.state))
                        assertEquals(role != "manager", provider.readOnly)
                        assertEquals(role != "guest", provider.profileReader.canWriteReading)
                        val gate = provider as GateProvider
                        if (role == "guest") assertThrows(IllegalArgumentException::class.java) { gate.links }
                        else assertEquals(device.grantId, gate.links.devices().single().grantId)
                        if (role == "manager") gate.publish(record, id(), null, { bytes.inputStream() }) {}
                        else assertThrows(IllegalStateException::class.java) { gate.prepareRemoval(record, id(), null, 1L) }
                        val output = ByteArrayOutputStream()
                        gate.verify(gate.discover().inventory.books.getValue(book.bookHash), output)
                        assertArrayEquals(bytes, output.toByteArray())
                        val shelves = ProfileFile(ProfileKind.BOOKSHELVES)
                        if (role == "guest") assertThrows(SetupFailure::class.java) { gate.read(shelves) }
                        else {
                            assertNull(gate.read(shelves))
                            val sync = ProfileSync(gate.access) {}
                            sync.enqueue(shelves, shelfRow(origin.libraryId, role))
                            assertNull(sync.sync(gate).single().warning)
                            assertEquals(sync.local(shelves), gate.read(shelves)!!.payload)
                        }
                    }
                    if (role != "guest") linkTablet(reader, grants)
                    admin().use { session ->
                        val row = session.roster(active).single { it.grantId == plan.grantId }
                        assertEquals(role, row.role)
                        session.revoke(active, row, true)
                        assertThrows(SetupFailure::class.java) { session.assignReader(resumed, fingerprint, true) }
                        assertFalse(managed.readLines().map { it.substringBefore(" Doxa: ") }.contains(approved.grant.line(account.path)))

                        val user = session.users(active).single { it.profileId == device.profileId }
                        assertEquals(0, user.deviceCount)
                        val replacement = Phone("New phone")
                        val recovery = ReaderAssignment.recovery(active, replacement.request, user)
                        val code = replacement.request.fingerprint
                        assertThrows(IllegalArgumentException::class.java) { session.assignReader(recovery, code, true) }
                        assertThrows(IllegalArgumentException::class.java) { session.recoverReader(recovery, code, false) }
                        val savedRecovery = Json.encodeToString(ReaderAssignment.serializer(), recovery)
                        val restored = session.recoverReader(recovery, code, true)
                        assertEquals(restored, session.recoverReader(
                            Json.decodeFromString(ReaderAssignment.serializer(), savedRecovery), code, true))
                        assertEquals(device.profileId, restored.profileId)
                        assertEquals(device.role, restored.role)
                        assertNotEquals(device.grantId, restored.grantId)
                        grants[restored.publicData] = restored.grant
                        assertEquals(restored, ReaderEnrollment(restored, replacement.signer).verify())

                        // Existing user can add another device without retiring the current one.
                        val tablet = Phone("Library tablet")
                        val current = session.users(active).single { it.profileId == restored.profileId }
                        val secondPlan = ReaderAssignment.recovery(active, tablet.request, current)
                        val second = session.recoverReader(secondPlan, tablet.request.fingerprint, true)
                        assertEquals(restored.profileId, second.profileId)
                        assertEquals(restored.accessRevision, second.accessRevision)
                        assertEquals(restored.role, second.role)
                        assertNotEquals(restored.grantId, second.grantId)
                        grants[second.publicData] = second.grant
                        assertEquals(second, ReaderEnrollment(second, tablet.signer).verify())
                        assertEquals(restored, ReaderEnrollment(restored, replacement.signer).verify())
                        assertEquals(2, session.users(active).single { it.profileId == restored.profileId }.deviceCount)
                    }
                }
            } finally { server.stop(true) }
        }
}
