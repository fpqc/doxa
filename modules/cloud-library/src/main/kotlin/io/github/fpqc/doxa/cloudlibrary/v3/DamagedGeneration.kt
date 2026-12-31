package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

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
