package io.github.fpqc.doxa.opds

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.security.KeyStore
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class OpdsCipherTest {
    @Test fun upgradesAndReopensWithoutReplacingLostKeys() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "doxa-test-" + UUID.randomUUID()
        val prefs = app.getSharedPreferences(alias, Context.MODE_PRIVATE)
        val key = "opds_catalogs_json"
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            val legacy = """[{"id":"abc","title":"Test","url":"https://example.org/?token=private","username":"reader","password":"secret"}]"""
            assertTrue(prefs.edit().putString(key, legacy).commit())
            val cipher = OpdsCipher(alias)
            OpdsCatalogStore(prefs, cipher).migrateIfPresent()
            val sealedValue = requireNotNull(prefs.getString(key, null))
            assertTrue(sealedValue.startsWith("sealed:"))
            assertFalse(sealedValue.contains("secret") || sealedValue.contains("example.org"))
            val reopened = OpdsCatalogStore(prefs, OpdsCipher(alias)).load().single()
            assertEquals("secret", reopened.password)
            assertEquals("abc", reopened.id)
            assertEquals("https://example.org/?token=private", reopened.url)
            val link = cipher.seal("signed page", "book")
            assertNotEquals(link, cipher.seal("signed page", "book"))
            assertTrue(runCatching { cipher.open(link, "another book") }.isFailure)
            assertEquals("signed page", OpdsCipher(alias).open(link, "book"))
            keys.deleteEntry(alias)
            val failure = runCatching { OpdsCatalogStore(prefs, cipher).load() }.exceptionOrNull()
            assertTrue(failure is CatalogStorageFailure)
            assertFalse(keys.containsAlias(alias))
            assertEquals(sealedValue, prefs.getString(key, null))
        } finally {
            app.deleteSharedPreferences(alias)
            keys.deleteEntry(alias)
        }
    }
}
