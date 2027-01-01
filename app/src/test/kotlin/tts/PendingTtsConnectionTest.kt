package io.github.fpqc.doxa.tts

import java.util.concurrent.FutureTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingTtsConnectionTest {
    private val pending = PendingTtsConnection<FutureTask<String>, String>()

    private fun request(args: String? = null, fail: Boolean = false) =
        requireNotNull(pending.request(args) {
            FutureTask<String> { if (fail) error("unavailable") else "connected" }
        })

    @Test fun failedStartDoesNotReplayOnPassiveReconnect() {
        val failed = request("old", fail = true)
        failed.run()
        pending.finish(failed)
        val observer = request()
        observer.run()
        assertNull(pending.finish(observer))
    }

    @Test fun retryBeforeFailureCallbackBelongsOnlyToTheNewAttempt() {
        val failed = request("old", fail = true)
        failed.run()
        val retry = request("retry")
        assertNull(pending.finish(failed))
        assertSame(retry, pending.future)
        retry.run()
        assertEquals("retry", pending.finish(retry))
        assertNull(pending.finish(retry))
    }

    @Test fun passiveBindingCanBecomeExplicitAndLatestPressWinsUntilSuccessIsDelivered() {
        val binding = request()
        assertNull(pending.request("first") { error("duplicate bind") })
        binding.run()
        assertNull(pending.request("second") { error("duplicate bind") })
        assertNull(pending.request(null) { error("duplicate bind") })
        assertEquals("second", pending.finish(binding))
    }

    @Test fun cancellationAndLateCallbacksCannotConsumeReplacement() {
        val stopped = request("stop")
        pending.cancel()
        assertTrue(stopped.isCancelled)
        assertNull(pending.start)
        val cancelled = request("old")
        cancelled.cancel(true)
        val replacement = request("new")
        pending.finish(stopped)
        pending.finish(cancelled)
        assertEquals("new", pending.finish(replacement))
    }

    @Test fun releaseDisownsCompletedConnectionBeforeCallback() {
        val future = request("abandoned")
        future.run()
        pending.cancel()
        assertNull(pending.future)
        assertNull(pending.start)
        assertNull(pending.finish(future))
    }
}
