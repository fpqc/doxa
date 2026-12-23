package io.github.fpqc.doxa.paginatedreader

import android.os.Debug
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.Choreographer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.fpqc.doxa.epubreader.PaginatedJump
import io.github.fpqc.doxa.epubreader.ReaderExperiments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Debug source set only. Presentation must be joined to a compositor trace externally. */
internal object RenderComparison {
    private var repetitions by mutableIntStateOf(0)

    @Composable
    fun controls() {
        Text("Next paginated book · A/B " + when (repetitions) {
            0 -> "off"
            else -> "$repetitions turns per path"
        }, Modifier.fillMaxWidth().clickable {
            repetitions = when (repetitions) { 0 -> 12; 12 -> 300; else -> 0 }
        }.padding(vertical = 14.dp))
    }

    private suspend fun tick(): Long = suspendCancellableCoroutine { c ->
        val clock = Choreographer.getInstance()
        val callback = Choreographer.FrameCallback { c.resumeWith(Result.success(it)) }
        c.invokeOnCancellation { clock.removeFrameCallback(callback) }
        clock.postFrameCallback(callback)
    }

    @Composable
    fun run(paginator: BookPaginator, state: PagerState, jump: PaginatedJump, duration: Int) {
        val context = LocalContext.current
        if (repetitions == 0) return
        LaunchedEffect(paginator, state, jump) {
            val count = repetitions
            if (!ReaderExperiments.composeContent) {
                repetitions = 0
                return@LaunchedEffect
            }
            var start = -1
            val failures = ReaderExperiments.fallbackCount
            val output = StringBuilder("path,turn,target,commandNs,phaseNs,logicalEndNs,uiCpuNs,processCpuMs,pssKiB,fallbacks,staleCursor,pageBuffers,rgbaBytes,preparedBefore,preparedAfter,obsoleteWrites\n")
            suspend fun settle() = withTimeout(120_000L) {
                while (!paginator.measurementIdle() || state.isScrollInProgress || state.pageCount < 2) delay(100)
            }
            try {
                settle()
                delay(750)
                settle()
                start = state.currentPage
                val step = if (start + 1 < state.pageCount) 1 else -1
                val size = state.pageCount
                val generation = paginator.generation
                for (resident in listOf(false, true)) {
                    ReaderExperiments.composeContent = resident
                    withTimeout(5000) {
                        do { tick() } while ((jump.motion != null) != resident)
                    }
                    delay(500)
                    val path = if (resident) "resident" else "standard"
                    for (turn in -2 until count) {
                        settle()
                        check(state.pageCount == size && paginator.generation == generation) { "Layout changed" }
                        check(failures == ReaderExperiments.fallbackCount) { "Renderer fallback" }
                        val target = if (turn % 2 == 0) start + step else start
                        val before = jump.motion?.sample(target)
                        val vsync = tick()
                        val cpu = Debug.threadCpuTimeNanos()
                        val process = android.os.Process.getElapsedCpuTime()
                        val command = System.nanoTime()
                        Trace.beginSection("DoxaAB.$path.$turn")
                        Trace.endSection()
                        if (!jump.present(target, duration)) {
                            if (duration == 0) state.scrollToPage(target)
                            else state.animateScrollToPage(target, animationSpec = androidx.compose.animation.core.tween(duration))
                        }
                        val end = System.nanoTime()
                        val ui = Debug.threadCpuTimeNanos() - cpu
                        val total = android.os.Process.getElapsedCpuTime() - process
                        delay(300)
                        val stale = state.currentPage != target || state.settledPage != target
                        check(ReaderExperiments.fallbackCount == failures && !stale) { "Unsettled or failed turn $turn" }
                        if (turn >= 0) {
                            val pss = if (turn % 10 == 0 || turn == count - 1)
                                withContext(Dispatchers.Default) { Debug.getPss() } else -1L
                            val after = jump.motion?.sample(target)
                            val residency = listOf(after?.buffers, after?.rgbaBytes, before?.prepared,
                                after?.prepared, after?.obsoleteWrites).joinToString(",") { it?.toString().orEmpty() }
                            output.appendLine("$path,$turn,$target,$command,${command-vsync},$end,$ui,$total,$pss,${ReaderExperiments.fallbackCount-failures},$stale,$residency")
                        }
                    }
                }
                val name = "render-ab-${SystemClock.elapsedRealtime()}.csv"
                withContext(Dispatchers.IO) { context.filesDir.resolve(name).writeText(output.toString()) }
                Log.i("DoxaAB", "Completed $name. Synthetic commands, no display timestamps")
            } catch (cancel: CancellationException) {
                Log.w("DoxaAB", "Interrupted, discarding run")
                throw cancel
            } catch (e: Exception) {
                Log.w("DoxaAB", "Discarding run", e)
            } finally {
                repetitions = 0
                if (start in 0 until state.pageCount && state.currentPage != start) state.requestScrollToPage(start)
                ReaderExperiments.composeContent = failures == ReaderExperiments.fallbackCount
            }
        }
    }
}
