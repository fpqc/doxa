package io.github.fpqc.doxa.paginatedreader

import androidx.test.platform.app.InstrumentationRegistry
import io.github.fpqc.doxa.paginatedreader.data.WorkerMathStartup
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerMathRenderTest {
    @Test fun proseThenMathMLAndLegacyTeX() = runBlocking {
        val renderer = MathMLRenderer(InstrumentationRegistry.getInstrumentation().targetContext)
        var starts = 0
        val math = WorkerMathStartup {
            starts++
            renderer.awaitReady()
        }
        try {
            math.prepare(false, false)
            assertEquals(0, starts)
            withTimeout(30_000) {
                math.prepare(true, false)
                val result = renderer.render(
                    "<math xmlns='http://www.w3.org/1998/Math/MathML'><mi>x</mi></math>", "x"
                )
                assertTrue(result is RenderResult.Success && result.svg.contains("<svg"))
                math.prepare(false, true)
                val tex = renderer.renderTeX("x^2", true, "x squared")
                assertTrue(tex is RenderResult.Success && tex.svg.contains("<svg"))
            }
            assertEquals(1, starts)
        } finally {
            renderer.destroy()
        }
    }
}
