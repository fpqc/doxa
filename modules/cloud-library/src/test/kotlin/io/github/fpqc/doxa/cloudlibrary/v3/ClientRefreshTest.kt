package io.github.fpqc.doxa.cloudlibrary.v3

import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid
import org.junit.Assert.*
import org.junit.Test

class ClientRefreshTest {
    private val key=BookGeneration(Uuid.random().toString(),"a".repeat(64),Uuid.generateV7().toString())
    private val device=Uuid.random().toString()
    private val writer=EventWriter(key,device,true)
    private fun rows(n:Int)=List(n) { i ->
        writer.draft(EventClock(1800000000000L-i,0),i+1L,"metadata",Uuid.generateV7().toString(),null,
            buildJsonObject { put("origin","user");putJsonObject("fields") { put("title","Title $i") } })!!
    }
    private inner class Peer:RemoteProvider {
        override val state=ConnectionState(Binding("host",22,"tester","SHA256:fixture","/books",key.libraryId),Mode.SFTP)
        override val readOnly=true
        val stream=StreamState(key,device)
        val segments=linkedMapOf<String,ByteArray>()
        var revision=2L
        var reads=0
        var race=false
        fun append(env:JsonObject) {
            segments[stream.accept(env).text("sha256")]=env.canonical()
        }
        override fun close() {}
        override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?)=buildJsonObject {
            put("libraryId",key.libraryId);put("revision",revision)
            when(command) {
                Command.STAT -> Unit
                Command.EVENT_LIST -> {
                    put("entries",JsonArray(stream.descriptors));put("cursor",JsonNull);put("final",true)
                    if(race) revision+=2
                }
                Command.READ -> {
                    reads++
                    val bytes=segments.getValue(args.text("segmentDigest"))
                    output!!.write(bytes)
                    put("sha256",bytes.sha());put("length",bytes.size)
                }
                else -> error("Unexpected $command")
            }
        }
    }

    @Test fun suffixAcrossSealAndFailClosedRefresh() {
        val peer=Peer()
        val rows=rows(513)
        peer.append(peer.stream.next(rows))
        val first=peer.pull(key)
        assertEquals(1,peer.reads)
        assertEquals(first,peer.pull(key,first))
        assertEquals(1,peer.reads)
        peer.append(peer.stream.next(rows.takeLast(1)))
        peer.append(peer.stream.next(rows.takeLast(1)))
        val complete=peer.pull(key,first)
        assertEquals(3,peer.reads)
        assertEquals(rows.toSet(),complete.history().facts)
        assertEquals("Title 0",complete.history().project().metadata.text("title"))
        val suspect=Journal(key,first.segments.map { JsonObject(it- "events") })
        assertEquals(complete,peer.pull(key,suspect))
        assertEquals(6,peer.reads)
        peer.race=true
        assertTrue(runCatching { peer.pull(key,complete) }.isFailure)
        peer.race=false
        peer.stream.descriptors.removeAt(0)
        assertTrue(runCatching { peer.pull(key,complete) }.isFailure)
        peer.revision=3
        assertTrue(runCatching { peer.inventory() }.isFailure)
    }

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
