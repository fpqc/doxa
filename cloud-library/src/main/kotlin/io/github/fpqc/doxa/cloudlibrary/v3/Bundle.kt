package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest

internal val hashName = Regex("[a-f0-9]{64}")
internal val uuidName = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[47][a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}")
internal fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this).hex()
internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
internal fun InputStream.bounded(max:Int):ByteArray {
    val out=ByteArrayOutputStream()
    val b=ByteArray(8192)
    while(true) {
        val n=read(b,0,minOf(b.size,max-out.size()+1))
        if(n<0) return out.toByteArray()
        require(out.size()+n<=max)
        out.write(b,0,n)
    }
}
internal fun JsonObject.text(key:String) = getValue(key).jsonPrimitive.also { require(it.isString) }.content
internal fun JsonObject.long(key:String) = getValue(key).jsonPrimitive.also { require(!it.isString) }.long

class SetupFailure(val reason:String):IOException(reason)
enum class Architecture(val target:String, val helperName:String) {
    X64("x86_64-unknown-linux-musl","x86_64"),
    ARM64("aarch64-unknown-linux-musl","aarch64"),
    ARM32("armv7-unknown-linux-musleabihf","arm");

    companion object {
        fun detect(reply:ByteArray):Architecture {
            if(reply.size !in 1..65) throw SetupFailure("Invalid architecture reply")
            val raw=reply.decodeToString(throwOnInvalidSequence=true).removeSuffix("\n")
            return when(raw) {
                "x86_64" -> X64
                "aarch64" -> ARM64
                "armv7l","armv8l" -> ARM32
                else -> {
                    val display=raw.take(64).map { if(it in ' '..'~') it else '?' }.joinToString("")
                    throw SetupFailure("Unsupported helper architecture: $display")
                }
            }
        }
    }
}

@ConsistentCopyVisibility
data class Artifact internal constructor(
    val architecture:Architecture, val version:String, val buildId:String, val size:Int, val digest:String
) {
    val path get()=".local/lib/doxa-remote/$digest/doxa-remote"
}

/** Asset paths are selected from a closed target set. The APK supplies the trust anchor. */
class HelperBundle(private val open:(String)->InputStream) {
    private val entries:Map<Architecture,Artifact> by lazy {
        val manifest=Json.parseToJsonElement(open("manifest.json").use { it.bounded(16384) }
            .decodeToString(throwOnInvalidSequence=true)).jsonObject
        require(manifest.long("schema")==3L && manifest.text("minProtocol")=="1.0" &&
            manifest.text("maxProtocol")=="1.0" && manifest.text("protocol")=="1.0")
        val version=manifest.text("version")
        val buildId=manifest.text("sourceDigest")
        require(version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) && hashName.matches(buildId))
        require(manifest.text("sourceRevision").matches(Regex("[a-f0-9]{40}")))
        val entries=manifest.getValue("targets").jsonObject
        require(entries.keys==Architecture.entries.map { it.target }.toSet())
        Architecture.entries.associateWith { arch ->
            val row=entries.getValue(arch.target).jsonObject
            require(row.text("target")==arch.target && row.text("architecture")==arch.target.substringBefore('-'))
            val hash=row.text("sha256")
            val size=row.long("length")
            require(hashName.matches(hash) && size in 1..16_777_216L)
            Artifact(arch,version,buildId,size.toInt(),hash)
        }.also { require(it.values.map(Artifact::digest).distinct().size==it.size) }
    }
    fun artifact(architecture:Architecture)=entries.getValue(architecture)
    internal fun bytes(entry:Artifact):ByteArray {
        require(entry==artifact(entry.architecture))
        val b=open(entry.architecture.target).use { it.bounded(entry.size) }
        if(b.size!=entry.size || b.sha()!=entry.digest) throw SetupFailure("Bundled helper verification failed")
        return b
    }
}
