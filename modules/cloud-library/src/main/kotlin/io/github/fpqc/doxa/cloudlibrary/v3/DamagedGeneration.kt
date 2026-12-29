package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.InputStream
import java.util.UUID
import kotlin.uuid.Uuid

/** A diagnostic projection, never bytes to write back as record.json. */
@Serializable
data class DamagedGeneration(val key:BookGeneration, val evidence:JsonObject) {
    val length get()=evidence.long("length")
    val proved get()=evidence.text("state")=="complete"
    val digest get()=evidence.text("recordDigest")
    init {
        require(evidence.text("libraryId")==key.libraryId && evidence.text("generationId")==key.generationId &&
            evidence.text("sha256")==key.bookHash && length>0 && hashName.matches(digest) &&
            uuidName.matches(evidence.text("operationId")) && hashName.matches(evidence.text("scopeDigest")) &&
            evidence.text("state") in setOf("complete","missingReceipt"))
        val fence=evidence.getValue("predecessorTombstoneDigest")
        require(fence==JsonNull || hashName.matches(evidence.text("predecessorTombstoneDigest")))
    }

    fun trusted(previous:EntryRecord?)=previous?.takeIf {
        it.scope==key && it.digest==digest && it.length==length &&
            it.data["predecessorTombstoneDigest"]==evidence["predecessorTombstoneDigest"]
    }
    internal fun projection(previous:EntryRecord?):EntryRecord {
        check(proved)
        val cached=trusted(previous)
        val fields=cached?.data ?: buildJsonObject {
            put("schema",3); put("libraryId",key.libraryId); put("generationId",key.generationId)
            put("sha256",key.bookHash); put("length",length); put("originalFilename",key.bookHash.take(12))
            put("format","UNKNOWN"); put("importedAtMillis",0); put("extractionStatus","unavailable")
            putJsonObject("provenance") { put("kind","receipt"); put("id",evidence.text("operationId")) }
            put("predecessorTombstoneDigest",evidence.getValue("predecessorTombstoneDigest"))
        }
        return EntryRecord(key,fields,this)
    }
}

internal fun RemoteProvider.evidence(key:BookGeneration):DamagedGeneration {
    require(key.libraryId==state.binding.libraryId)
    return DamagedGeneration(key,request(Command.HASH,key.address("membership")))
}

/** Bind the warning to a specific live generation, revision and evidence. No file may be removed. */
data class RecoveryPlan internal constructor(val damaged:DamagedGeneration,val fence:Removal,
                                            val replacement:EntryRecord,val upload:String)

fun RemoteProvider.prepareRecovery(damaged:DamagedGeneration, source:EntryRecord, device:String, now:Long):RecoveryPlan {
    val k=damaged.key
    val rev=cleanRevision()
    check(!readOnly && !damaged.proved && evidence(k)==damaged)
    require(source.scope==k && source.length==damaged.length && source.format!="UNKNOWN")
    val op=UUID.randomUUID().toString()
    val tomb=buildJsonObject {
        put("libraryId",k.libraryId); put("operationId",op); put("deviceId",device)
        put("eventId",Uuid.generateV7().toString()); put("acceptedAtMillis",now)
        put("sha256",k.bookHash); put("generationId",k.generationId); put("recordDigest",damaged.digest)
        put("predecessorTombstoneDigest",damaged.evidence.getValue("predecessorTombstoneDigest"))
    }
    val stat=request(Command.STAT)
    val plan=Removal(buildJsonObject {
        put("libraryId",k.libraryId); put("operationId",op); put("action","delete")
        put("rootId",stat["rootId"] ?: JsonPrimitive(state.binding.root.encodeToByteArray().sha()))
        put("sha256",k.bookHash); put("generationId",k.generationId); put("recordDigest",damaged.digest)
        put("expectedRevision",rev); put("tombstone",tomb)
        putJsonObject("files") {}; putJsonArray("localEffects") {}; putJsonArray("retained") { add("generation") }
    })
    val fresh=EntryRecord.create(k.copy(generationId=Uuid.generateV7().toString()),damaged.length,
        source.name,source.format,buildJsonObject {},now,predecessor=tomb.canonical().sha())
    check(cleanRevision()==rev)
    return RecoveryPlan(damaged,plan,fresh,UUID.randomUUID().toString())
}

fun RemoteProvider.recoverAsNew(plan:RecoveryPlan,confirmation:String,input:()->InputStream):EntryRecord {
    val r=plan.replacement
    val k=plan.damaged.key
    val rev=plan.fence.scope.long("expectedRevision")
    check(!readOnly && confirmation==plan.fence.digest && cleanRevision()==rev)
    check(evidence(k)==plan.damaged && !plan.damaged.proved)
    check(r.scope.libraryId==k.libraryId && r.scope.bookHash==k.bookHash && r.scope.generationId!=k.generationId &&
        r.length==plan.damaged.length && r.data.text("predecessorTombstoneDigest")==plan.fence.scope.getValue("tombstone").jsonObject.canonical().sha())
    // Both transports independently hash the stage before retirement. No local or remote unlink.
    input().use {
        request(Command.STAGE,buildJsonObject {
            put("kind","content"); put("length",r.length); put("sha256",k.bookHash)
        },plan.upload,it)
    }
    stage(plan.upload,"record",r.encoded())
    check(removeConfirmed(plan.fence,confirmation)=="retained")
    check(cleanRevision()==rev+2)
    request(Command.COMMIT,r.publication(rev+2),plan.upload)
    confirmRecord(r)
    check(cleanRevision()==rev+4)
    return r
}
