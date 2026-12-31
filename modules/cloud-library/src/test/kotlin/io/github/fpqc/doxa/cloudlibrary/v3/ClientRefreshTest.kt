package io.github.fpqc.doxa.cloudlibrary.v3

import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class ClientRefreshTest {
    private val key=BookGeneration(Uuid.random().toString(),"a".repeat(64),Uuid.generateV7().toString())
    @Test fun verificationWaitingDoesNotBlockOtherBooksOrCrossLibraries() {
        val a=Pending(key.libraryId,key.bookHash,key.generationId,"a",Work.UPLOAD)
        val b=Pending(key.libraryId,"b".repeat(64),Uuid.generateV7().toString(),"b",Work.DOWNLOAD)
        val q=TransferQueue(listOf(a,b))
        assertNull(q.start(Uuid.random().toString(),b.operationId))
        assertEquals(b,q.start(key.libraryId,b.operationId))
        assertNull(q.start(key.libraryId))
        q.finish(b.operationId,true)
        assertEquals(a,q.start(key.libraryId))
        q.finish(a.operationId,false)
        val restarted=TransferQueue(q.snapshot())
        assertTrue(restarted.snapshot().single().uncertain)
        restarted.reconcile(a.operationId,true)
        assertTrue(restarted.snapshot().isEmpty())
    }
}
