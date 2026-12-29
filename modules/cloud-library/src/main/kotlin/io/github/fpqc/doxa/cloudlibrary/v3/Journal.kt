package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.util.UUID

internal const val SEGMENT_LIMIT=4194304

/** Checkpoint and rows are persisted together. The digest covers each original canonical envelope. */
@Serializable
data class Journal(val scope:BookGeneration,val segments:List<JsonObject> = emptyList()) {
    fun history() = EventHistory(scope,streams().values.flatMap { it.events })
    internal fun streams():Map<String,StreamState> {
        val streams=mutableMapOf<String,StreamState>()
        segments.forEach { env ->
            val device=env.text("deviceId")
            streams.getOrPut(device) { StreamState(scope,device) }.accept(env)
        }
        return streams
    }
}

internal class StreamState(val key:BookGeneration,val device:String) {
    val events=mutableListOf<LibraryEvent>()
    private val tail=mutableListOf<JsonElement>()
    private var previous:JsonElement=JsonNull
    private var sealed:JsonElement=JsonNull
    private var ordinal=0L
    private var bytes=0
    val descriptors=mutableListOf<JsonObject>()
    val sequence get()=events.size.toLong()

    fun envelope(rows:List<LibraryEvent>):JsonObject {
        val seal=rows.isEmpty()
        val body=if(seal) JsonArray(tail.toList()) else JsonArray(rows.map { decode(it.row()) })
        return buildJsonObject {
            put("schema",3);put("libraryId",key.libraryId);put("bookHash",key.bookHash)
            put("generationId",key.generationId);put("deviceId",device)
            put("ordinal",ordinal);put("previousBatch",previous);put("previousSealed",sealed)
            put("kind",if(seal) "sealed" else "batch")
            put("firstSequence",if(seal) sequence+1-tail.size else sequence+1)
            put("lastSequence",sequence+rows.size);put("events",body)
        }
    }

    fun accept(env:JsonObject):JsonObject {
        val content=env.canonical()
        require(content.size<=SEGMENT_LIMIT)
        val digest=content.sha()
        val body=env.getValue("events").jsonArray
        require(body.size in 1..512)
        val seal=env.text("kind")=="sealed"
        val rows=if(seal) emptyList() else body.map { LibraryEvent.read(it.canonical()) }
        require(envelope(rows)==env)
        val first=env.long("firstSequence")
        val last=env.long("lastSequence")
        val descriptor=buildJsonObject {
            for(k in listOf("deviceId","kind","ordinal","previousSealed","previousBatch","firstSequence","lastSequence"))
                put(k,env.getValue(k))
            put("sha256",digest)
            put("name",if(seal) "$ordinal-$digest.json" else "$first-$last-$digest.json")
            put("length",content.size)
        }
        if(seal) {
            previous=JsonNull;sealed=JsonPrimitive(digest);ordinal++;tail.clear();bytes=0
        } else {
            require(tail.size+rows.size<=512)
            for(row in rows) {
                require(row.device==device && row.scope==key && row.sequence==sequence+1)
                events.add(row)
                bytes+=row.row().size+1
            }
            require(bytes<=SEGMENT_LIMIT-1024)
            previous=JsonPrimitive(digest);tail.addAll(body)
        }
        descriptors.add(descriptor)
        return descriptor
    }

    fun next(rows:List<LibraryEvent>):JsonObject {
        val available=SEGMENT_LIMIT-1024-bytes
        var total=0
        val batch=rows.take(512-tail.size).takeWhile { total+=it.row().size+1;total<=available }
        require(batch.isNotEmpty() || tail.isNotEmpty())
        return envelope(batch)
    }
}

fun RemoteProvider.pull(key:BookGeneration, cached:Journal?=null):Journal {
    require(key.libraryId==state.binding.libraryId)
    val rev=cleanRevision()
    val index=mutableListOf<JsonObject>()
    if(this is SftpProvider) index.addAll(listSegments(key))
    else pages(Command.EVENT_LIST,rev,key.address()) { index.add(it) }
    val prior=cached?.takeIf { it.scope==key }?.let {
        runCatching { it.streams();it.segments.associateBy { e->e.canonical().sha() } }.getOrNull()
    }.orEmpty()
    val streams=mutableMapOf<String,StreamState>()
    val segments=index.map { info ->
        val device=info.text("deviceId")
        val digest=info.text("sha256")
        require(hashName.matches(digest))
        val env=prior[digest] ?: decode(readSmall(buildJsonObject {
            key.address("segment").forEach { (k,v)->put(k,v) }
            put("deviceId",device);put("segmentDigest",digest)
        },SEGMENT_LIMIT))
        val descriptor=streams.getOrPut(device) { StreamState(key,device) }.accept(env)
        if(this is SftpProvider) require(info.all { descriptor[it.key]==it.value })
        else require(descriptor-"length"==info-"length")
        env
    }
    check(cleanRevision()==rev)
    return Journal(key,segments)
}

fun RemoteProvider.push(journal:Journal,device:String,pending:List<LibraryEvent>,
                        beforeCommit:(String,JsonObject)->Unit):Journal {
    val key=journal.scope
    require(!readOnly && key.libraryId==state.binding.libraryId)
    val stream=journal.streams()[device] ?: StreamState(key,device)
    val result=journal.segments.toMutableList()
    val remaining=pending.sortedBy { it.sequence }.dropWhile {
        if(it.sequence>stream.sequence) false else {
            require(stream.events[(it.sequence-1).toInt()]==it);true
        }
    }
    var sent=0
    while(sent<remaining.size) {
        val env=stream.next(remaining.subList(sent,remaining.size))
        val start=stream.sequence
        val info=stream.accept(env)
        val rev=cleanRevision()
        val op=UUID.randomUUID().toString()
        stage(op,"segment",env.canonical())
        val args=buildJsonObject { putJsonObject("scope") {
            key.address().forEach { (k,v)->put(k,v) }
            put("expectedRevision",rev);put("action","append")
            put("deviceId",device);put("segmentDigest",info.text("sha256"))
        } }
        beforeCommit(op,args)
        val proof=request(Command.APPEND,args,op)
        require(proof.text("state")=="complete" && proof["segmentDigest"]==info["sha256"])
        result.add(env);sent+=(stream.sequence-start).toInt()
    }
    return pull(key,Journal(key,result)).also { check(it.history().facts.containsAll(pending)) }
}

fun RemoteProvider.positions(key:BookGeneration):List<JsonObject> {
    require(key.libraryId==state.binding.libraryId)
    val result=mutableListOf<JsonObject>()
    val rev=cleanRevision()
    pages(Command.EVENT_LIST,rev,JsonObject(key.address()+("positions" to JsonPrimitive(true)))) { info ->
        val row=decode(readSmall(buildJsonObject {
            key.address("position").forEach { (k,v)->put(k,v) };put("deviceId",info.text("deviceId"))
        },16384))
        require(row["deviceId"]==info["deviceId"] && row.text("bookHash")==key.bookHash &&
            row.text("libraryId")==key.libraryId && row.text("generationId")==key.generationId &&
            row.long("sequence")>0 && row.long("updatedAtMillis")>=0 && row.long("schema")==3L)
        result.add(row)
    }
    check(rev==cleanRevision())
    return result
}
