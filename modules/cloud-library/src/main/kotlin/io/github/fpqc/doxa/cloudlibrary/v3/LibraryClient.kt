package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.GateProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import kotlin.uuid.Uuid

@Serializable
data class EntryRecord(val scope: BookGeneration, val data: JsonObject, val damage:DamagedGeneration?=null) {
    fun encoded() = data.canonical()
    val digest get() = encoded().sha()
    val length get() = data.long("length")
    val metadata get() = data["metadata"]?.jsonObject ?: JsonObject(emptyMap())
    val name get() = data.text("originalFilename")
    val format get() = data.text("format")
    init {
        require(data.long("schema")==3L && data.text("libraryId")==scope.libraryId &&
            data.text("sha256")==scope.bookHash && data.text("generationId")==scope.generationId)
        require(name.isNotBlank() && name.length<=4096 && name.none { it.isISOControl() || it in "/\\" })
        require(format.matches(Regex("[A-Z0-9]{1,12}")) && length>0 && data.long("importedAtMillis")>=0)
        require("predecessorTombstoneDigest" in data && ("metadata" in data || data.text("extractionStatus").isNotBlank()))
        val source=data.getValue("provenance").jsonObject
        require(source.text("kind").isNotBlank() && source.text("id").isNotBlank())
        metadata.forEach { (k,v) ->
            if (v != JsonNull && k=="authors") v.jsonArray.forEach { require(it.jsonPrimitive.isString) }
            if (v != JsonNull && k in setOf("title","language","series","description","seriesIndex")) require(v.jsonPrimitive.isString)
        }
        require(data.canonical().size<=65536)
    }

    companion object {
        fun create(scope:BookGeneration, length:Long, name:String, format:String, metadata:JsonObject,
                   imported:Long, cover:ByteArray?=null, predecessor:String?=null) = EntryRecord(scope, buildJsonObject {
            put("schema",3); put("libraryId",scope.libraryId); put("generationId",scope.generationId)
            put("sha256",scope.bookHash); put("length",length); put("originalFilename",name)
            put("format",format); put("importedAtMillis",imported); put("metadata",metadata)
            putJsonObject("provenance") { put("kind","local"); put("id",scope.bookHash) }
            put("predecessorTombstoneDigest",predecessor?.let(::JsonPrimitive) ?: JsonNull)
            if(cover!=null) putJsonObject("cover") {
                require(cover.size in 1..524288)
                put("sha256",cover.sha()); put("length",cover.size); put("mimeType","image/jpeg")
            }
        })
    }
}

@Serializable
data class Inventory(val library:String, val revision:Long, val books:Map<String,EntryRecord>,
                     val problems:Map<String,String>,val retired:Set<String>,val checked:Long,
                     val withoutSidecars:Set<String> = emptySet(),
                     val views:Map<String,CatalogView> = emptyMap(), val projected:Boolean=false,
                     val recoverable:Map<String,DamagedGeneration> = emptyMap()) {
    val incomplete get()=problems.keys.any { !it.startsWith("leftover-") && it !in books }
}

class IntegrityFailure(val reason:String):IOException(reason)

internal fun BookGeneration.address(kind:String?=null) = buildJsonObject {
    put("sha256",bookHash); put("generationId",generationId)
    if(kind!=null) put("kind",kind)
}

internal fun RemoteProvider.readSmall(args:JsonObject,cap:Int):ByteArray {
    val out=ByteArrayOutputStream()
    val info=request(Command.READ,args,output=object:OutputStream() {
        override fun write(b:Int) { require(out.size()<cap);out.write(b) }
        override fun write(b:ByteArray,off:Int,len:Int) { require(len<=cap-out.size());out.write(b,off,len) }
    })
    return out.toByteArray().also { require(it.size.toLong()==info.long("length") && it.sha()==info.text("sha256")) }
}

internal fun RemoteProvider.pages(cmd:Command,rev:Long,args:JsonObject=buildJsonObject {},
                                  accept:(JsonObject)->Unit) {
    if (this is StreamingInventory && cmd==Command.SCAN && args["records"]==JsonPrimitive(true))
        return streamScan(rev,accept)
    var cursor:String?=null
    val seen=hashSetOf<String>()
    do {
        val result=request(cmd,buildJsonObject {
            args.forEach { (k,v)->put(k,v) }
            cursor?.let { put("cursor",it);put("revision",rev) }
        })
        require(result.long("revision")==rev)
        val entries=result.getValue("entries").jsonArray
        require(entries.size<=128)
        entries.forEach { accept(it.jsonObject) }
        cursor=if(result["cursor"]==JsonNull) null else result.text("cursor")
        require(result["final"]==JsonPrimitive(cursor==null))
        cursor?.let { require(entries.isNotEmpty() && it.length<=1024 && seen.add(it)) }
    } while(cursor!=null)
}

fun RemoteProvider.cleanRevision():Long {
    val stat=request(Command.STAT)
    check(stat.text("libraryId")==state.binding.libraryId)
    return stat.long("revision").also { if(it<0 || it%2!=0L) throw SetupFailure("Unfinished operation. Reconcile before refreshing.") }
}

fun RemoteProvider.inventory(previous:Inventory?=null, inspectDamage:Boolean=false, hints:Inventory?=null):Inventory {
    val id=state.binding.libraryId
    val rev=cleanRevision()
    // A v3 inventory carries no authenticated profile, role or grant binding.
    if(this !is GateProvider && !inspectDamage && previous?.library==id && previous.revision==rev) return previous
    val books=linkedMapOf<String,EntryRecord>()
    val problems=mutableMapOf<String,String>()
    val retired=mutableSetOf<String>()
    val withoutSidecars=mutableSetOf<String>()
    val recoverable=mutableMapOf<String,DamagedGeneration>()
    val conflicts=mutableSetOf<String>()
    pages(Command.SCAN,rev,buildJsonObject { put("records",true) }) { row ->
        val kind=row.text("kind")
        if(kind=="leftover") {
            problems["leftover-"+problems.size]="Leftover files"
            return@pages
        }
        val h=row.text("sha256")
        require(hashName.matches(h))
        when(kind) {
            "lifecycle" -> retired.add(h)
            "missingRecord","missingContent","malformedRecord","conflict" -> {
                problems[h]=when(kind) {
                    "conflict" -> "Library conflict"
                    "missingContent" -> "Missing content"
                    else -> "Unavailable metadata · "+kind
                }
                if (inspectDamage && kind in setOf("missingRecord","malformedRecord")) {
                    val key=BookGeneration(id,h,row.text("generationId"))
                    val damaged=try { evidence(key) }
                    catch (cancel:java.util.concurrent.CancellationException) { throw cancel }
                    catch (_:Exception) { null }
                    if (damaged?.proved==true && h !in books && h !in conflicts) {
                        val cached=if (this is GateProvider) null else (hints ?: previous)?.books?.get(h)
                        books[h]=damaged.projection(cached)
                        return@pages
                    }
                    if (damaged!=null && !damaged.proved) recoverable[h]=damaged
                }
                conflicts.add(h)
            }
            "object" -> {
                val key=BookGeneration(id,h,row.text("generationId"))
                val data=row["record"]?.jsonObject ?: decode(readSmall(key.address("record"),65536))
                val record=EntryRecord(key,data)
                if (inspectDamage && "cover" in data) {
                    val good=try { cover(record)!=null }
                    catch (cancel:java.util.concurrent.CancellationException) { throw cancel }
                    catch (_:Exception) { false }
                    if (!good) problems[h]="Unavailable metadata · missing or damaged cover"
                }
                if((row["hasMetadata"] ?: row["sidecars"])==JsonPrimitive(false)) withoutSidecars.add(h)
                if(books.put(h,record)!=null) { conflicts.add(h); problems[h]="Library conflict" }
            }
            else -> error("Unrecognized inventory entry")
        }
    }
    conflicts.forEach(books::remove)
    check(cleanRevision()==rev)
    return Inventory(id,rev,books,problems,retired,System.currentTimeMillis(),withoutSidecars,recoverable=recoverable)
}

internal fun RemoteProvider.stage(op:String,kind:String,bytes:ByteArray) {
    request(Command.STAGE,buildJsonObject {
        put("kind",kind);put("length",bytes.size);put("sha256",bytes.sha())
    },op,bytes.inputStream())
}

internal fun EntryRecord.publication(revision:Long)=buildJsonObject {
    putJsonObject("scope") {
        put("action","publish"); put("expectedRevision",revision)
        put("sha256",scope.bookHash);put("generationId",scope.generationId)
        put("recordDigest",digest);put("length",length)
        put("predecessorTombstoneDigest",data.getValue("predecessorTombstoneDigest"))
    }
}

/** Only a confirmed new generation may refer to the last deletion. Older helpers
 * omit head, which is unambiguous only for a single validated tombstone. */
fun RemoteProvider.deletionHead(hash: String): String? {
    require(!readOnly && hashName.matches(hash))
    val revision = cleanRevision()
    val deleted = linkedMapOf<String, Boolean?>()
    var occupied = false
    pages(Command.SCAN, revision, buildJsonObject { put("records", true) }) { row ->
        if (row["sha256"] != JsonPrimitive(hash)) return@pages
        when (row.text("kind")) {
            "leftover" -> Unit
            "lifecycle" -> {
                val digest = row.text("digest")
                require(hashName.matches(digest) && digest !in deleted)
                deleted[digest] = when (row["head"]) {
                    null -> null
                    JsonPrimitive(true) -> true
                    JsonPrimitive(false) -> false
                    else -> error("Invalid lifecycle marker")
                }
            }
            else -> occupied = true
        }
    }
    if (occupied || cleanRevision() != revision) return null
    return deletionHeadOf(deleted)
}

internal fun deletionHeadOf(deleted: Map<String, Boolean?>): String? {
    if (null in deleted.values) return deleted.keys.singleOrNull()
    return deleted.keys.singleOrNull { deleted[it] == true }
}

fun RemoteProvider.publish(record:EntryRecord, op:String, cover:ByteArray?, input:()->InputStream,
                           previous:Inventory?=null, allowLargeSftp:Boolean=false, beforeCommit:(JsonObject)->Unit):Inventory {
    if (this is io.github.fpqc.doxa.cloudlibrary.v4.OwnerLibrary) {
        publish(record, op, cover, input, allowLargeSftp, beforeCommit = beforeCommit)
        return profileReader.catalog()
    }
    val key=record.scope
    require(record.damage==null && !readOnly && key.libraryId==state.binding.libraryId)
    val current=discover(previous).inventory
    current.books[key.bookHash]?.let {
        check(record.data["predecessorTombstoneDigest"] == JsonNull || record == it)
        confirmRecord(it)
        return current
    }
    check(key.bookHash !in current.problems)
    if(key.bookHash in current.retired && record.data["predecessorTombstoneDigest"]==JsonNull)
        throw SetupFailure("Deleted on another device. Local original kept. Add again requires confirmation.")
    if (!allowLargeSftp && needsSftpSizeWarning(state.mode, current.books.keys, listOf(key.bookHash)))
        throw SftpSizeWarning()
    input().use { stream ->
        request(Command.STAGE,buildJsonObject {
            put("kind","content");put("length",record.length);put("sha256",key.bookHash)
        },op,stream)
    }
    cover?.let { stage(op,"cover",it) }
    stage(op,"record",record.data.canonical())
    val args=record.publication(current.revision)
    beforeCommit(args)
    val proof = request(Command.COMMIT,args,op)
    profileReader?.let { reader ->
        if (proof["state"] == JsonPrimitive("duplicate")) return confirmDuplicate(args, proof)
        confirmRecord(record)
        return reader.catalog().also { check(it.books[key.bookHash] == record) }
    }
    val rev=cleanRevision()
    if(rev==current.revision+2) {
        confirmRecord(record)
        check(cleanRevision()==rev)
        return current.copy(revision=rev,checked=System.currentTimeMillis(),
            books=current.books+(key.bookHash to record),withoutSidecars=current.withoutSidecars+key.bookHash)
    }
    return discover(rebuild=true).inventory.also { check(it.books.getValue(key.bookHash).length==record.length) }
}

/** A concurrent ordinary upload may win with another immutable generation. */
fun RemoteProvider.confirmDuplicate(args: JsonObject, proof: JsonObject): Inventory {
    val scope = args.getValue("scope").jsonObject
    check(scope["predecessorTombstoneDigest"] == JsonNull && proof.text("state") == "duplicate")
    val snapshot = requireNotNull(profileReader).catalog()
    val hash = scope.text("sha256")
    val winner = snapshot.books.getValue(hash)
    check(hash !in snapshot.retired && winner.damage == null && winner.scope.bookHash == hash &&
        winner.scope.generationId == proof.text("existingGenerationId") &&
        winner.digest == proof.text("existingRecordDigest") && winner.length == scope.long("length"))
    verify(winner)
    check(cleanRevision() == snapshot.revision)
    return snapshot
}

/** A projection cannot certify a generation or authorize a transfer by itself. */
fun RemoteProvider.confirmRecord(record:EntryRecord) {
    require(state.binding.libraryId==record.scope.libraryId)
    if (record.damage!=null) {
        check(record.damage.proved && evidence(record.scope)==record.damage)
        return
    }
    val live=decode(readSmall(record.scope.address("record"),65536))
    if(live!=record.data) throw IntegrityFailure("Live record differs from catalog")
}

fun RemoteProvider.cover(record:EntryRecord):ByteArray? {
    val ref=record.data["cover"]?.jsonObject ?: return null
    require(record.scope.libraryId==state.binding.libraryId && ref.long("length") in 1L..524288L &&
        ref.text("mimeType") in setOf("image/jpeg","image/png","image/webp"))
    return readSmall(record.scope.address("cover"),524288).also {
        require(it.size.toLong()==ref.long("length") && it.sha()==ref.text("sha256"))
    }
}

/** A null destination on Shell uses hash. SFTP and eviction checks stream to a counting sink. */
fun RemoteProvider.verify(record:EntryRecord, destination:OutputStream?=null, readBack:Boolean=false,
                          progress:(Long)->Unit={}) {
    val key=record.scope
    require(key.libraryId==state.binding.libraryId)
    val rev=cleanRevision()
    confirmRecord(record)
    val args=key.address("content")
    val stream=destination!=null || readBack || state.mode==Mode.SFTP
    val digest=MessageDigest.getInstance("SHA-256")
    var count=0L
    val info=try {
        if(!stream) request(Command.HASH,args) else request(Command.READ,args,output=object:OutputStream(){
            override fun write(b:Int)=write(byteArrayOf(b.toByte()),0,1)
            override fun write(b:ByteArray,off:Int,len:Int) {
                if(len>record.length-count) throw IntegrityFailure("Length mismatch")
                digest.update(b,off,len);destination?.write(b,off,len);count+=len;progress(count)
            }
        })
    } catch (failure: IntegrityFailure) {
        if (count > 0 && count != record.length) throw IntegrityFailure("Length mismatch")
        throw failure
    }
    if(info.long("length")!=record.length || stream && count!=record.length) throw IntegrityFailure("Length mismatch")
    if(info.text("sha256")!=key.bookHash || stream && digest.digest().hex()!=key.bookHash)
        throw IntegrityFailure("Digest mismatch")
    check(cleanRevision()==rev)
}

data class Removal internal constructor(val scope:JsonObject) {
    val digest get()=scope.canonical().sha()
    val op get()=scope.text("operationId")
    val files get()=scope.getValue("files").jsonObject.size
}

/** Inspect the exact prior approval. Never issue a second delete or guess about local files. */
fun RemoteProvider.reconcileRemoval(scope: JsonObject): String {
    require(this is GateProvider && scope.text("action") == "delete" &&
        scope.text("libraryId") == state.binding.libraryId && scope.text("rootId") == state.rootId)
    val plan = Removal(scope)
    val args = buildJsonObject { put("scope", scope) }
    var proof = request(Command.STATUS, args, plan.op)
    if (proof.text("state") == "absent") return "absent"
    require(proof.text("scopeDigest") == plan.digest)
    if (proof.text("state") in setOf("published", "indeterminate")) {
        proof = request(Command.COMMIT, JsonObject(args + ("finalizeOnly" to JsonPrimitive(true))), plan.op)
    }
    require(proof.text("operationId") == plan.op && proof.text("scopeDigest") == plan.digest)
    return proof.text("state").also { require(it in setOf("aborted", "removalPending", "tombstoned", "complete")) }
}

fun RemoteProvider.prepareRemoval(record:EntryRecord,device:String,localId:String?,now:Long):Removal {
    if (profileReader != null && state.mode == Mode.SFTP)
        throw SetupFailure("Permanent deletion requires Cloud Librarian. You can remove the download or hide this book instead.")
    val key=record.scope
    check(record.damage==null && !readOnly && state.binding.libraryId==key.libraryId)
    val rev=cleanRevision()
    confirmRecord(record)
    val stat=request(Command.STAT)
    val op=java.util.UUID.randomUUID().toString()
    val all=linkedMapOf<String,JsonElement>()
    fun file(path:String,digest:String,length:Long) {
        require(hashName.matches(digest) && length>=0 && path !in all)
        all[path]=buildJsonObject { put("sha256",digest);put("length",length) }
    }
    file("objects/content",key.bookHash,record.length)
    file("objects/record.json",record.digest,record.data.canonical().size.toLong())
    record.data["cover"]?.jsonObject?.let { file("objects/cover",it.text("sha256"),it.long("length")) }
    if (this is GateProvider) {
        removalMetadata(key)?.let { file("sidecars/metadata.json", it.sha(), it.size.toLong()) }
    } else {
        for((dev,stream) in pull(key).streams()) for(d in stream.descriptors) {
            val area=if(d.text("kind")=="sealed") "sealed" else "tails/"+d.long("ordinal")
            file("sidecars/$dev/$area/"+d.text("name"),d.text("sha256"),d.long("length"))
        }
        for(p in positions(key)) {
            val bytes=p.canonical()
            file("sidecars/"+p.text("deviceId")+"/position.json",bytes.sha(),bytes.size.toLong())
        }
    }
    check(cleanRevision()==rev)
    val tomb=buildJsonObject {
        key.address().forEach { (k,v)->put(k,v) }
        put("deviceId",device);put("eventId",Uuid.generateV7().toString());put("acceptedAtMillis",now)
        put("operationId",op);put("libraryId",key.libraryId);put("recordDigest",record.digest)
        put("predecessorTombstoneDigest",record.data.getValue("predecessorTombstoneDigest"))
    }
    return Removal(buildJsonObject {
        key.address().forEach { (k,v)->put(k,v) }
        put("libraryId",key.libraryId);put("operationId",op);put("action","delete")
        put("rootId",stat["rootId"] ?: JsonPrimitive(state.binding.root.encodeToByteArray().sha()))
        put("expectedRevision",rev);put("files",JsonObject(all));put("recordDigest",record.digest)
        put("tombstone",tomb);putJsonArray("retained") {}
        putJsonArray("localEffects") { localId?.let { add(it.encodeToByteArray().sha()) } }
    })
}

fun RemoteProvider.removeConfirmed(plan:Removal,confirmation:String):String {
    require(confirmation==plan.digest && plan.scope.text("libraryId")==state.binding.libraryId)
    check(!readOnly && cleanRevision()==plan.scope.long("expectedRevision"))
    val bytes=plan.scope.canonical()
    if(bytes.size>60000) stage(plan.op,"manifest",bytes)
    val result=request(Command.DELETE,buildJsonObject {
        if(bytes.size>60000) put("manifestDigest",confirmation) else put("scope",plan.scope)
        put("confirmation",confirmation)
    },plan.op)
    require(result.text("scopeDigest")==confirmation)
    // The helper calls a completed delete "tombstoned". A failed unlink has its own outcome.
    return when (val state = result.text("state")) {
        "tombstoned" -> "complete"
        else -> state
    }
}
