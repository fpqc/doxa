package io.github.fpqc.doxa.shared

import io.github.fpqc.doxa.shared.pdf.*
import kotlinx.serialization.json.*

/**
 * Persist the returned local row before queuing a create. Decoders leave legacy rows untouched.
 * A thrown save aborts publication; this function must run under the book's write lock.
 */
fun <T> T.identifiedForPublication(
    identity: AnnotationIdentity?,
    created: Long,
    attach: T.(AnnotationIdentity) -> T,
    save: (T) -> Unit,
): T {
    if (identity != null) return this
    return attach(AnnotationIds.create(created)).also(save)
}

/** Absence means unchanged. A JSON null explicitly clears a field. Locator updates are indivisible. */
data class ReaderItemFields(val kind: String, val identity: AnnotationIdentity, val fields: JsonObject) {
    fun changesSince(prior: ReaderItemFields?): JsonObject {
        if (prior == null) return fields
        require(kind == prior.kind && identity.itemId == prior.identity.itemId &&
            identity.createdAtMillis == prior.identity.createdAtMillis)
        return buildJsonObject {
            for (key in fields.keys + prior.fields.keys) {
                if (fields[key] != prior.fields[key]) put(key, fields[key] ?: JsonNull)
            }
        }
    }
}

private fun itemFields(kind: String, identity: AnnotationIdentity?, obj: JsonObject,
                       anchors: Set<String>): ReaderItemFields {
    val locator = JsonObject(obj.filterKeys { it in anchors })
    require(locator.isNotEmpty())
    // Notes and replies have their own causal versions. Local aliases never identify remote items.
    val excluded = anchors + setOf("id","identity","note","comments","createdAt","createdAtMillis")
    return ReaderItemFields(kind, requireNotNull(identity), buildJsonObject {
        put("locator", locator)
        for ((key,value) in obj) if (key !in excluded) put(key, value)
    })
}

fun EpubBookmark.readerFields(): ReaderItemFields {
    val entry = Json.parseToJsonElement(EpubAnnotationSerializer.bookmarksToJson(listOf(this)))
        .jsonArray.single().jsonPrimitive.content
    return itemFields("bookmark", identity, Json.parseToJsonElement(entry).jsonObject,
        setOf("cfi","chapterIndex","chapterTitle","pageInChapter","totalPagesInChapter","snippet","locator"))
}

fun UserHighlight.readerFields(): ReaderItemFields {
    val entry = Json.parseToJsonElement(EpubAnnotationSerializer.highlightsToJson(listOf(this))).jsonArray.single()
    return itemFields("highlight", identity, entry.jsonObject, setOf("locator","cfi","chapterIndex","text"))
}

fun SharedPdfBookmark.readerFields(): ReaderItemFields = itemFields("bookmark", identity,
    Json.encodeToJsonElement(SharedPdfBookmark.serializer(),this).jsonObject, setOf("pageIndex","insertionId"))

private val floatFields = setOf("x","y","left","right","top","bottom","fontSize","strokeWidth","pageRelativeFontSize")

private fun JsonElement.pdfPrecision(decode: Boolean): JsonElement = when (this) {
    is JsonArray -> JsonArray(map { it.pdfPrecision(decode) })
    is JsonObject -> JsonObject(mapValues { (key,value) ->
        when {
            key !in floatFields || value == JsonNull -> value.pdfPrecision(decode)
            decode -> JsonPrimitive(value.jsonPrimitive.content.annotationFloat())
            else -> JsonPrimitive(value.jsonPrimitive.float.annotationBits())
        }
    })
    else -> this
}

fun SharedPdfAnnotation.readerFields(): ReaderItemFields {
    val obj = Json { encodeDefaults = true }.encodeToJsonElement(SharedPdfAnnotation.serializer(), this)
    return itemFields("annotation", identity, obj.pdfPrecision(false).jsonObject,
        setOf("pageIndex","points","bounds","boundsList","rangeStartIndex","rangeEndIndex"))
}

/** Apply materialized non-text fields while retaining the local alias and resolved note thread. */
fun SharedPdfAnnotation.withReaderFields(fields: JsonObject, stamp: AnnotationIdentity): SharedPdfAnnotation {
    val local = Json.encodeToJsonElement(SharedPdfAnnotation.serializer(), this).jsonObject
    val values = fields - "locator" + fields.getValue("locator").jsonObject
    require(values.keys.none { it in setOf("identity","id","comments","note","createdAt") })
    val merged = JsonObject(local + JsonObject(values).pdfPrecision(true).jsonObject)
    return Json.decodeFromJsonElement(SharedPdfAnnotation.serializer(), merged).copy(identity = stamp)
}
