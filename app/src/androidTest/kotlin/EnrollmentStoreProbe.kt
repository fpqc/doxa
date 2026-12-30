package io.github.fpqc.doxa

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import org.junit.Assert.assertEquals

// A rejection is expected only if a separate key of the same type confirms software storage.
// Hardware-capable targets must still run the full enrollment and recovery assertions.
internal fun assertSoftwareEnrollmentStore(store: KeyStore) {
    val alias = "doxa.enrollment.probe." + UUID.randomUUID()
    check(!store.containsAlias(alias))
    val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        .setDigests(KeyProperties.DIGEST_SHA256)
        .build()
    try {
        val pair = KeyPairGenerator.getInstance("EC", "AndroidKeyStore")
            .apply { initialize(spec) }.generateKeyPair()
        val info = KeyFactory.getInstance("EC", "AndroidKeyStore")
            .getKeySpec(pair.private, KeyInfo::class.java)
        assertEquals(KeyProperties.SECURITY_LEVEL_SOFTWARE, info.securityLevel)
    } finally {
        store.deleteEntry(alias)
    }
}
