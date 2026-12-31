package io.github.fpqc.doxa

import android.util.AtomicFile
import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

@Serializable internal data class SavedStream(
    val journal:Journal,
    val pending:List<String> = emptyList(),
    val position:JsonObject?=null,
    val fingerprints:Map<String,String> = emptyMap(),
    val profile:String?=null,
    val consumed:Map<String,String> = emptyMap()
)

/** Persist the profile archive and the exact acknowledged local edits together. */
@Serializable
private data class ReadingCheckpoint(
    val version: Int,
    val scope: BookGeneration,
    val profileKey: String,
    val profile: String,
    val fingerprints: Map<String, String>,
    val consumed: Map<String, String>
)

internal class ReadingCheckpointFile(
    private val file: AtomicFile, private val scope: BookGeneration, private val key: String?
) {
    private fun decode(bytes: ByteArray): SavedStream {
        val value = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        val state = if ("version" in value) {
            val data = Json.decodeFromJsonElement<ReadingCheckpoint>(value)
            require(data.version == 1 && data.scope == scope && data.profileKey == key)
            SavedStream(Journal(scope), fingerprints = data.fingerprints, profile = data.profile, consumed = data.consumed)
        } else Json.decodeFromJsonElement<SavedStream>(value)
        require(state.journal.scope == scope)
        if (key != null) {
            // An old, populated device journal has no trustworthy profile attribution.
            require(state.journal.segments.isEmpty() && state.pending.isEmpty() && state.position == null)
            val archive = Json.parseToJsonElement(requireNotNull(state.profile)).jsonObject
            require(archive["key"] == JsonPrimitive(key))
            require(Json.decodeFromJsonElement<BookGeneration>(archive.getValue("book")) == scope)
            archive.getValue("rows").jsonArray
        } else require(state.profile == null)
        return state
    }

    fun read(): SavedStream {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return SavedStream(Journal(scope))
        return try {
            decode(file.readFully())
        } catch (_: Exception) {
            throw SetupFailure(cloudText(R.string.cl_lib_saved_annotation_history_is_damaged_local_edits_were))
        }
    }

    fun write(state: SavedStream) {
        val data = if (key == null) Json.encodeToString(state) else Json.encodeToString(
            ReadingCheckpoint(1, scope, key, requireNotNull(state.profile), state.fingerprints, state.consumed)
        )
        val bytes = data.encodeToByteArray()
        require(decode(bytes) == state)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (failure: Throwable) {
            file.failWrite(out)
            throw failure
        }
        // AtomicFile can log a failed rename without throwing. Never acknowledge
        // edits in preferences until the expected checkpoint is readable.
        check(file.readFully().contentEquals(bytes))
    }
}
