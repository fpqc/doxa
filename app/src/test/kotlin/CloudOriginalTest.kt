package io.github.fpqc.doxa

import androidx.core.net.toUri
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.*
import io.github.fpqc.doxa.shared.AnnotationIds
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.*
import java.security.MessageDigest
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class CloudOriginalTest {
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private inner class Peer(mode:Mode,override val readOnly:Boolean):RemoteProvider {
        override val state=ConnectionState(Binding("host",22,"test","SHA256:test","/root",UUID.randomUUID().toString()),mode)
        val objects=mutableMapOf<String,ByteArray>()
        val records=mutableMapOf<String,ByteArray>()
        private val staged=mutableMapOf<String,ByteArray>()
        private val rows=mutableListOf<JsonObject>()
        var loseReceipt=false
        var writes=0
        override fun close() {}
        override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?)=buildJsonObject {
            put("libraryId",state.binding.libraryId);put("revision",2*rows.size)
            if(command.writes) { check(!readOnly);writes++ }
            val hash=args["sha256"]?.jsonPrimitive?.content
            when(command) {
                Command.STAT -> Unit
                Command.HASH,Command.READ -> {
                    val bytes=if("segmentDigest" in args) staged.getValue(args.getValue("segmentDigest").jsonPrimitive.content)
                        else if(args["kind"]==JsonPrimitive("record")) records.getValue(hash!!)
                        else objects.getValue(hash!!)
                    output?.write(bytes)
                    put("sha256",sha(bytes));put("length",bytes.size)
                }
                Command.STAGE -> staged[hash!!]=input!!.readBytes().also { check(sha(it)==hash) }
                Command.APPEND -> {
                    val digest=args.getValue("scope").jsonObject.getValue("segmentDigest").jsonPrimitive.content
                    val bytes=staged.getValue(digest)
                    val env=Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                    val first=env["firstSequence"]
                    val last=env["lastSequence"]
                    rows.add(buildJsonObject {
                        for(k in listOf("deviceId","kind","ordinal","previousSealed","previousBatch","firstSequence","lastSequence"))
                            put(k,env.getValue(k))
                        put("sha256",digest);put("length",bytes.size);put("name","$first-$last-$digest.json")
                        put("bookHash",env.getValue("bookHash"))
                    })
                    if(loseReceipt) { loseReceipt=false;throw IOException("Lost reply") }
                    put("state","complete");put("segmentDigest",digest)
                }
                Command.EVENT_LIST -> {
                    val entries=if("positions" in args) emptyList() else rows.filter { it["bookHash"]==args["sha256"] }.map { JsonObject(it-"bookHash") }
                    put("entries",JsonArray(entries));put("final",true);put("cursor",JsonNull)
                }
                else -> error("Unexpected $command")
            }
        }
    }
    @Test fun originalsAreOpaqueAcrossLocalAndProviderEdits()=runBlocking {
        val context=RuntimeEnvironment.getApplication()
        val db=Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
        val store=RecentFilesRepository(context,db)
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val folder=File(context.cacheDir,UUID.randomUUID().toString()).apply { mkdirs() }
        try {
            for(mode in listOf(Mode.SFTP,Mode.SHELL)) for(readOnly in listOf(false,true)) {
                val peer=Peer(mode,readOnly)
                val ui=LibrarySftp(context,store,scope) {}
                val library=PrimaryLibrary(context,store,scope,ui,RemoteLibrarySetup(context,scope,peer)) {}
                for(type in ANDROID_READABLE_FILE_TYPES) {
                    val bytes=UUID.randomUUID().toString().encodeToByteArray()
                    val hash=sha(bytes)
                    val key=BookGeneration(peer.state.binding.libraryId,hash,AnnotationIds.next())
                    val file=File(folder,"$hash.$type").apply { writeBytes(bytes) }
                    val row=RecentFileItem(hash,file.toUri().toString(),type,file.name,1,title="Original",fileSize=file.length())
                    check(hash in store.insertDownloads(listOf(row)))
                    val edit=row.editable().copy(title="Edited")
                    library.reading.saveMetadata(row,edit.fields(),null)
                    check(store.getFileByBookId(hash)?.title=="Edited")
                    check(sha(file.readBytes())==hash)
                    peer.objects[hash]=bytes.copyOf()
                    val record=EntryRecord.create(key,file.length(),file.name,type.name,row.editable().fields(),1800000000000L)
                    val original=record.digest
                    peer.records[hash]=record.encoded()
                    library.display(Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0))
                    fun unchanged() {
                        assertEquals(hash,sha(file.readBytes()))
                        assertEquals(hash,sha(peer.objects.getValue(hash)))
                        assertEquals(original,record.digest)
                    }
                    library.reading.saveMetadata(row,edit.fields(),null)
                    unchanged()
                    if(!readOnly) {
                        peer.loseReceipt=true
                        assertTrue(runCatching { library.reading.sync(hash,false) }.exceptionOrNull() is IOException)
                    }
                    library.reading.sync(hash,false)
                    unchanged()
                    assertEquals("Edited",store.getFileByBookId(hash)?.title)
                    val before=peer.pull(key).history().facts
                    assertEquals(if(readOnly) 0 else 1,before.size)
                    if(!readOnly) {
                        library.reading.recover(record,buildJsonObject { put("title","Extracted") })
                        library.reading.sync(hash,false)
                        val events=peer.pull(key).history().facts
                        check(events.any { it.payload["origin"]==JsonPrimitive("reextracted") })
                        assertEquals("Edited",store.getFileByBookId(hash)?.title)
                        unchanged()
                    }
                    library.reading.saveMetadata(row,library.original(row).fields(),null)
                    library.reading.sync(hash,false)
                    assertEquals("Original",store.getFileByBookId(hash)?.title)
                    unchanged()
                    val copy=File(folder,"export")
                    exportOriginal(context.contentResolver,file.toUri(),copy.toUri())
                    assertEquals(hash,sha(copy.readBytes()))
                    assertTrue(runCatching { exportOriginal(context.contentResolver,file.toUri(),file.toUri()) }.isFailure)
                    val downloaded=ByteArrayOutputStream()
                    peer.verify(record,downloaded)
                    assertEquals(hash,sha(downloaded.toByteArray()))
                    unchanged()
                }
                if(readOnly) assertEquals(0,peer.writes)
            }
        } finally { scope.cancel();db.close();folder.deleteRecursively() }
    }
}
