package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v3.Binding
import io.github.fpqc.doxa.cloudlibrary.v3.ConnectionState
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class CloudServerTest : CloudTextFixture() {
    private fun id() = UUID.randomUUID().toString()
    private val endpoint = Binding("books.example", 22, "reader", "SHA256:test", "/books", id())
    private val gate = ConnectionState(endpoint, Mode.RESTRICTED, rootId = "1-2", profileKey = "a".repeat(64),
        profileId = id(), grantId = id(), grantFingerprint = "SHA256:device")

    @Test fun onlyTheCurrentHelperIsConfirmed() {
        val checks = cloudServerChecks(gate, gate)
        assertEquals(5, checks.size)
        assertEquals(ServerLight.CONFIRMED, checks.first().light)
        assertEquals(ServerLight.NEUTRAL, checks[1].light)
        assertTrue(checks.drop(2).all { it.light == ServerLight.UNKNOWN })
        assertTrue(checks.all { it.label.isNotBlank() && it.value.isNotBlank() && it.evidence.isNotBlank() })
    }

    @Test fun cachedOrReplacedSessionsCannotKeepGreenLights() {
        for (other in listOf(null, gate.copy(rootId = "1-3"), gate.copy(grantId = id()),
            gate.copy(binding = endpoint.copy(host = "other.example")), gate.copy(profileKey = "b".repeat(64)))) {
            assertFalse(cloudServerChecks(gate, other).any { it.light == ServerLight.CONFIRMED })
        }
    }

    @Test fun personalSftpAndIncompleteOrReaderSessionsDoNotConfirmAGate() {
        for (state in listOf(gate.copy(readerRole = "manager"), gate.copy(grantId = null),
            gate.copy(rootId = null), ConnectionState(endpoint, Mode.SFTP), gate.copy(mode = Mode.SFTP))) {
            assertFalse(cloudServerChecks(state, state).any { it.light == ServerLight.CONFIRMED })
        }
    }
}
