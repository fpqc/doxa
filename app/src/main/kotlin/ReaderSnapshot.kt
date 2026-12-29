package io.github.fpqc.doxa

import android.util.AtomicFile
import androidx.compose.runtime.*
import io.github.fpqc.doxa.cloudlibrary.v3.*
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

import io.github.fpqc.doxa.shared.pdf.PdfAnnotationKind
import io.github.fpqc.doxa.shared.EpubAnnotationSerializer as Epub

internal data class Mark(val data:ReaderItemFields,val note:String?=null)

private val emptyThread = JsonArray(emptyList())

internal fun ProjectedItem.renderedFields(): JsonObject =
    if (fields["thread"] == emptyThread) JsonObject(fields - "thread") else fields

internal fun Mark.changedFields(previous: JsonObject?): JsonObject = buildJsonObject {
    for ((key, value) in data.fields) if (previous?.get(key) != value) put(key, value)
    // Local PDF files omit empty comment lists. Omission in a sparse edit means unchanged.
    if (data.kind == "annotation" && "thread" !in data.fields &&
        (previous?.get("thread") as? JsonArray)?.isNotEmpty() == true) put("thread", emptyThread)
}

/** Null skips publication. An empty list starts a new branch without claiming unseen edits. */
internal fun Mark.noteParents(
    base: ProjectedItem?, known: ProjectedItem?, version: (String) -> LibraryEvent?
): List<String>? {
    // A permission change fences the old checkpoint, but the Room mark still records
    // which versions were displayed. A peer may already have superseded those versions.
    val prior = if (base != null) base.notes?.versions.orEmpty() else {
        val ids = data.identity.noteHeads
        if (ids.size > 1) return null
        val seen = ids.singleOrNull()?.let(version)?.takeIf { it.item == data.identity.itemId }
        if (seen == null && known?.notes?.versions?.any { it.noteText == note } == true) return null
        listOfNotNull(seen)
    }
    if (prior.size > 1 || note == prior.firstOrNull()?.noteText) return null
    return prior.map { it.id }
}

private fun String?.array()=if(isNullOrBlank()) JsonArray(emptyList()) else Json.parseToJsonElement(this).jsonArray

private class PdfFiles(desk:PrimaryLibrary,val id:String) {
    val ink=PdfAnnotationRepository(desk.context)
    val highlights=PdfHighlightRepository(desk.context)
    val boxes=PdfTextBoxRepository(desk.context)
    fun read()=buildJsonObject {
        fun part(key:String,file:File?) {
            if(file!=null && file.exists()) put(key,file.readText().array())
        }
        part("ink",ink.getAnnotationFileForSync(id))
        part("highlights",highlights.getFileForSync(id))
        part("textBoxes",boxes.getFileForSync(id))
    }
    suspend fun save(before:JsonObject,rows:List<SharedPdfAnnotation>) {
        val data=SharedPdfAnnotationSidecarCodec.legacyAndroidDataFromAnnotations(rows)
        val strokes=AnnotationSerializer.fromJson(data["ink"]?.toString() ?: "[]")
        val marks=HighlightSerializer.fromJson(data["highlights"]?.toString() ?: "[]")
        val texts=TextBoxSerializer.fromJson(data["textBoxes"]?.toString() ?: "[]")
        check(strokes.values.sumOf { it.size }+marks.size+texts.size==rows.size)
        check(read()==before)
        if(before["ink"]!=data["ink"]) ink.saveAnnotations(id,strokes)
        if(before["highlights"]!=data["highlights"]) highlights.saveHighlights(id,marks)
        if(before["textBoxes"]!=data["textBoxes"]) boxes.saveTextBoxes(id,texts)
    }
}

internal class ReaderSnapshot private constructor(
    val entries:List<Mark>,
    val write:suspend (List<Mark>)->Unit
) {
    suspend fun apply(desk:PrimaryLibrary,projected:BookProjection) {
        val local=entries.associateBy { it.data.identity.itemId }
        val result=local.toMutableMap()
        for((id,item) in projected.items) {
            val old=local[id]
            if(old!=null && !(desk.remote.profileReader?.canWriteReading ?: !desk.remote.readOnly)) continue
            if(item.deleted) { result.remove(id);continue }
            val e=item.origin
            val heads=item.notes?.versions.orEmpty()
            val stamp=AnnotationIdentity(id,e.created,e.updated,e.device,e.device,e.id,heads.map { it.id })
            val mark=Mark(ReaderItemFields(e.kind,stamp,item.renderedFields()),heads.firstOrNull()?.noteText)
            if(old?.data?.fields!=mark.data.fields || old.note!=mark.note || old.data.identity.noteHeads!=stamp.noteHeads)
                result[id]=mark
        }
        if(result!=local) write(result.values.toList())
    }
    companion object {
        suspend fun capture(desk:PrimaryLibrary,row:RecentFileItem):ReaderSnapshot {
            val id=row.bookId
            val store=desk.store
            var bookmarks=row.bookmarksJson
            var highlights=row.highlightsJson
            suspend fun pins(json:String) {
                if(json==bookmarks) return
                check(store.getFileByBookId(id)?.bookmarksJson==bookmarks)
                store.updateBookmarks(id,json)
                bookmarks=json
            }
            if(row.type in PDF_VIEWER_FILE_TYPES) {
                val files=PdfFiles(desk,id)
                var raw=files.read()
                val annotations=SharedPdfAnnotationSidecarCodec.annotationsFromData(raw)
                check(annotations.size==raw.values.sumOf { it.jsonArray.size })
                val marks=loadPdfBookmarksFromJson(bookmarks)
                check(marks.size==bookmarks.array().size)
                val identified=annotations.map { if(it.identity==null) it.copy(identity=AnnotationIds.create()) else it }
                val pins=marks.map { if(it.identity==null) it.copy(identity=AnnotationIds.create()) else it }
                if(pins!=marks.toList()) pins(serializePdfBookmarksToJson(pins))
                if(identified!=annotations) { files.save(raw,identified);raw=files.read() }
                val items=pins.map {
                    val f=SharedPdfBookmark(it.pageIndex,it.title,0,it.identity,it.insertionId).readerFields()
                    Mark(f.copy(fields=JsonObject(f.fields+("totalPages" to JsonPrimitive(it.totalPages)))))
                }+identified.map { a ->
                    val f=a.readerFields()
                    Mark(if(a.comments.isEmpty()) f else f.copy(fields=JsonObject(f.fields+("thread" to Json.encodeToJsonElement(a.comments)))),a.note)
                }
                return ReaderSnapshot(items) { after ->
                    val (books,drawings)=after.partition { it.data.kind=="bookmark" }
                    val restored=books.map {
                        val f=it.data.fields
                        val loc=f.getValue("locator").jsonObject
                        LegacyPdfPageBookmark(loc.getValue("pageIndex").jsonPrimitive.int,f["label"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            f.getValue("totalPages").jsonPrimitive.int,it.data.identity,loc["insertionId"]?.jsonPrimitive?.contentOrNull)
                    }
                    val rows=drawings.map { mark ->
                        val f=mark.data
                        require(f.kind=="annotation")
                        val seed=identified.find { it.identity?.itemId==f.identity.itemId }
                            ?: SharedPdfAnnotation(f.identity.itemId,0,PdfAnnotationKind.HIGHLIGHT,colorArgb=0)
                        seed.withReaderFields(JsonObject(f.fields-"thread"),f.identity).copy(note=mark.note,
                            comments=f.fields["thread"]?.let { Json.decodeFromJsonElement<List<SharedPdfAnnotationComment>>(it) }.orEmpty())
                    }
                    if(rows!=identified) files.save(raw,rows)
                    if(restored!=pins) pins(serializePdfBookmarksToJson(restored))
                }
            }
            val books=Epub.parseBookmarksJson(bookmarks).toList()
            val marks=Epub.parseHighlightsJson(highlights)
            check(books.size==bookmarks.array().size && marks.size==highlights.array().size)
            val identified=books.map { if(it.identity==null) it.copy(identity=AnnotationIds.create(it.createdAtMillis)) else it }
            val colored=marks.map { if(it.identity==null) it.copy(identity=AnnotationIds.create()) else it }
            suspend fun colors(json:String) {
                if(json==highlights) return
                check(store.getFileByBookId(id)?.highlightsJson==highlights)
                store.updateHighlights(id,json)
                highlights=json
            }
            if(identified!=books) pins(Epub.bookmarksToJson(identified))
            if(colored!=marks) colors(Epub.highlightsToJson(colored))
            val items=identified.map { Mark(it.readerFields()) }+colored.map { Mark(it.readerFields(),it.note) }
            return ReaderSnapshot(items) { after ->
                fun Mark.json():String {
                    val stamp=data.identity
                    return buildJsonObject {
                        for((k,v) in data.fields-"locator"+data.fields.getValue("locator").jsonObject) put(k,v)
                        put("identity",stamp.json())
                        put("createdAtMillis",stamp.createdAtMillis)
                        if(data.kind=="highlight") {
                            put("id",colored.find { it.identity?.itemId==stamp.itemId }?.id ?: stamp.itemId)
                            note?.let { put("note",it) }
                        }
                    }.toString()
                }
                val (b,h)=after.partition { it.data.kind=="bookmark" }
                val decoded=Epub.parseBookmarkEntries(b.map { it.json() })
                check(decoded.size==b.size)
                val decodedMarks=h.map { require(it.data.kind=="highlight");requireNotNull(Epub.parseHighlightJson(it.json())) }
                if(decoded!=identified.toSet()) pins(Epub.bookmarksToJson(decoded))
                if(decodedMarks!=colored) colors(Epub.highlightsToJson(decodedMarks))
            }
        }
    }
}
