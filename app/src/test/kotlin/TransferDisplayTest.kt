package io.github.fpqc.doxa

import org.junit.Assert.*
import org.junit.Test

class TransferDisplayTest {
    @Test fun failureMessagesGiveANextStepWithoutInventingAConflict() {
        val lost = libraryFailure("Remove download", io.github.fpqc.doxa.cloudlibrary.v3.CloudConnectionLost())
        assertTrue(lost.contains("Reconnect") && lost.contains("Download kept"))
        val unknown = libraryFailure("Refresh library", IllegalStateException("private diagnostic"))
        assertTrue(unknown.contains("Refresh library") && unknown.contains("reconnect"))
        assertFalse(unknown.contains("conflict") || unknown.contains("private diagnostic"))
        val busy = libraryFailure("Upload", io.github.fpqc.doxa.cloudlibrary.v3.SetupFailure("BUSY"))
        assertTrue(busy.contains("Wait"))
    }

    @Test fun onlyPayloadAdvancesTheRing() {
        for (upload in listOf(true, false)) {
            var row = TransferView("1", "A", upload)
            fun sample(phase: String, bytes: Long): Float {
                row = row.advance(TransferStatus("A", phase, bytes, 100), bytes * 10)
                return row.fraction
            }
            val phase = if (upload) "Uploading" else "Downloading"
            assertEquals(0f, sample("Hashing", 100))
            assertEquals(.4f, sample(phase, 40))
            assertEquals(.4f, sample(phase, 20))
            assertEquals(.4f, sample("Verifying", 90))
            assertEquals(1f, sample(phase, 100))
            assertEquals(1f, sample("Verifying", 1))
            assertNotEquals(TransferStep.COMPLETE, row.step)
        }
    }

    @Test fun instantTransferGetsFullSweepAndLateSamplesStaySmooth() {
        assertEquals(2200, TRANSFER_SWEEP_MS)
        assertEquals(.01f, advanceArc(0f, 1f, 22f), .0001f)
        val slow = advanceArc(.5f, .51f, 22f)
        assertTrue(slow > .5f && slow < .51f)
        assertEquals(.51f, advanceArc(.51f, .51f, 22f))
        assertEquals(.51f, advanceArc(.51f, .49f, 22f))
    }

    @Test fun downloadCountsBytesAndWaitsForInstallation() {
        val start = TransferView("1","B",false).advance(TransferStatus("B","Downloading",0,1024),100)
        val end = start.advance(TransferStatus("B","Downloading",1024,1024),1100)
        assertEquals(1024L,end.rate)
        assertEquals(1f,end.fraction)
        assertNotEquals(TransferStep.COMPLETE,end.step)
    }
}
