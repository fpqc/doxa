package io.github.fpqc.doxa

import io.github.fpqc.doxa.cloudlibrary.v4.ProfileProvider
import androidx.core.net.toUri
import androidx.room.Room
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileReader
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileBook
import io.mockk.every
import io.mockk.mockk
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
    private inner class Peer(mode:Mode,override val readOnly:Boolean):ProfileProvider {
        override val state=ConnectionState(Binding("host",22,"test","SHA256:test","/root",UUID.randomUUID().toString()),mode,
            profileKey = "b".repeat(64), profileId = UUID.randomUUID().toString())
        val objects=mutableMapOf<String,ByteArray>()
        val records=mutableMapOf<String,EntryRecord>()
        var changedRecord: EntryRecord? = null
        private val published = mutableMapOf<BookGeneration, MutableSet<LibraryEvent>>()
        var failDelivery=false
        var scans=0
        var loseReceipt=false
        var writes=0
        var contentReads=0
        var recordReads=0

        fun id(scope: BookGeneration) = "cloud-${state.profileKey}-${scope.bookHash}-${scope.generationId}"
        fun history(scope: BookGeneration) = EventHistory(scope, published[scope].orEmpty())
        private fun scan(): Inventory {
            scans++
            return Inventory(state.binding.libraryId, 0, records.toMap(), emptyMap(), emptySet(), 0,
                withoutSidecars = records.keys.toSet(), projected = true)
        }
        override val profileReader = mockk<ProfileReader> {
            every { accessKey } returns requireNotNull(this@Peer.state.profileKey)
            every { profileId } returns requireNotNull(this@Peer.state.profileId)
            every { managesLibrary } returns !readOnly
            every { canWriteReading } returns !readOnly
            every { catalog(any(), any()) } answers { scan() }
            every { book(any(), null) } answers { openBook(firstArg(), null) }
            every { book(any(), any()) } answers { openBook(firstArg(), secondArg()) }
        }

        // Model the app-facing checkpoint boundary. Create a fresh capability for every
        // open so an unsent edit survives only if the app saved it before delivery.
        private fun openBook(scope: BookGeneration, saved: String?): ProfileBook {
            check(!readOnly)
            val live = published.getOrPut(scope) { mutableSetOf() }
            val local = saved?.let { Json.parseToJsonElement(it).jsonObject.getValue("rows").jsonArray }
                .orEmpty().mapTo(mutableSetOf()) { LibraryEvent.read(it.jsonPrimitive.content.encodeToByteArray()) }
            return mockk<ProfileBook> {
                every { annotationsAvailable } returns true
                every { progressAvailable } returns true
                every { metadataAvailable } returns true
                every { metadataPending } returns false
                every { warning } returns null
                every { positions() } returns emptyList()
                every { pull() } answers { local.addAll(live); Unit }
                every { history() } answers { EventHistory(scope, local) }
                every { queue(any()) } answers { local.addAll(firstArg<List<LibraryEvent>>()); Unit }
                every { checkpoint() } answers {
                    buildJsonObject {
                        put("key", requireNotNull(this@Peer.state.profileKey))
                        put("book", Json.encodeToJsonElement(scope))
                        putJsonArray("rows") { local.forEach { add(it.row().decodeToString()) } }
                    }.toString()
                }
                every { deliver() } answers {
                    if (failDelivery) throw IOException("Disconnected before publication")
                    if (live.addAll(local)) writes++
                    if (loseReceipt) { loseReceipt=false;throw IOException("Lost reply") }
                }
            }
        }

        override fun close() {}
        override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?)=buildJsonObject {
            put("libraryId",state.binding.libraryId);put("revision",0)
            val hash=args["sha256"]?.jsonPrimitive?.content
            when(command) {
                Command.STAT -> Unit
                Command.HASH,Command.READ -> {
                    val bytes=if(args["kind"]==JsonPrimitive("record")) {
                        recordReads++
                        (changedRecord ?: records.getValue(requireNotNull(hash))).encoded()
                    } else {
                        contentReads++
                        objects.getValue(requireNotNull(hash))
                    }
                    output?.write(bytes)
                    put("sha256",sha(bytes));put("length",bytes.size)
                }
                else -> error("Unexpected $command")
            }
        }
    }
    @Test fun restoreOnlyCompleteProjectionsAndRefreshProfileEvenAtSameRevision() = runBlocking {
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
            val id = peer.id(key)
            val row = RecentFileItem(id,file.toUri().toString(),FileType.EPUB,file.name,1,title="Title",fileSize=file.length())
            check(id in store.insertDownloads(listOf(row)))
            val record = EntryRecord.create(key,file.length(),file.name,"EPUB",row.editable().fields(),1800000000000L)
            peer.records[hash] = record
            val cached = Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0,
                views=mapOf(hash to CatalogView(record.metadata,false)),projected=true)
            val prefs = context.getSharedPreferences("primary_v4",android.content.Context.MODE_PRIVATE)
            val index = key.libraryId+"/"+peer.state.profileKey+"/index"
            check(prefs.edit().putLong(key.libraryId+"/"+peer.state.profileKey+"/verified/"+hash+"/"+key.generationId,1L).commit())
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
                assertEquals(1, peer.scans-before)
                assertEquals("Title",ui.catalog.value.books.getValue(id).title)
                assertEquals(setOf(id),ui.catalog.value.downloadedIds())
            }
            assertEquals(0,peer.contentReads)
            assertEquals(0,peer.writes)
        } finally { scope.cancel();db.close();file.delete() }
    }

    @Test fun retrySavedProfileAfterRestartWithoutDroppingOrDuplicatingPendingChanges() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context,AppDatabase::class.java).allowMainThreadQueries().build()
        val store = RecentFilesRepository(context,db)
        val scope = CoroutineScope(SupervisorJob()+Dispatchers.Default)
        try {
            val peer = Peer(Mode.RESTRICTED,false)
            val key = BookGeneration(peer.state.binding.libraryId,"a".repeat(64),AnnotationIds.next())
            val hash = key.bookHash
            val id = peer.id(key)
            val record = EntryRecord.create(key,4L,"a.epub","EPUB",JsonObject(emptyMap()),1800000000000L)
            fun restart(): PrimaryLibrary {
                val ui = LibrarySftp(context,store,scope) {}
                val library = PrimaryLibrary(context,store,scope,ui,RemoteLibrarySetup(context,scope,peer)) {}
                library.display(Inventory(key.libraryId,0,mapOf(hash to record),emptyMap(),emptySet(),0))
                return library
            }
            val first = restart()
            first.reading.recover(record,buildJsonObject { put("title","Recovered") })
            first.reading.sync(id,false)
            first.reading.hide(id,true)
            peer.failDelivery=true
            assertTrue(runCatching { first.reading.sync(id,false) }.exceptionOrNull() is IOException)
            val saved = File(context.noBackupFilesDir,"reading/profiles/${peer.state.profileKey}/${key.libraryId}/$hash/${key.generationId}/events")
            val stream = Json.parseToJsonElement(saved.readText()).jsonObject
            val profile = Json.parseToJsonElement(stream.getValue("profile").jsonPrimitive.content).jsonObject
            val pending = profile.getValue("rows").jsonArray.last().jsonPrimitive.content
            assertEquals(1, peer.history(key).facts.size)
            peer.failDelivery=false
            restart().reading.sync(id,false)
            restart().reading.sync(id,false)
            val history = peer.history(key)
            assertEquals(2,history.facts.size)
            assertTrue(LibraryEvent.read(pending.encodeToByteArray()) in history.facts)
            assertEquals(true,history.project().hidden)
            assertEquals(JsonPrimitive("Recovered"),history.project().metadata["title"])
            // A broken outer checkpoint might contain unsent bytes. Keep it untouched.
            val writes = peer.writes
            saved.writeText("{")
            assertTrue(runCatching { restart().reading.sync(id,false) }.isFailure)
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
            val id = peer.id(key)
            val record = EntryRecord.create(key,bytes.size.toLong(),name,"EPUB",JsonObject(emptyMap()),1800000000000L)
            peer.records[hash] = record
            if (changedRecord) peer.changedRecord = EntryRecord.create(key,record.length,name,"EPUB",
                buildJsonObject { put("title","Changed") },1800000000000L)
            peer.objects[hash] = bytes
            val ui = LibrarySftp(context,store,scope) {}
            val pending = Pending(key.libraryId,hash,if (stale) AnnotationIds.next() else key.generationId,id,Work.DOWNLOAD,profileKey=peer.state.profileKey)
            RemoteLibrarySetup(context,scope,peer).queue.enqueue(pending)
            val installed = if (corrupt) "tampered".encodeToByteArray() else bytes
            file.writeBytes(installed)
            val row = RecentFileItem(id,file.toUri().toString(),FileType.EPUB,name,1,fileSize=file.length())
            check(id in store.insertDownloads(listOf(row)))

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
            assertEquals(accepted, id in ui.catalog.value.downloadedIds())
            if (accepted || changedRecord) assertEquals(1,peer.recordReads)
            assertEquals(0,peer.contentReads)
            assertEquals(0,peer.writes)
            assertEquals(row.uriString,store.getFileByBookId(id)?.uriString)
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
            for(mode in listOf(Mode.SFTP,Mode.RESTRICTED)) for(readOnly in listOf(false,true)) {
                val peer=Peer(mode,readOnly)
                val ui=LibrarySftp(context,store,scope) {}
                val library=PrimaryLibrary(context,store,scope,ui,RemoteLibrarySetup(context,scope,peer)) {}
                for(type in ANDROID_READABLE_FILE_TYPES) {
                    val bytes=UUID.randomUUID().toString().encodeToByteArray()
                    val hash=sha(bytes)
                    val key=BookGeneration(peer.state.binding.libraryId,hash,AnnotationIds.next())
                    val id = peer.id(key)
                    val file=File(folder,"$hash.$type").apply { writeBytes(bytes) }
                    val row=RecentFileItem(id,file.toUri().toString(),type,file.name,1,title="Original",fileSize=file.length())
                    check(id in store.insertDownloads(listOf(row)))
                    val edit=row.editable().copy(title="Edited")
                    library.reading.saveMetadata(row,edit.fields(),null)
                    check(store.getFileByBookId(id)?.title=="Edited")
                    check(sha(file.readBytes())==hash)
                    peer.objects[hash]=bytes.copyOf()
                    val record=EntryRecord.create(key,file.length(),file.name,type.name,row.editable().fields(),1800000000000L)
                    val original=record.digest
                    peer.records[hash]=record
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
                        assertTrue(runCatching { library.reading.sync(id,false) }.exceptionOrNull() is IOException)
                    }
                    library.reading.sync(id,false)
                    unchanged()
                    assertEquals("Edited",store.getFileByBookId(id)?.title)
                    val before=peer.history(key).facts
                    assertEquals(if(readOnly) 0 else 1,before.size)
                    if(!readOnly) {
                        library.reading.recover(record,buildJsonObject { put("title","Extracted") })
                        library.reading.sync(id,false)
                        val events=peer.history(key).facts
                        check(events.any { it.payload["origin"]==JsonPrimitive("reextracted") })
                        assertEquals("Edited",store.getFileByBookId(id)?.title)
                        unchanged()
                    }
                    library.reading.saveMetadata(row,library.original(row).fields(),null)
                    library.reading.sync(id,false)
                    assertEquals("Original",store.getFileByBookId(id)?.title)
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
