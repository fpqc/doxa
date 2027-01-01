package io.github.fpqc.doxa.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReaderMotionPolicyTest {
    @Test
    fun `reduced motion disables requested transitions`() {
        val policy = ReaderMotionPolicy(reduceMotion = true)

        assertFalse(policy.animationsEnabled)
        assertFalse(policy.shouldAnimate(requested = true))
        assertTrue(policy.shouldAnimate(requested = false).not())
        assertEquals(0, policy.durationMillis(700))
    }

    @Test
    fun `normal motion preserves user animation preference`() {
        val policy = ReaderMotionPolicy(reduceMotion = false)

        assertTrue(policy.animationsEnabled)
        assertTrue(policy.shouldAnimate(requested = true))
        assertFalse(policy.shouldAnimate(requested = false))
        assertEquals(700, policy.durationMillis(700))
    }
}
