package io.github.fpqc.doxa

import androidx.core.net.toUri
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.data.*
import io.github.fpqc.doxa.shared.AnnotationIds
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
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
class CloudOriginalTest : CloudTextFixture() {
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private inner class Peer(mode:Mode,override val readOnly:Boolean):RemoteProvider {
        override val state=ConnectionState(Binding("host",22,"test","SHA256:test","/root",UUID.randomUUID().toString()),mode)
        val objects=mutableMapOf<String,ByteArray>()
        val records=mutableMapOf<String,ByteArray>()
        private val staged=mutableMapOf<String,ByteArray>()
        private val rows=mutableListOf<JsonObject>()
        var failAppend=false
        var scans=0
        var loseReceipt=false
        var writes=0
        var contentReads=0
        var recordReads=0
        override fun close() {}
        override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?)=buildJsonObject {
            put("libraryId",state.binding.libraryId);put("revision",2*rows.size)
            if(command.writes) { check(!readOnly);writes++ }
            val hash=args["sha256"]?.jsonPrimitive?.content
            when(command) {
                Command.STAT -> Unit
                Command.SCAN -> {
                    scans++
                    putJsonArray("entries") {
                        records.forEach { (digest, bytes) ->
                            val record = Json.parseToJsonElement(bytes.decodeToString()).jsonObject
                            addJsonObject {
                                put("kind","object");put("sha256",digest)
                                put("generationId",record.getValue("generationId"));put("record",record)
                            }
                        }
                    }
                    put("final",true);put("cursor",JsonNull)
                }
                Command.HASH,Command.READ -> {
                    if (args["kind"]==JsonPrimitive("catalog")) throw FileNotFoundException()
                    if (args["kind"]==JsonPrimitive("content")) contentReads++
                    if (args["kind"]==JsonPrimitive("record")) recordReads++
                    val bytes=if("segmentDigest" in args) staged.getValue(args.getValue("segmentDigest").jsonPrimitive.content)
                        else if(args["kind"]==JsonPrimitive("record")) records.getValue(hash!!)
                        else objects.getValue(hash!!)
                    output?.write(bytes)
                    put("sha256",sha(bytes));put("length",bytes.size)
                }
                Command.STAGE -> staged[hash!!]=input!!.readBytes().also { check(sha(it)==hash) }
                Command.APPEND -> {
                    if (failAppend) throw IOException("Disconnected before publication")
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
    @Test fun onlyCompleteLocalProjectionsQualifyForSameRevisionReuse() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context,db)
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val file = BookImporter(context).createBookFile(UUID.randomUUID().toString()+".epub")
        try {
            val peer = Peer(Mode.SFTP,true)
            file.writeText("book")
            val hash = sha(file.readBytes())
            val key = BookGeneration(peer.state.binding.libraryId,hash,AnnotationIds.next())
            val row = RecentFileItem(hash,file.toUri().toString(),FileType.EPUB,file.name,1,title="Title",fileSize=file.length())
            check(hash in store.insertDownloads(listOf(row)))
            val record = EntryRecord.create(key,file.length(),file.name,"EPUB",row.editable().fields(),1800000000000L)
            peer.records[hash] = record.encoded()
            val cached = Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0,
                views=mapOf(hash to CatalogView(record.metadata,false)),projected=true)
            val prefs = context.getSharedPreferences("primary_v4",android.content.Context.MODE_PRIVATE)
            val index = key.libraryId+"/index"
            check(prefs.edit().putLong(key.libraryId+"/verified/"+hash+"/"+key.generationId,1L).commit())
            val noView = cached.copy(views=emptyMap())
            val badTitle = CatalogView(buildJsonObject { putJsonObject("title") {} },false)
            val wrongKey = cached.copy(books=mapOf("b".repeat(64) to record),withoutSidecars=setOf("b".repeat(64)),views=emptyMap())
            for (value in listOf(null, 42, "{", noView, wrongKey, cached.copy(views=mapOf(hash to badTitle)),
                                 cached, noView.copy(revision=2))) {
                val edit = prefs.edit()
                when (value) {
                    null -> edit.remove(index)
                    is Int -> edit.putInt(index,value)
                    is String -> edit.putString(index,value)
                    is Inventory -> edit.putString(index,Json.encodeToString(value))
                }
                check(edit.commit())
                val ui = LibrarySftp(context,store,scope) {}
                val library = PrimaryLibrary(context,store,scope,ui,RemoteLibrarySetup(context,scope,peer)) {}
                withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
                assertEquals("Restoring projection for test case ${value?.javaClass?.simpleName}, status=${ui.message}",
                    value == cached, library.index != null)
                val before = peer.scans
                library.refresh()
                withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }
                if (value is Inventory && value.revision > 0L) {
                    assertNull(library.index)
                    assertEquals(Json.encodeToString(value),prefs.getString(index,null))
                    assertTrue(library.status?.phase.orEmpty().contains("revision decreased"))
                    continue
                }
                assertTrue(library.liveCatalog)
                assertEquals(if (value == cached) 0 else 1, peer.scans-before)
                assertEquals("Title",ui.catalog.value.books.getValue(hash).title)
                assertEquals(setOf(hash),ui.catalog.value.downloadedIds())
            }
            assertEquals(0,peer.contentReads)
            assertEquals(0,peer.writes)
        } finally { scope.cancel();db.close();file.delete() }
    }

    @Test fun refetchDamagedSegmentsWithoutDroppingOrDuplicatingPendingChanges() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context,db)
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val peer = Peer(Mode.SHELL,false)
            val key = BookGeneration(peer.state.binding.libraryId,"a".repeat(64),AnnotationIds.next())
            val hash = key.bookHash
            val record = EntryRecord.create(key,4L,"a.epub","EPUB",JsonObject(emptyMap()),1800000000000L)
            fun restart(): PrimaryLibrary {
                val ui = LibrarySftp(context,store,scope) {}
                val library = PrimaryLibrary(context,store,scope,ui,RemoteLibrarySetup(context,scope,peer)) {}
                library.display(Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0))
                return library
            }
            val first = restart()
            first.reading.recover(record,buildJsonObject { put("title","Recovered") })
            first.reading.sync(hash,false)
            first.reading.hide(hash,true)
            peer.failAppend=true
            assertTrue(runCatching { first.reading.sync(hash,false) }.exceptionOrNull() is IOException)
            val saved = File(context.noBackupFilesDir,"reading/"+key.libraryId+"/"+hash+"/"+key.generationId+"/events")
            val stream = Json.parseToJsonElement(saved.readText()).jsonObject
            val pending = stream.getValue("pending").jsonArray.single().jsonPrimitive.content
            val journal = stream.getValue("journal").jsonObject
            val bad = JsonObject(journal+("segments" to JsonArray(listOf(JsonObject(emptyMap())))))
            saved.writeText(JsonObject(stream+("journal" to bad)).toString())
            peer.failAppend=false
            restart().reading.sync(hash,false)
            restart().reading.sync(hash,false)
            val history = peer.pull(key).history()
            assertEquals(2,history.facts.size)
            assertTrue(LibraryEvent.read(pending.encodeToByteArray()) in history.facts)
            assertEquals(true,history.project().hidden)
            assertEquals(JsonPrimitive("Recovered"),history.project().metadata["title"])
            // A broken outer checkpoint might contain unsent bytes. Keep it untouched.
            val writes = peer.writes
            saved.writeText("{")
            assertTrue(runCatching { restart().reading.sync(hash,false) }.isFailure)
            assertEquals("{",saved.readText())
            assertEquals(writes,peer.writes)
        } finally { scope.cancel();db.close() }
    }

    @Test fun restartAfterRoomInstallFinishesOnlyTheVerifiedDownload() =
        interruptedDownload()
    @Test fun sameLengthLocalCorruptionKeepsDownloadPending() =
        interruptedDownload(corrupt = true)
    @Test fun anotherGenerationCannotConsumeThePendingDownload() =
        interruptedDownload(stale = true)
    @Test fun aChangedLiveRecordCannotConfirmACachedDownload() =
        interruptedDownload(changedRecord = true)
    @Test fun evenIdenticalExternalBytesAreNotAnInstalledDownload() =
        interruptedDownload(external = true)

    private fun interruptedDownload(corrupt:Boolean=false, stale:Boolean=false,
                                    changedRecord:Boolean=false, external:Boolean=false) = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context,db)
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val name = UUID.randomUUID().toString()+".epub"
        val file = if (external) File(context.cacheDir,name) else BookImporter(context).createBookFile(name)
        try {
            val peer = Peer(Mode.SFTP,true)
            val bytes = "original".encodeToByteArray()
            val hash = sha(bytes)
            val key = BookGeneration(peer.state.binding.libraryId,hash,AnnotationIds.next())
            val record = EntryRecord.create(key,bytes.size.toLong(),name,"EPUB",JsonObject(emptyMap()),1800000000000L)
            peer.records[hash] = if (changedRecord) EntryRecord.create(key,record.length,name,"EPUB",
                buildJsonObject { put("title","Changed") },1800000000000L).encoded() else record.encoded()
            peer.objects[hash] = bytes
            val ui = LibrarySftp(context,store,scope) {}
            val pending = Pending(key.libraryId,hash,if (stale) AnnotationIds.next() else key.generationId,hash,Work.DOWNLOAD)
            RemoteLibrarySetup(context,scope,peer).queue.enqueue(pending)
            val installed = if (corrupt) "tampered".encodeToByteArray() else bytes
            file.writeBytes(installed)
            val row = RecentFileItem(hash,file.toUri().toString(),FileType.EPUB,name,1,fileSize=file.length())
            check(hash in store.insertDownloads(listOf(row)))

            // Simulate process death between the Room write and queue.finish.
            val resumed = RemoteLibrarySetup(context,scope,peer)
            assertEquals(listOf(pending), resumed.queue.snapshot())
            val library = PrimaryLibrary(context,store,scope,ui,resumed) {}
            library.display(Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0,projected=true))
            library.refresh()
            withTimeout(10000) { scope.coroutineContext.job.children.toList().joinAll() }

            val accepted = !corrupt && !stale && !changedRecord && !external
            assertEquals(if (accepted) emptyList() else listOf(pending),
                RemoteLibrarySetup(context,scope,peer).queue.snapshot())
            assertEquals(accepted, hash in ui.catalog.value.downloadedIds())
            if (accepted || changedRecord) assertEquals(1,peer.recordReads)
            assertEquals(0,peer.contentReads)
            assertEquals(0,peer.writes)
            assertEquals(row.uriString,store.getFileByBookId(hash)?.uriString)
            assertArrayEquals(installed,file.readBytes())
        } finally {
            scope.cancel()
            db.close()
            file.delete()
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
