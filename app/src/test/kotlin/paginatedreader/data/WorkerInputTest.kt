package io.github.fpqc.doxa.paginatedreader.data

import androidx.work.WorkInfo
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerInputTest {
    @Test fun systemStopsKeepTheInputForRescheduling() {
        assertFalse(discardStoppedWorkerInput(WorkInfo.STOP_REASON_TIMEOUT))
        assertFalse(discardStoppedWorkerInput(WorkInfo.STOP_REASON_PREEMPT))
        assertTrue(discardStoppedWorkerInput(WorkInfo.STOP_REASON_CANCELLED_BY_APP))
    }
}
