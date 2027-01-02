package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.deviceFingerprint
import io.github.fpqc.doxa.cloudlibrary.v4.installPasswordKey
import io.github.fpqc.doxa.cloudlibrary.v4.retireOwnerLogin
import io.github.fpqc.doxa.cloudlibrary.v4.SetupKeyReview
import io.github.fpqc.doxa.cloudlibrary.v4.inspectSetupLine
import io.github.fpqc.doxa.cloudlibrary.v4.removeSetupLine
import io.github.fpqc.doxa.cloudlibrary.v4.setupBlob
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

private const val TIMEOUT = 20000
internal const val FULL_ACCESS_PROOF = "printf '%s\\n' doxa-full-access-v1"

data class SshAddress(val host: String, val port: Int) {
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it.isISOControl() || it in "/@|" })
        require(port in 1..65535)
    }
}

/** A network route never replaces the pinned identity, key alias or library binding. */
data class VerifiedRoute(val address: SshAddress, val fingerprint: String)

object SshRoutes {
    private val routes = java.util.concurrent.ConcurrentHashMap<String, VerifiedRoute>()
    fun key(host: String, port: Int, user: String, pin: String) =
        listOf(host, port.toString(), user, pin).joinToString("") { "${it.length}:$it" }.encodeToByteArray().sha()

    fun clear() = routes.clear()
    fun restore(key: String, route: VerifiedRoute) { routes[key] = route }
    fun lookup(host: String, port: Int, user: String, pin: String): VerifiedRoute =
        routes[key(host, port, user, pin)] ?: VerifiedRoute(SshAddress(host, port), pin)

    fun verify(address: SshAddress, user: String, expected: String) {
        val probe = SftpLibrary(address.host, address.port, user, "/", null, "")
        try {
            probe.prepareRemote(HelperBundle { error("No assets during host check") }, TransferQueue()).close()
            error("Expected host key check")
        } catch (e: UntrustedServer) {
            if (e.fingerprint != expected) throw e
        }
    }
}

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
    fun prepareRemote(bundle: HelperBundle, queue: TransferQueue,
                      libraryId: String = UUID.randomUUID().toString(),
                      requireCredential: Boolean = false): RemoteSetup {
        val ssh = authenticate(requireCredential)
        try {
            val remote = JschHost(ssh)
            val root = if (folder == HOME_LIBRARY) safePath(remote.home.trimEnd('/') + "/Library") else folder
            val binding = Binding(host, port, user, requireNotNull(pin), root, libraryId)
            return RemoteSetup(remote, bundle, binding, queue)
        } catch (e: Throwable) {
            ssh.disconnect()
            throw e
        }
    }

    /**
     * Authorize a public line only after a fresh login with the password or a different setup key.
     * This session never inspects a library, runs a gate command or returns to a provider.
     */
    fun installFullAccessKey(id: String, publicData: String, approvedFingerprint: String,
                             confirmed: Boolean, exclusive: Boolean, bundle: HelperBundle,
                             installApproved: Boolean, guard: () -> Unit) {
        require(confirmed && exclusive && pin != null && privateKey == null && ((signer != null) xor password.isNotEmpty()))
        if (signer != null) require(!signer.identity().publicKeyBlob.contentEquals(Base64.getDecoder().decode(publicData)))
        require(uuidName.matches(id) && id[14] == '4' && deviceFingerprint(publicData) == approvedFingerprint)
        guard()
        JschHost(authenticate(requireCredential = true)).use { session ->
            guard()
            session.installPasswordKey(session.keyTool(bundle, installApproved), id, publicData, guard)
        }
    }

    /**
     * For a locally generated Owner credential only. The caller checks generation provenance
     * and retains the local key until the server acknowledges removal of its exact public line.
     * A promoted reading device uses its grant ID in the tag instead of the Owner key ID.
     */
    fun removeGeneratedOwnerKey(keyId: String, requestedBy: String?, publicData: String,
                                approvedFingerprint: String, confirmed: Boolean, exclusive: Boolean,
                                bundle: HelperBundle, installApproved: Boolean, guard: () -> Unit) {
        require(confirmed && exclusive && pin != null && signer != null && privateKey == null && password.isEmpty())
        require(uuidName.matches(keyId) && keyId[14] == '4')
        require(requestedBy == null || (uuidName.matches(requestedBy) && requestedBy[14] == '4'))
        require(deviceFingerprint(publicData) == approvedFingerprint)
        withOwnerLogin(publicData, guard) { session ->
            session.retireOwnerLogin(session.keyTool(bundle, installApproved), keyId, requestedBy, publicData, guard)
        }
    }

    /** Only an independent generated Owner login may review the old setup key, never the bootstrap session. */
    fun inspectSetupKey(keyId: String, publicData: String, setupPublicData: String, bundle: HelperBundle,
                        installApproved: Boolean, guard: () -> Unit): SetupKeyReview {
        require(uuidName.matches(keyId) && keyId[14] == '4')
        deviceFingerprint(publicData)
        val setup = setupBlob(setupPublicData)
        require(!setup.contentEquals(Base64.getDecoder().decode(publicData)))
        return withOwnerLogin(publicData, guard) { session ->
            val tool = session.keyTool(bundle, installApproved)
            guard()
            val (digest, comment) = session.inspectSetupLine(tool, keyId, publicData, setupPublicData)
            SetupKeyReview(host, port, user, requireNotNull(pin), keyId, publicData, setupPublicData, digest, comment)
        }
    }

    /** A pinned fresh sign-in, followed by a locked recheck of the exact line shown to the user. */
    fun removeSetupKey(review: SetupKeyReview, confirmed: Boolean, exclusive: Boolean,
                       bundle: HelperBundle, installApproved: Boolean, guard: () -> Unit) {
        require(confirmed && exclusive && review.host == host && review.port == port &&
            review.user == user && review.pin == pin)
        withOwnerLogin(review.publicData, guard) { session ->
            session.removeSetupLine(session.keyTool(bundle, installApproved), review, guard)
        }
    }

    private fun <T> withOwnerLogin(publicData: String, guard: () -> Unit, action: (Host) -> T): T {
        require(pin != null && signer != null && privateKey == null && password.isEmpty())
        require(signer.identity().publicKeyBlob.contentEquals(Base64.getDecoder().decode(publicData)))
        guard()
        val ssh = try {
            authenticate(requireCredential = true)
        } catch (e: UntrustedServer) {
            throw e
        } catch (e: SetupFailure) {
            throw e
        } catch (_: Exception) {
            throw SetupFailure("Could not sign in with this Owner key. Check the connection and confirm the key in authorized_keys.")
        }
        return JschHost(ssh).use { session ->
            guard()
            action(session)
        }
    }

    /** Opening a provider or logging in with a password is never proof of this key. */
    fun verifyFullAccessKey() {
        require(pin != null && signer != null && privateKey == null && password.isEmpty())
        try {
            JschHost(authenticate(requireCredential = true)).use { session ->
                session.execute(FULL_ACCESS_PROOF, byteArrayOf().inputStream()) { reply ->
                    check(reply.bounded(32).decodeToString() == "doxa-full-access-v1\n")
                }
            }
        } catch (e: UntrustedServer) {
            throw e
        } catch (e: Exception) {
            throw SetupFailure("Couldn’t verify Full access. Check the saved public line and SSH command access, then retry with this key.")
        }
    }

    private fun authenticate(requireCredential: Boolean): Session {
        if (requireCredential) {
            require(pin != null && privateKey == null && ((signer != null) xor password.isNotEmpty()))
        }
        val route = pin?.let { SshRoutes.lookup(host, port, user, it) }
        val client = JSch()
        var refused: String? = null
        client.hostKeyRepository = object : HostKeyRepository by client.hostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val hash = MessageDigest.getInstance("SHA-256").digest(key)
                val actual = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
                if (route?.fingerprint == actual) return HostKeyRepository.OK
                refused = actual
                return HostKeyRepository.CHANGED
            }
        }
        val session = client.getSession(user, route?.address?.host ?: host, route?.address?.port ?: port)
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            // A server can accept the initial SSH "none" request. For installation and
            // verification require that JSch actually used the chosen credential.
            var used = false
            if (signer != null) {
                session.setConfig("PreferredAuthentications", "publickey")
                val key = signer.identity()
                val checked = if (!requireCredential) key else object : Identity by key {
                    override fun getSignature(data: ByteArray) =
                        key.getSignature(data).also { used = it != null }
                    override fun getSignature(data: ByteArray, algorithm: String) =
                        key.getSignature(data, algorithm).also { used = it != null }
                }
                client.addIdentity(checked, null)
            } else if (privateKey == null) {
                session.setConfig("PreferredAuthentications", "password")
                if (!requireCredential) session.setPassword(password.encodeToByteArray())
                else session.userInfo = object : UserInfo {
                    override fun promptPassword(message: String?) = !used
                    override fun getPassword() = this@SftpLibrary.password.also { used = true }
                    override fun promptYesNo(message: String?) = false
                    override fun promptPassphrase(message: String?) = false
                    override fun getPassphrase(): String? = null
                    override fun showMessage(message: String?) = Unit
                }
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
            session.userInfo = null
            if (requireCredential && !used)
                throw SetupFailure("The server didn’t request this credential. Check its SSH authentication settings.")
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
