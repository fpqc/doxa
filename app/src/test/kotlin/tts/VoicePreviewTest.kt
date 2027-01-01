package io.github.fpqc.doxa.tts

import org.junit.Assert.assertEquals
import org.junit.Test

class VoicePreviewTest {
    private class Engine(val name: String) {
        lateinit var initialize: (Boolean) -> Unit
        lateinit var finish: () -> Unit
    }

    private val queue = ArrayDeque<() -> Unit>()
    private val events = mutableListOf<String>()
    private val preview = VoicePreview<Engine>(
        post = { queue.addLast(it) },
        shutdown = { events += "release ${it.name}" },
    )

    private fun drain() {
        while (queue.isNotEmpty()) queue.removeFirst().invoke()
    }

    private fun select(name: String, accepted: Boolean = true): Engine {
        val engine = Engine(name)
        preview.replace(create = { engine.initialize = it; engine }) { current, finished ->
            events += "speak $name on ${current.name}"
            current.finish = finished
            accepted
        }
        return engine
    }

    @Test fun lateInitializationDoesNotConfigureOrSpeakOnReplacement() {
        val a = select("a")
        a.initialize(true)
        val b = select("b")
        b.initialize(true)
        a.initialize(false)
        drain()
        assertEquals(listOf("release a", "speak b on b"), events)
    }

    @Test fun queuedCompletionCannotShutDownSuccessorAndDuplicateFinishIsHarmless() {
        val a = select("a")
        a.initialize(true)
        drain()
        a.finish()
        val b = select("b")
        b.initialize(true)
        drain()
        a.finish()
        drain()
        assertEquals(listOf("speak a on a", "release a", "speak b on b"), events)
        b.finish()
        b.finish()
        drain()
        preview.release()
        assertEquals(listOf("speak a on a", "release a", "speak b on b", "release b"), events)
    }

    @Test fun synchronousInitFailuresAndDisposalLeaveNoLiveEngine() {
        preview.replace(create = { it(false); Engine("a") }) { _, _ -> error("failed init") }
        drain()
        select("b", accepted = false).initialize(true)
        drain()
        select("c").initialize(true)
        preview.release()
        drain()
        assertEquals(listOf("release a", "speak b on b", "release b", "release c"), events)
    }
}
