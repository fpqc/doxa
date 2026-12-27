package io.github.fpqc.doxa.opds

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface OpdsCryptor {
    fun seal(plaintext: String, aad: String): String
    fun open(envelope: String, aad: String): String
}

internal class OpdsCipher(private val alias: String) : OpdsCryptor {
    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val VERSION = "v1."
        val keyLock = Any()
    }

    private fun key(create: Boolean): SecretKey = synchronized(keyLock) {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        if (store.containsAlias(alias)) return@synchronized store.getKey(alias, null) as SecretKey
        check(create)
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    override fun seal(plaintext: String, aad: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(aad.encodeToByteArray())
        val iv = cipher.iv
        check(iv.size == IV_SIZE)
        return VERSION + Base64.getEncoder().encodeToString(iv + cipher.doFinal(plaintext.encodeToByteArray()))
    }

    override fun open(envelope: String, aad: String): String {
        require(envelope.startsWith(VERSION))
        val bytes = Base64.getDecoder().decode(envelope.substring(VERSION.length))
        require(bytes.size >= IV_SIZE + TAG_BITS / 8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(TAG_BITS, bytes, 0, IV_SIZE))
        cipher.updateAAD(aad.encodeToByteArray())
        return cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString(throwOnInvalidSequence = true)
    }
}
