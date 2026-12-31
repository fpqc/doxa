package io.github.fpqc.doxa

import android.util.AtomicFile
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
import io.github.fpqc.doxa.cloudlibrary.v4.ProfileBook
import io.github.fpqc.doxa.data.RecentFileItem
import io.github.fpqc.doxa.data.BookMetadataEdit
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.pdf.*
import io.github.fpqc.doxa.pdf.data.*
import io.github.fpqc.doxa.shared.*
import io.github.fpqc.doxa.shared.pdf.*
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

internal data class PositionOffer(val id:String,val local:JsonObject,val remote:JsonObject,val access:String?=null)
internal data class NoteReview(val id:String,val heads:NoteHeads,val access:String?=null)
internal fun newestPeerPosition(slots: List<JsonObject>, device: String): JsonObject? =
    slots.filterNot { it["deviceId"] == JsonPrimitive(device) }
        .maxWithOrNull(compareBy({ it.getValue("updatedAtMillis").jsonPrimitive.long },
            { it.getValue("deviceId").jsonPrimitive.content }))

@Serializable internal data class SavedStream(
    val journal:Journal,
    val pending:List<String> = emptyList(),
    val position:JsonObject?=null,
    val fingerprints:Map<String,String> = emptyMap(),
    val profile:String?=null,
    val consumed:Map<String,String> = emptyMap()
)

/** A single atomic checkpoint owns both high-water evidence and the exact unsent bytes. */
/** Report file warnings after the batch. Session failures and cancellation still stop it. */
internal suspend fun refreshReadingFiles(
    ids: Sequence<String>,
    book: suspend (String, (String) -> Unit) -> Unit,
    shelves: suspend () -> Unit,
): String? {
    var first: String? = null
    var count = 0
    for (id in ids) book(id) { warning ->
        if (first == null) first = warning
        count++
    }
    shelves()
    return if (count <= 1) first else cloudText(R.string.cl_lib_books_need_attention, count, first)
}

internal class CloudReading(private val desk:PrimaryLibrary) {
    private val prefs=desk.prefs
    private val store=desk.store
    private val device get()=AnnotationIds.device
    var current:String?=null
    var offer by mutableStateOf<PositionOffer?>(null)
    var conflicts by mutableStateOf<List<NoteReview>>(emptyList())
    var reviewing by mutableStateOf<NoteReview?>(null)
    private val access get()=desk.manager.state?.profileKey?.also {
        require(it.matches(Regex("[a-f0-9]{64}")))
    }
    private val shelves = CloudShelves(desk)
    fun watchShelves() = shelves.watch()
    fun rebindShelves(from: String, to: String) = shelves.rebind(from, to)
    suspend fun syncShelves() = shelves.sync()
    suspend fun retireShelfBooks(ids: List<String>) = shelves.retire(ids)
    private val mayWriteReading get() = desk.canSyncReading

    // A duplicate hash is insufficient to assign the local file's annotations to a profile.
    fun bindLocal(id:String) {
        if(access==null) return
        val r=desk.record(id) ?: return
        val name="reader-owner/$id"
        if(!prefs.contains(name)) check(prefs.edit().putString(name,prefix(r)).commit())
    }
    internal fun owns(id:String,r:EntryRecord):Boolean = owns(id,r.scope)
    internal fun owns(id:String,scope:BookGeneration,key:String? = access):Boolean {
        if (key == null) return true
        val generated = id=="cloud-$key-${scope.bookHash}-${scope.generationId}"
        if (generated && key == access) return true
        // A generated ID from a prior role may since have been claimed by a newer binding.
        val owner = prefs.getString("reader-owner/$id",null)
        return if (owner != null) owner == prefix(scope,key) else generated
    }
    private fun prefix(r:EntryRecord, profileKey:String? = access)=prefix(r.scope,profileKey)
    private fun prefix(scope:BookGeneration,profileKey:String?)=scope.run {
        val root=profileKey?.let { "profiles/$it/" }.orEmpty()
        "$root$libraryId/$bookHash/$generationId/"
    }
    private fun file(r:EntryRecord)=AtomicFile(File(desk.context.noBackupFilesDir,"reading/"+prefix(r)+"events"))
    private fun load(r:EntryRecord,f:AtomicFile):SavedStream {
        if(!f.baseFile.exists() && !File(f.baseFile.path+".bak").exists()) return SavedStream(Journal(r.scope))
        val s=Json.decodeFromString<SavedStream>(f.readFully().decodeToString())
        require(s.journal.scope==r.scope)
        return s
    }
    private fun persist(f:AtomicFile,state:SavedStream) {
        val out=f.startWrite()
        try { out.write(Json.encodeToString(state).encodeToByteArray());f.finishWrite(out) }
        catch(e:Throwable) { f.failWrite(out);throw e }
    }
    fun erase(r:EntryRecord) {
        file(r).delete()
        val edit=prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix(r)) }.forEach { edit.remove(it) }
        edit.commit()
    }
    fun metadata(r:EntryRecord,catalog:Inventory):JsonObject {
        val k=prefix(r)
        if(catalog.projected && !prefs.getBoolean(k+"pendingMetadata",false) && !prefs.contains(k+"override") && !prefs.getBoolean(k+"privateMetadata",false))
            return catalog.views[r.scope.bookHash]?.metadata ?: r.metadata
        val raw=prefs.getString(k+"metadata",null) ?: return r.metadata
        return Json.parseToJsonElement(raw).jsonObject
    }
    fun recover(r:EntryRecord,fields:JsonObject) {
        if (!desk.canManageLibrary) return
        check(prefs.edit().putString(prefix(r)+"recover",fields.toString()).commit())
        desk.dirty(desk.localId(r))
    }
    fun hidden(r:EntryRecord,catalog:Inventory):Boolean {
        val k=prefix(r)
        if(access==null && catalog.projected && !prefs.contains(k+"visibility") && !prefs.getBoolean(k+"private",false))
            return catalog.views[r.scope.bookHash]?.hidden==true
        return prefs.getBoolean(k+"hidden",false)
    }
    fun hide(id:String,hidden:Boolean) {
        val r=desk.record(id) ?: return
        val edit=prefs.edit().putBoolean(prefix(r)+"hidden",hidden)
        if(mayWriteReading) edit.putString(prefix(r)+"visibility",hidden.toString())
        else edit.putBoolean(prefix(r)+"private",true)
        edit.apply()
    }
    suspend fun saveMetadata(row:RecentFileItem,changes:JsonObject,cover:String?,
                             expected: ConnectionState? = desk.manager.state) {
        val record=desk.record(row.bookId)
        val data=JsonObject(row.editable().fields()+changes)
        if(record!=null && expected == desk.manager.state) {
            val key=prefix(record, expected?.profileKey)
            val edit=prefs.edit().putString(key+"metadata",data.toString())
            if(desk.canManageLibrary && changes.isNotEmpty()) {
                val old=Json.parseToJsonElement(prefs.getString(key+"override","{}")!!).jsonObject
                edit.putString(key+"override",JsonObject(old+changes).toString())
            } else if(!desk.canManageLibrary) edit.putBoolean(key+"privateMetadata",true)
            check(edit.commit())
        }
        store.updateUserEditableMetadata(row.bookId,data.editable(),coverImagePath=cover)
    }

    private fun RecentFileItem.locator()=buildJsonObject {
        lastPage?.let { put("page",it) }
        lastChapterIndex?.let { put("chapter",it) }
        locatorBlockIndex?.let { put("block",it) }
        locatorCharOffset?.let { put("offset",it) }
        lastPositionCfi?.let { put("cfi",it) }
        progressPercentage?.let { put("progress",it.toString()) }
    }
    private suspend fun position(r:EntryRecord,row:RecentFileItem,opening:Boolean,profile:ProfileBook?) {
        val server=desk.remote
        if (profile?.progressAvailable == false) return
        val slots=profile?.positions() ?: server.positions(r.scope)
        val own=slots.singleOrNull { it["deviceId"]==JsonPrimitive(device) }
        val newest=newestPeerPosition(slots,device)
        val local=row.locator()
        if(newest!=null && newest.getValue("updatedAtMillis").jsonPrimitive.long>row.readingPositionModifiedTimestamp &&
            newest["locator"]!=local && prefs.getString(prefix(r)+"declined",null)!=newest.toString()) {
            if(current==row.bookId) offer=PositionOffer(row.bookId,local,newest,access)
            return
        }
        if(opening || r.damage!=null || !mayWriteReading || local.isEmpty() || own?.get("locator")==local ||
            row.readingPositionModifiedTimestamp<=0L) return
        val old=own?.get("sequence")?.jsonPrimitive?.long ?: 0L
        val time=EventClock(row.readingPositionModifiedTimestamp,0).accepted() ?: return
        if(own!=null && own.getValue("updatedAtMillis").jsonPrimitive.long>=time) return
        val pos=buildJsonObject {
            put("schema",3);put("libraryId",r.scope.libraryId);put("bookHash",r.scope.bookHash)
            put("generationId",r.scope.generationId);put("deviceId",device);put("format",r.format)
            put("sequence",old+1);put("updatedAtMillis",time);put("locator",local)
        }
        if (profile!=null) profile.queuePosition(pos)
        else server.request(Command.COMMIT,buildJsonObject { put("position",pos);put("previousSequence",old) },UUID.randomUUID().toString())
    }
    fun respond(answer:PositionOffer,accept:Boolean) {
        if(answer.access!=access) return
        offer=null
        val record=desk.record(answer.id) ?: return
        if(!accept) {
            prefs.edit().putString(prefix(record)+"declined",answer.remote.toString()).apply()
            return
        }
        desk.scope.launch {
            store.mirrorReadingProgressToRecentFiles(answer.id)
            val row=store.getFileByBookId(answer.id) ?: return@launch
            if(answer.access!=access || row.locator()!=answer.local || current!=answer.id || desk.record(answer.id)!=record) return@launch
            val loc=answer.remote.getValue("locator").jsonObject
            val progress=loc["progress"]?.jsonPrimitive?.floatOrNull?.takeIf { it.isFinite() } ?: 0f
            val page=loc["page"]?.jsonPrimitive?.intOrNull
            if(page!=null && page>=0 && row.type in PDF_VIEWER_FILE_TYPES)
                store.updatePdfReadingPosition(answer.id,page,progress)
            else {
                val chapter=loc["chapter"]?.jsonPrimitive?.intOrNull ?: return@launch
                val target=Locator(chapter,loc["block"]?.jsonPrimitive?.intOrNull ?: 0,loc["offset"]?.jsonPrimitive?.intOrNull ?: 0)
                val cfi=SourceResume.read(row.copy(lastPositionCfi=loc["cfi"]?.jsonPrimitive?.contentOrNull,
                    lastChapterIndex=chapter,locatorBlockIndex=target.blockIndex,locatorCharOffset=target.charOffset))?.cfi
                store.updateEpubReadingPosition(answer.id,target,cfi,progress)
            }
            store.mirrorReadingProgressToRecentFiles(answer.id)
            store.getFileByBookId(answer.id)?.let(desk.open)
        }
    }

    suspend fun refresh() {
        if (!mayWriteReading) return
        val inventory=desk.index ?: return
        val pending = inventory.books.values.asSequence().map { desk.localId(it) }
            .filter { current == it || prefs.contains(desk.pref("dirty/$it")) }
        val warning = refreshReadingFiles(pending, { id, warn -> sync(id, current == id, warn) }, ::syncShelves)
        if (warning != null) desk.ui.message = warning
    }

    fun deleted(id:String,items:Collection<String>) {
        val r=desk.record(id) ?: return
        if(!owns(id,r) || !mayWriteReading) return
        val edit=prefs.edit()
        for(item in items) edit.putLong(prefix(r)+"delete/$item",System.currentTimeMillis())
        edit.apply()
        desk.dirty(id)
    }

    fun resolve(shown:NoteReview,text:String?) {
        val r=desk.record(shown.id) ?: return
        if(shown.access!=access || !mayWriteReading || !owns(shown.id,r)) return
        val item=shown.heads.versions.first().item
        val resolution=buildJsonObject {
            put("text",text);putJsonArray("supersedes") { shown.heads.versions.map { it.id }.sorted().forEach { add(it) } }
        }
        prefs.edit().putString(prefix(r)+"resolve/$item",resolution.toString()).apply()
        reviewing=null
        desk.leave(shown.id)
    }

    suspend fun sync(id:String,opening:Boolean, warn: (String) -> Unit = { throw SetupFailure(it) }) {
        // Guest progress and annotations stay in the local reader store. Never
        // open a remote personal file or build an outbox for a guest book.
        if (access != null && !mayWriteReading) return
        val record=desk.record(id) ?: return
        val server=desk.remote
        val key=prefix(record)
        val checkpointFile=file(record)
        val saved=load(record,checkpointFile)
        val baseline=desk.index
        val reader=server.profileReader
        check(reader?.accessKey==access && reader?.profileId==desk.manager.state?.profileId)
        val profile=reader?.book(record.scope,saved.profile)
        val journal=if(profile==null) server.pull(record.scope,saved.journal) else saved.journal
        profile?.pull()
        val history=profile?.history() ?: journal.history()
        val facts=history.facts
        val pending=saved.pending.map { LibraryEvent.read(it.encodeToByteArray()) }.filterNot { it in facts }.toMutableList()
        val merged=history.merge(EventHistory(record.scope,pending))
        val prior=merged.project(record.metadata)
        require(prior.quarantined.isEmpty() && prior.pending.isEmpty())
        val writable=reader?.canWriteReading ?: !server.readOnly
        val writer=EventWriter(record.scope,device,writable)
        var sequence=merged.facts.filter { it.device==device }.maxOfOrNull { it.sequence } ?: 0
        val clock=EventClock(System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime(),
            lastSane=prefs.getLong("clock",0))
        val dirty=desk.pref("dirty/$id")
        val ticket=prefs.getString(dirty,null)
        val intents=prefs.all.filterKeys { it.startsWith(key) }
        val consumed=mutableSetOf<String>()
        fun draft(kind:String,payload:JsonObject,item:String=AnnotationIds.next(),created:Long?=null,
                  event:String=AnnotationIds.next(),time:EventClock=clock) {
            val row=writer.draft(time,++sequence,kind,item,created,payload,event)
                ?: throw SetupFailure(cloudText(R.string.cl_lib_device_time_looks_wrong_changes_are_saved_here))
            pending.add(row)
        }
        store.mirrorReadingProgressToRecentFiles(id)
        val row=store.getFileByBookId(id)?.takeIf { it.isAvailable && owns(id,record) }
        val snapshot=row?.takeIf { profile?.annotationsAvailable!=false }?.let { ReaderSnapshot.capture(desk,it) }
        // pull() already refetched suspect segments. Only a changed local annotation
        // needs the old baseline to determine which fields and notes it supersedes.
        val previous by lazy(LazyThreadSafetyMode.NONE) {
            try { (reader?.book(record.scope,saved.profile)?.history() ?: saved.journal.history()).project() }
            catch (_: Exception) {
                throw SetupFailure(cloudText(R.string.cl_lib_saved_annotation_history_is_damaged_local_edits_were))
            }
        }
        if(writable) {
            if(clock.accepted()==null) throw SetupFailure(cloudText(R.string.cl_lib_device_time_looks_wrong_changes_are_saved_here))
            prefs.edit().putLong("clock",clock.deviceTime).apply()
            for((name,value) in intents) {
                // A process can die between the atomic checkpoint and clearing an intent.
                if(saved.consumed[name]==value.toString()) {
                    consumed.add(name)
                    continue
                }
                val action=name.removePrefix(key)
                if(!desk.canManageLibrary && (action=="recover" || action=="override")) continue
                if(profile?.annotationsAvailable==false && (action.startsWith("delete/") || action.startsWith("resolve/"))) continue
                when {
                    action=="recover" -> draft("metadata",buildJsonObject {
                        put("origin","reextracted");put("fields",Json.parseToJsonElement(value as String))
                    })
                    action=="override" -> draft("metadata",buildJsonObject {
                        put("origin","user");put("fields",Json.parseToJsonElement(value as String))
                    })
                    action=="visibility" -> draft("visibility",buildJsonObject { put("hidden",value=="true") })
                    action.startsWith("delete/") -> {
                        val known=prior.items[action.substringAfter('/')] ?: continue
                        val accepted=EventClock(value as Long,0)
                        pending.add(writer.delete(accepted,++sequence,known) ?: throw SetupFailure(cloudText(R.string.cl_lib_check_device_time)))
                    }
                    action.startsWith("resolve/") -> {
                        val item=action.substringAfter('/')
                        val payload=Json.parseToJsonElement(value as String).jsonObject
                        val event=AnnotationIds.next()
                        val parent=prior.notes.getValue(item).versions.first()
                        draft("note",JsonObject(payload+("versionId" to JsonPrimitive(event))),item,parent.created,event)
                    }
                    else -> continue
                }
                consumed.add(name)
            }
            val versions by lazy(LazyThreadSafetyMode.NONE) {
                merged.facts.filter { it.kind == "note" }.associateBy { it.id }
            }
            for(mark in snapshot?.entries.orEmpty()) {
                val stamp=mark.data.identity
                val item=stamp.itemId
                val known=prior.items[item]
                if(saved.fingerprints[item]==stamp.eventId || key+"delete/"+item in consumed) continue
                val base=previous.items[item]
                val changed=mark.changedFields(base?.fields)
                val time=EventClock(minOf(stamp.updatedAtMillis,clock.deviceTime),0)
                val created=known?.origin?.created ?: minOf(stamp.createdAtMillis,time.deviceTime)
                if(changed.isNotEmpty() && (known==null || known.renderedFields()!=mark.data.fields))
                    draft(mark.data.kind,buildJsonObject {
                        put("action",if(known==null) "create" else "edit")
                        put("fields",if(known==null) mark.data.fields else changed)
                    },item,created,time=time)
                val parents=mark.noteParents(base,known) { versions[it] }
                if(parents!=null) {
                    val event=AnnotationIds.next()
                    draft("note",buildJsonObject {
                        put("versionId",event);put("text",mark.note)
                        putJsonArray("supersedes") { parents.forEach { add(it) } }
                    },item,created,event,time)
                }
            }
        }
        if(profile!=null) {
            check(server===desk.manager.provider && reader?.accessKey==access)
            profile.queue(pending)
            if(row!=null) position(record,row,opening && ticket==null,profile)
        }
        val checkpoint=SavedStream(journal,if(profile==null) pending.map { it.row().decodeToString() } else emptyList(),
            fingerprints=snapshot?.entries?.associate { it.data.identity.itemId to it.data.identity.eventId } ?: saved.fingerprints,
            profile=profile?.checkpoint(),consumed=consumed.associateWith { intents[it].toString() })
        persist(checkpointFile,checkpoint)
        val editor=prefs.edit()
        for(k in consumed) if(prefs.all[k]==intents[k]) editor.remove(k)
        check(editor.commit())
        var expected=baseline?.revision
        profile?.deliver()
        if(profile!=null) check(server===desk.manager.provider && reader?.accessKey==access)
        val final=if(profile==null && pending.isNotEmpty() && !server.readOnly) server.push(journal,device,pending) { op,args ->
            val priorRevision=args.getValue("scope").jsonObject.getValue("expectedRevision").jsonPrimitive.long
            expected=if(expected==priorRevision) priorRevision+2 else null
            check(prefs.edit().putString(key+"append",op+args.toString()).commit())
        } else journal
        val projected=(profile?.history() ?: final.history()).project(record.metadata)
        require(projected.quarantined.isEmpty() && projected.pending.isEmpty())
        if(profile==null && baseline?.projected==true && pending.isNotEmpty() && !server.readOnly) {
            val hash=record.scope.bookHash
            val revision=server.cleanRevision()
            if(expected==revision && revision>baseline.revision && baseline.books[hash]==record) {
                val view=CatalogView(projected.metadata,projected.hidden==true)
                desk.accept(baseline.copy(revision=revision,checked=System.currentTimeMillis(),
                    views=baseline.views+(hash to view),withoutSidecars=baseline.withoutSidecars-hash),true)
            }
        }
        if (profile != null && profile.metadataAvailable && !profile.metadataPending &&
            baseline?.projected == true && baseline.books[record.scope.bookHash] == record) {
            val hash = record.scope.bookHash
            val fields = JsonObject(record.metadata + projected.metadata)
            val cached = baseline.views[hash]?.metadata ?: record.metadata
            if (fields != cached && server.cleanRevision() == baseline.revision) {
                // Metadata has its own revision. Replace only the view we just reconciled.
                desk.accept(baseline.copy(views = baseline.views + (hash to CatalogView(fields, false)),
                    withoutSidecars = baseline.withoutSidecars - hash), false)
            }
        }
        val changes=prefs.edit().remove(key+"append")
        if(profile!=null) changes.putBoolean(key+"pendingMetadata",profile.metadataPending)
        val fields=JsonObject(record.metadata+projected.metadata)
        if(profile?.metadataAvailable!=false && !prefs.contains(key+"override") && !prefs.getBoolean(key+"privateMetadata",false)) {
            changes.putString(key+"metadata",fields.toString())
            if(row!=null && fields.isNotEmpty() && row.editable()!=fields.editable() && store.getFileByBookId(id)?.editable()==row.editable()) {
                desk.original(row)
                store.updateUserEditableMetadata(id,fields.editable())
            }
        }
        if(!prefs.contains(key+"visibility") && !prefs.getBoolean(key+"private",false))
            projected.hidden?.let { changes.putBoolean(key+"hidden",it) }
        check(changes.commit())
        conflicts=conflicts.filterNot { it.id==id }+projected.notes.values.filter { it.conflict }.map { NoteReview(id,it,access) }
        if(snapshot!=null && row!=null) {
            snapshot.apply(desk,projected)
            if(profile==null) position(record,row,opening,null)
        }
        persist(checkpointFile,checkpoint.copy(journal=final,pending=if(server.readOnly) checkpoint.pending else emptyList(),
            profile=profile?.checkpoint(),consumed=emptyMap()))
        profile?.warning?.let {
            desk.dirty(id)
            warn(record.name.take(80) + " · " + it)
            return
        }
        if(writable && ticket!=null && prefs.getString(dirty,null)==ticket) prefs.edit().remove(dirty).apply()
    }
}
