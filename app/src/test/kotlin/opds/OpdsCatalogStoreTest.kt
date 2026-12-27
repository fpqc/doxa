package io.github.fpqc.doxa.opds

import android.content.Context
import android.content.SharedPreferences
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

internal class TestCatalogCryptor : OpdsCryptor {
    private val data = mutableMapOf<Pair<String, String>, String>()
    var corrupt = false

    override fun seal(plaintext: String, aad: String): String =
        UUID.randomUUID().toString().also { data[it to aad] = plaintext }

    override fun open(envelope: String, aad: String): String =
        if (corrupt) "wrong" else data.getValue(envelope to aad)
}

@RunWith(RobolectricTestRunner::class)
class OpdsCatalogStoreTest {
    private val key = "opds_catalogs_json"
    private val row = """{"id":"stable","title":"Test","url":"https://example.org/?token=secret","username":"reader","password":"password"}"""
    private val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("fixture", Context.MODE_PRIVATE)
    private val cipher = TestCatalogCryptor()
    private val store = OpdsCatalogStore(prefs, cipher)

    @Test fun startupDoesNotSeedAndUpgradePreservesCredentialsAndLocation() {
        store.migrateIfPresent()
        assertFalse(prefs.contains(key))
        prefs.edit().putString(key, "[$row]").putString("opds_download_location_json", "chosen").commit()
        store.migrateIfPresent()
        val protectedData = prefs.getString(key, null)!!
        for (value in listOf("secret", "reader", "password", "example.org")) assertFalse(protectedData.contains(value))
        val reopened = OpdsCatalogStore(prefs, cipher).load().single()
        assertEquals("stable", reopened.id)
        assertEquals("reader", reopened.username)
        assertEquals("password", reopened.password)
        assertEquals("https://example.org/?token=secret", reopened.url)
        assertEquals("chosen", prefs.getString("opds_download_location_json", null))
        assertEquals(protectedData, prefs.getString(key, null))
    }

    @Test fun malformedPartialDuplicatesAndUnknownEnvelopesNeverReseedOrAllowEdits() {
        for (bad in listOf("", "[$row,{}]", "[$row,$row]", "sealed:unknown", "[$row", row)) {
            prefs.edit().putString(key, bad).commit()
            assertThrows(CatalogStorageFailure::class.java) { store.update { emptyList() } }
            assertEquals(bad, prefs.getString(key, null))
        }
        prefs.edit().putString(key, "[]").commit()
        assertTrue(store.load().isEmpty())
    }

    @Test fun verificationFailureAndLostKeyLeaveOriginalAvailableForRetry() {
        prefs.edit().putString(key, "[$row]").commit()
        cipher.corrupt = true
        assertThrows(CatalogStorageFailure::class.java) { store.load() }
        assertEquals("[$row]", prefs.getString(key, null))
        cipher.corrupt = false
        val saved = store.load()
        val protectedData = prefs.getString(key, null)
        val wrongKey = OpdsCatalogStore(prefs, TestCatalogCryptor())
        assertThrows(CatalogStorageFailure::class.java) { wrongKey.update { emptyList() } }
        assertEquals(protectedData, prefs.getString(key, null))
        assertEquals(saved, store.load())
    }

    @Test fun failedDiskCommitRestoresPreviousInMemoryValue() {
        prefs.edit().putString(key, "[$row]").commit()
        val failing = object : SharedPreferences by prefs {
            override fun edit(): SharedPreferences.Editor {
                val editor = prefs.edit()
                return object : SharedPreferences.Editor by editor {
                    override fun putString(k: String?, value: String?): SharedPreferences.Editor = apply { editor.putString(k, value) }
                    override fun commit(): Boolean { editor.commit(); return false }
                }
            }
        }
        assertThrows(CatalogStorageFailure::class.java) { OpdsCatalogStore(failing, cipher).load() }
        assertEquals("[$row]", prefs.getString(key, null))
        assertEquals("stable", store.load().single().id)
    }
}
