package io.github.fpqc.doxa.epubreader

import android.os.Build
import android.os.Debug
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

internal fun turnHintFrameBudget(api: Int, refreshRate: Float): Long? {
    if (api < 36 || !refreshRate.isFinite() || refreshRate < 1f) return null
    return (1_000_000_000.0 / refreshRate).toLong().takeIf { it > 0 }
}

@Composable
internal fun rememberPageTurnHint(): PageTurnHint? {
    val view = LocalView.current
    val budget = turnHintFrameBudget(Build.VERSION.SDK_INT, view.display?.refreshRate ?: 0f) ?: return null
    val hint = remember(view, budget) { PageTurnHint(view) }
    DisposableEffect(hint) {
        hint.start(budget)
        onDispose { hint.close() }
    }
    return hint
}

private object TurnHintBridge {
    external fun open(target: Long): Long
    external fun request(session: Long): Int
    external fun report(session: Long, duration: Long): Int
    external fun close(session: Long)
}

/** Fast-only trial. A resolved tap has a destination. Controls, drags,
 * programmatic turns and taps past the last page never enter this path.
 * Report main-thread work through the next draw, excluding idle time.
 */
internal class PageTurnHint(private val view: View) : ViewTreeObserver.OnDrawListener {
    private var session = 0L
    private var startCpu = 0L
    private var reported = false
    private var observer: ViewTreeObserver? = null

    fun start(budget: Long) {
        session = try {
            System.loadLibrary("turn_hint")
            TurnHintBridge.open(budget)
        } catch (_: LinkageError) {
            0L
        }
        if (session != 0L) {
            observer = view.viewTreeObserver.also { it.addOnDrawListener(this) }
        } else Log.i("DoxaTurnHint", "Session unavailable")
    }

    fun onTurn() {
        if (session == 0L || startCpu != 0L) return
        val cpu = Debug.threadCpuTimeNanos()
        if (cpu <= 0L || TurnHintBridge.request(session) != 0) close()
        else startCpu = cpu
    }

    override fun onDraw() {
        if (startCpu == 0L) return
        val duration = (Debug.threadCpuTimeNanos() - startCpu).coerceAtLeast(1L)
        startCpu = 0L
        val handle = session
        // Never remove an OnDrawListener while ViewTreeObserver is dispatching.
        view.post {
            if (handle != 0L && handle == session) {
                if (TurnHintBridge.report(handle, duration) != 0) close()
                else if (!reported) {
                    reported = true
                    Log.i("DoxaTurnHint", "Tap hint and first draw report accepted")
                }
            }
        }
    }

    fun close() {
        observer?.takeIf { it.isAlive }?.removeOnDrawListener(this)
        observer = null
        if (session != 0L) TurnHintBridge.close(session)
        session = 0L
        startCpu = 0L
    }
}
