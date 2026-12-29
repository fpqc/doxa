package io.github.fpqc.doxa.cloudlibrary

import com.jcraft.jsch.Identity
import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure
import io.github.fpqc.doxa.cloudlibrary.v4.AdministratorRequest
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerKeyReply
import java.io.*
import java.math.BigInteger
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import org.bouncycastle.asn1.*
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

// The certificate satisfies AndroidKeyStore's PrivateKeyEntry contract. SSH
// authenticates the raw public key, never this self-signed certificate.
class ImportedIdentity(val key: PrivateKey, val certificate: X509Certificate, val blob: ByteArray)

private class TemporaryPem : ByteArrayOutputStream() {
    fun readPair() = try {
        PEMParser(ByteArrayInputStream(buf, 0, count).reader()).use {
            JcaPEMKeyConverter().getKeyPair(it.readObject() as PEMKeyPair)
        }
    } finally { buf.fill(0) }
}

fun importSshIdentity(source: ByteArray, passphrase: String): ImportedIdentity? {
    val bytes = source.copyOf()
    val pass = passphrase.encodeToByteArray()
    try {
        val key = try { KeyPair.load(JSch(), bytes, null) }
            catch (_: Exception) { throw SetupFailure("Can't read this SSH key. Choose a supported private key, not a .pub file.") }
        try {
            if (key.isEncrypted && pass.isEmpty()) throw SetupFailure("This SSH key needs its passphrase. Enter it below.")
            if (key.isEncrypted && !key.decrypt(pass)) throw SetupFailure("Couldn't unlock the SSH key. Check the passphrase or key format.")
            val algorithm = when (key.keyType) {
                KeyPair.RSA -> "SHA256withRSA"
                KeyPair.ECDSA -> if (key.keySize == 256) "SHA256withECDSA" else return null
                else -> return null
            }
            val pair = TemporaryPem().also { key.writePrivateKey(it) }.readPair()
            val name = X500Name("CN=Doxa SSH")
            val cert = JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(0), Date(4102444800000L),
                name, pair.public).build(JcaContentSignerBuilder(algorithm).build(pair.private))
            val parsed = CertificateFactory.getInstance("X.509").generateCertificate(cert.encoded.inputStream()) as X509Certificate
            return ImportedIdentity(pair.private, parsed, key.publicKeyBlob)
        } finally { key.dispose() }
    } catch (e: SetupFailure) { throw e }
      catch (_: Exception) { throw SetupFailure("Couldn't import this SSH key. Check its format and passphrase.") }
    finally { bytes.fill(0); pass.fill(0) }
}

class SshSigner(
    private val handle: PrivateKey,
    private val blob: ByteArray,
    private val authorize: () -> Unit = {},
) {
    internal fun signAdministratorRequest(claim: AdministratorRequest.Claim) =
        signProof(claim.device.publicData, claim.signingInput())

    internal fun signOwnerKeyReply(claim: OwnerKeyReply.Claim) =
        signProof(claim.publicData, claim.signingInput())

    private fun signProof(publicData: String, input: ByteArray): ByteArray {
        require(blob.contentEquals(java.util.Base64.getDecoder().decode(publicData)))
        return Signature.getInstance("SHA256withECDSA").run {
            authorize()
            initSign(handle)
            update(input)
            sign()
        }
    }

    internal fun identity() = object : Identity {
        override fun getName() = "Cloud Library"
        override fun getAlgName() = if (handle.algorithm == "RSA") "ssh-rsa" else "ecdsa-sha2-nistp256"
        override fun isEncrypted() = false
        override fun setPassphrase(pass: ByteArray?) = true
        override fun clear() = Unit
        override fun getPublicKeyBlob() = blob.copyOf()
        override fun getSignature(data: ByteArray) = getSignature(data, algName)
        override fun getSignature(data: ByteArray, algorithm: String): ByteArray? {
            val jca = when (algorithm) {
                "rsa-sha2-256" -> "SHA256withRSA"
                "rsa-sha2-512" -> "SHA512withRSA"
                "ecdsa-sha2-nistp256" -> "SHA256withECDSA"
                else -> return null
            }
            val signature = Signature.getInstance(jca).run {
                authorize()
                initSign(handle)
                update(data)
                sign()
            }
            val raw = if (handle.algorithm == "RSA") signature else {
                val pair = ASN1Sequence.getInstance(signature)
                fields(*Array(2) { ASN1Integer.getInstance(pair.getObjectAt(it)).value.toByteArray() })
            }
            return fields(algorithm.encodeToByteArray(), raw)
        }
    }

    private fun fields(vararg values: ByteArray) = ByteArrayOutputStream().also { out ->
        DataOutputStream(out).use { for (value in values) { it.writeInt(value.size); it.write(value) } }
    }.toByteArray()
}
