package io.github.fpqc.doxa

import androidx.work.WorkInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class PdfReflowRequestsTest {
    @Test
    fun repeatedRequestFollowsTheKeptWorkerAndOpensOnlyTheLatestPage() = runTest {
        val requests = PdfReflowRequests(this)
        val keptId = UUID.randomUUID()
        val work = MutableStateFlow(listOf(info(keptId, WorkInfo.State.ENQUEUED)))
        val pages = mutableListOf<Int>()
        fun request(page: Int) = requests.launch {
            if (requests.observe(work) == WorkInfo.State.SUCCEEDED) pages.add(page)
        }
        request(2)
        testScheduler.runCurrent()
        assertEquals(keptId, requests.workInfo.value?.id)
        request(14)
        testScheduler.runCurrent()
        work.value = listOf(info(keptId, WorkInfo.State.RUNNING))
        testScheduler.runCurrent()
        assertEquals(WorkInfo.State.RUNNING, requests.workInfo.value?.state)
        work.value = listOf(info(keptId, WorkInfo.State.SUCCEEDED))
        testScheduler.runCurrent()
        assertEquals(listOf(14), pages)
    }

    @Test
    fun prunedWorkEndsObservationAndClearsProgress() = runTest {
        val requests = PdfReflowRequests(this)
        val running = info(UUID.randomUUID(), WorkInfo.State.RUNNING)
        assertNull(requests.observe(flowOf(listOf(running), emptyList())))
        assertNull(requests.workInfo.value)
    }

    @Test
    fun failedAndCancelledWorkTerminateWithoutOpening() = runTest {
        val requests = PdfReflowRequests(this)
        for (state in listOf(WorkInfo.State.FAILED, WorkInfo.State.CANCELLED)) {
            val terminal = info(UUID.randomUUID(), state)
            assertEquals(state, requests.observe(flowOf(listOf(terminal))))
            assertEquals(terminal, requests.workInfo.value)
        }
    }

    private fun info(id: UUID, state: WorkInfo.State) = WorkInfo(id, state, setOf("book_test"))
}
