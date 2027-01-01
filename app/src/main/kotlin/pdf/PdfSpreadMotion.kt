package io.github.fpqc.doxa.pdf

import io.github.fpqc.doxa.shared.ui.launchScrollPhysics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One camera writer per mounted spread. The composition cancels the scope on replacement. */
internal class PdfSpreadMotion(private val scope: CoroutineScope) {
    private var movement: Job? = null

    fun stop() {
        movement?.cancel()
        movement = null
    }

    fun zoom(block: suspend CoroutineScope.() -> Unit) {
        stop()
        movement = scope.launch(block = block)
    }

    fun fling(block: suspend CoroutineScope.() -> Unit) {
        stop()
        movement = scope.launchScrollPhysics(block = block)
    }
}
