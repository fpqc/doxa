package io.github.fpqc.doxa.shared.ios

import io.github.fpqc.doxa.shared.ui.iosReaderMotionPolicy
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReaderMotionPolicyIosTest {
    @Test
    fun `reduce motion accessibility flag disables transitions`() {
        assertTrue(iosReaderMotionPolicy(reduceMotionEnabled = true).reduceMotion)
    }

    @Test
    fun `normal accessibility setting preserves transitions`() {
        assertFalse(iosReaderMotionPolicy(reduceMotionEnabled = false).reduceMotion)
    }
}
