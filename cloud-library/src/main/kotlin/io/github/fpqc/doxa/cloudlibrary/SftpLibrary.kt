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
    private val signer: SshSigner? = null,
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
            if (signer != null) {
                session.setConfig("PreferredAuthentications", "publickey")
                client.addIdentity(signer.identity(), null)
            } else if (privateKey == null) {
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
            // The authenticated session must not retain an import-time private key.
            client.removeAllIdentity()
            session.serverAliveInterval = 15_000
            session.serverAliveCountMax = 2
            return session
        } catch (e: Throwable) {
            session.disconnect()
            throw e
        }
    }
}

fun cloudLoginFailure(error: Exception, usingKey: Boolean, device: Boolean = false): String {
    val causes = generateSequence<Throwable>(error) { it.cause }.take(8).toList()
    return when {
        error is UntrustedServer -> "Server fingerprint changed. Verify the host key before reconnecting."
        error is SetupFailure -> error.reason
        causes.any { it is java.net.UnknownHostException } -> "Can't find the server. Check its host name and network."
        causes.any { it is java.net.SocketTimeoutException } -> "SSH timed out. Check the server address and network."
        causes.any { it is java.net.ConnectException } -> "Can't connect to the SSH port. Check the port and whether the server is running."
        causes.any { it is java.net.NoRouteToHostException } -> "No network route to this server. Check Wi-Fi or VPN."
        error is SftpException && error.id == ChannelSftp.SSH_FX_PERMISSION_DENIED ->
            "SSH connected. Access to the remote folder was denied."
        error is SftpException && error.id == ChannelSftp.SSH_FX_NO_SUCH_FILE ->
            "SSH connected. Check that the absolute library folder exists."
        causes.any { it is java.security.InvalidKeyException } ->
            if (device) "Android couldn’t sign with this device key. Forget it and link the device again."
            else "Android couldn't sign with this key. Clear saved sign-in and choose the private key again."
        error is JSchException && error.message.orEmpty().contains("Auth fail", ignoreCase = true) ->
            if (device) "Server rejected this device. Check the device line in authorized_keys or enroll a new key."
            else if (usingKey) "SSH key sign-in failed. Check the username and authorized public key, or choose another private key."
            else "Password sign-in failed. Check the username and password, or choose SSH key."
        error is JSchException -> "SSH negotiation failed. Check the server, port and supported authentication methods."
        error is IllegalArgumentException -> "Check the host, port, username and absolute folder path."
        else -> "Could not open Cloud Library. Check the connection and access to the library folder."
    }
}
