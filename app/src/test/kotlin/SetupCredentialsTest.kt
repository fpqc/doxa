package io.github.fpqc.doxa

import org.junit.Assert.*
import org.junit.Test

class SetupCredentialsTest {
    @Test fun dismissalWipesTheFileAndIgnoresDelayedAuthentication() {
        val form = SetupCredentials(true)
        val bytes = byteArrayOf(1, 2, 3)
        form.privateKey = bytes
        form.password = "passphrase"
        form.rememberFile = true
        form.dispose()
        assertArrayEquals(ByteArray(3), bytes)
        assertNull(form.privateKey)
        assertEquals("", form.password)
        assertFalse(form.rememberFile)
        form.paste = true
        form.useSetupKey { fail("closed form supplied a key") }
    }

    @Test fun failingHandoffStillErasesPastedBytes() {
        val form = SetupCredentials(true)
        form.paste = true
        form.pasted = "example"
        lateinit var bytes: ByteArray
        assertThrows(IllegalStateException::class.java) {
            form.useSetupKey {
                bytes = it
                error("setup interrupted")
            }
        }
        assertArrayEquals(ByteArray(7), bytes)
        assertEquals("", form.pasted)
    }
}
