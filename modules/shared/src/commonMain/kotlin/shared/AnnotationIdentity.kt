package io.github.fpqc.doxa.shared

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.uuid.Uuid

/** Local identity survives layout projection and legacy export. The event log owns accepted times. */
@Serializable
data class AnnotationIdentity(
    val itemId: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val authorDeviceId: String,
    val deviceId: String,
    val eventId: String,
    val noteHeads: List<String> = emptyList(),
) {
    fun edited(now: Long = AnnotationIds.now()) = copy(
        updatedAtMillis = maxOf(createdAtMillis, now),
        deviceId = AnnotationIds.device,
        eventId = AnnotationIds.next(),
    )

    fun json() = Json.encodeToJsonElement(serializer(), this)
}

object AnnotationIds {
    // Android installs the durable, non-backed-up id before opening a reader.
    var device: String = Uuid.random().toString()
        private set

    fun install(id: String) {
        require(Uuid.parse(id).toString() == id && id[14] == '4')
        device = id
    }

    fun now() = Clock.System.now().toEpochMilliseconds()
    fun next() = Uuid.generateV7().toString()
    fun create(created: Long = now()): AnnotationIdentity {
        val time = created.takeIf { it > 0 } ?: now()
        return AnnotationIdentity(next(), time, time, device, device, next())
    }

    fun decode(value: JsonElement?): AnnotationIdentity? =
        value?.takeUnless { it is JsonNull }?.let { Json.decodeFromJsonElement(AnnotationIdentity.serializer(), it) }
}

fun AnnotationIdentity?.afterEdit(created: Long = 0L) =
    (this ?: AnnotationIds.create(created)).edited()

fun Float.annotationBits(): String {
    require(isFinite())
    return toBits().toUInt().toString(16).padStart(8, '0')
}

fun String.annotationFloat(): Float {
    require(length == 8 && all { it in '0'..'9' || it in 'a'..'f' })
    return Float.fromBits(toUInt(16).toInt()).also { require(it.isFinite()) }
}
