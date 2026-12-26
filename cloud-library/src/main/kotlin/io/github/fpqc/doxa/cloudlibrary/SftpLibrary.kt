package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

private const val TIMEOUT = 20000

class UntrustedServer(val fingerprint: String) : IOException("Verify the server key")

/** Reject unrecognized keys during key exchange, before sending authentication data. */
class SftpLibrary(
    private val host: String, private val port: Int, private val user: String,
    private val folder: String, private val pin: String?, private val password: String, private val privateKey: ByteArray? = null,
) {
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it in "/@" })
        require(port in 1..65535 && user.isNotBlank())
        require(folder.startsWith('/') && folder.split('/').none { it == ".." })
        require(folder.none { it.isISOControl() || it in "*?\\" })
    }

    /** This path must never construct a legacy connection or open a subsystem on a forced key. */
    fun prepareRemote(bundle: HelperBundle, queue: TransferQueue, prior: ConnectionState? = null,
                      libraryId: String = prior?.binding?.libraryId ?: UUID.randomUUID().toString()): RemoteSetup {
        val ssh = authenticate()
        try {
            val binding = Binding(host, port, user, requireNotNull(pin), folder, libraryId)
            return RemoteSetup(JschHost(ssh), bundle, binding, prior, queue)
        } catch (e: Throwable) {
            ssh.disconnect()
            throw e
        }
    }

    private fun authenticate(): Session {
        val client = JSch()
        var refused: String? = null
        client.hostKeyRepository = object : HostKeyRepository by client.hostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val hash = MessageDigest.getInstance("SHA-256").digest(key)
                val actual = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
                if (pin == actual) return HostKeyRepository.OK
                refused = actual
                return HostKeyRepository.CHANGED
            }
        }
        val session = client.getSession(user, host, port)
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            if (privateKey == null) {
                session.setConfig("PreferredAuthentications", "password")
                session.setPassword(password.encodeToByteArray())
            } else {
                session.setConfig("PreferredAuthentications", "publickey")
                val bytes = privateKey.copyOf()
                val passphrase = password.takeIf { it.isNotEmpty() }?.encodeToByteArray()
                try {
                    client.addIdentity("Cloud Library", bytes, null, passphrase)
                } finally {
                    bytes.fill(0)
                    passphrase?.fill(0)
                }
            }
            session.timeout = TIMEOUT
            try {
                session.connect(TIMEOUT)
            } catch (e: JSchException) {
                refused?.let { throw UntrustedServer(it) }
                throw e
            }
            session.serverAliveInterval = 15_000
            session.serverAliveCountMax = 2
            return session
        } catch (e: Throwable) {
            session.disconnect()
            throw e
        }
    }
}
