package io.github.fpqc.doxa.cloudlibrary.v3

import io.github.fpqc.doxa.cloudlibrary.v4.GateAdmin
import io.github.fpqc.doxa.cloudlibrary.v4.GateGrant
import io.github.fpqc.doxa.cloudlibrary.v4.GateProvider
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerIdentity
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerLibrary
import io.github.fpqc.doxa.cloudlibrary.v4.OwnerFallback
import io.github.fpqc.doxa.cloudlibrary.v4.FallbackPublication
import io.github.fpqc.doxa.cloudlibrary.v4.LinkIdentity
import io.github.fpqc.doxa.cloudlibrary.v4.claimDevice
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.Closeable
import java.util.UUID

@Serializable enum class Mode { SHELL, SFTP, RESTRICTED }
@Serializable data class Binding(
    val host:String, val port:Int, val account:String, val fingerprint:String,
    val root:String, val libraryId:String
) {
    init {
        require(host.isNotBlank() && account.isNotBlank() && port in 1..65535 && fingerprint.startsWith("SHA256:"))
        safePath(root)
        require(uuidName.matches(libraryId))
    }
}

@Serializable data class ConnectionState(
    val binding:Binding, val mode:Mode, val activeDigest:String?=null,
    val sftpWarningAccepted:Boolean=false, val installed:List<ArtifactRecord> = emptyList(),
    val rootId: String? = null,
    val profileKey: String? = null, val profileId: String? = null,
    // Cached reader restriction for offline use. Live permissions still come from the gate.
    val readerRole: String? = null,
    val grantId: String? = null, val grantFingerprint: String? = null, val accessRevision: Long? = null
)
@Serializable data class ArtifactRecord(val digest:String,val length:Int) {
    init { require(hashName.matches(digest)&&length in 1..16777216) }
}

const val SINGLE_WRITER_WARNING="This server cannot prevent simultaneous writes. Use only one device at a time to make changes, including in Shell mode."
internal val requiredDirs=setOf("objects","staging","sidecars","operations","lifecycle")
private val requiredFiles=setOf("library.json","lock","revision")
private const val BASE=".local/lib/doxa-remote"

// Account-wide, including installations unknown to this device. SFTP cannot
// lock out a simultaneous install or external SSH clients. Keep single-writer discipline.
private fun Host.helperFiles(): List<String> {
    try {
        val start = home
        var path = if (start == "/") "" else safePath(start)
        for (part in BASE.split('/')) {
            path += "/$part"
            val entry = stat(path) ?: return emptyList()
            require(entry.directory)
        }
        return list(path)
    } catch (e: Exception) {
        throw SetupFailure("Cannot verify that the Doxa helper is absent from this SSH account. SFTP-only access is paused.")
    }
}

internal fun Host.requireHelperAbsent() {
    if (helperFiles().isNotEmpty()) throw SetupFailure("Doxa helper detected. Reconnect to use Shell. Pending changes are kept.")
}

internal fun Host.storeHeader(root:String, profiles:Boolean, fallback:Boolean=false):JsonObject? {
    checkDirectory(root)
    val names=list(root).toSet()
    if(names.isEmpty()) return null
    require(!fallback || profiles)
    val required=requiredDirs+requiredFiles+(if(profiles) setOf("profiles") else emptySet())+
        (if(fallback) setOf("users", "grants", "handoffs") else emptySet())
    val allowed=required+"catalog"+(if(fallback) setOf("links") else emptySet())
    if(!names.containsAll(required)||!allowed.containsAll(names))
        throw SetupFailure("Expected an empty directory or an unmixed Doxa v${if(profiles) 4 else 3} library. No files were changed.")
    for(name in names) {
        val a=stat("$root/$name") ?: throw SetupFailure("Incomplete library")
        require(if(name in requiredFiles) a.regular else a.directory)
    }
    return decode(get("$root/library.json").use { it.bounded(65536) })
}

internal fun Host.inspect(root:String):String? {
    val meta = storeHeader(root, profiles = false) ?: return null
    if(meta.long("schema")!=3L||meta.long("encoding")!=1L)
        throw SetupFailure("Only Doxa library schema 3 is supported.")
    if(meta["layout"]!=JsonPrimitive("bundle1")) throw SetupFailure("Unsupported pre-release library layout. Select a new empty folder. No files were changed.")
    require(meta.keys==setOf("schema","encoding","libraryId","createdAtMillis","layout")&&meta.long("createdAtMillis")>=0)
    return meta.text("libraryId").also { require(uuidName.matches(it)) }
}

enum class Approval { INSTALL, EXECUTE, SFTP_ONLY }

// An account can need a key before a library exists. Keep the standalone utility
// outside BASE: the presence of library executables fences personal SFTP.
internal const val KEY_TOOLS = ".local/lib/doxa-key-setup"
internal class Installer(private val host:Host,private val bundle:HelperBundle,private val root:String?,
                         private val keySetup:Boolean=false) {
    private val directory get() = if (keySetup) KEY_TOOLS else BASE
    private val home get()=safePath(host.home)
    internal fun checkTree(create:Boolean):Int {
        val base="$home/$directory"
        if (root != null) require(root!=home && !root.startsWith("$base/") && !base.startsWith("$root/") && base!=root)
        val uid=host.stat(home)?.uid ?: throw SetupFailure("Cannot establish home ownership")
        var path=""
        for(part in base.drop(1).split('/')){
            path+="/$part"
            var entry=host.stat(path)
            if(entry==null&&path.startsWith("$home/")){
                if(!create) return uid
                host.mkdir(path)
                host.chmod(path,448)
                entry=host.stat(path)
            }
            if(entry==null||!entry.directory||entry.mode and 18!=0)
                throw SetupFailure("Unsafe helper directory permissions")
            if(entry.uid!=uid && !(entry.uid==0 && home.startsWith("$path/")))
                throw SetupFailure("Unexpected helper directory owner")
        }
        return uid
    }
    fun verify(record:ArtifactRecord):Boolean {
        val uid=checkTree(false)
        val path="$home/$directory/${record.digest}/doxa-remote"
        val parent=path.substringBeforeLast('/')
        val directory=host.stat(parent)?:return false
        val file=host.stat(path)?:throw SetupFailure("Incomplete helper directory")
        if(file.uid!=uid||directory.uid!=uid) throw SetupFailure("Unexpected helper file owner")
        if(!directory.directory||directory.mode!=448||!file.regular||file.mode!=448||
            file.size!=record.length.toLong()||host.list(parent)!=listOf("doxa-remote"))
            throw SetupFailure("Unexpected helper contents or permissions")
        if(host.get(path).use { it.bounded(record.length) }.sha()!=record.digest)
            throw SetupFailure("Installed helper digest mismatch")
        return true
    }
    fun install(entry:Artifact) {
        val bytes=bundle.bytes(entry)
        val rec=ArtifactRecord(entry.digest,entry.size)
        checkTree(true)
        if(verify(rec)) return
        val tmp="$home/$directory/.stage-${UUID.randomUUID()}"
        host.mkdir(tmp)
        host.chmod(tmp,448)
        require(host.stat(tmp)?.mode==448)
        val file="$tmp/doxa-remote"
        host.put(file,bytes.inputStream())
        require(host.get(file).use { it.bounded(entry.size) }.sha()==entry.digest)
        host.chmod(file,448)
        val destination="$home/$directory/${entry.digest}"
        require(host.stat(destination)==null)
        host.rename(tmp,destination)
        require(verify(rec))
    }

}

class RemoteSetup internal constructor(
    internal val host:Host,internal val bundle:HelperBundle,internal val endpoint:Binding,
    private val queue:TransferQueue
):Closeable {
    private var active=false

    internal fun openGate(grant: GateGrant): GateProvider = queue.handoff(reconnect = true) {
        check(!active && grant.owner.binding == endpoint)
        GateProvider.open(host, grant).also { it.checkPending(queue.snapshot()); active = true }
    }

    internal fun enroll(link: LinkIdentity, grant: GateGrant, label: String) = queue.handoff {
        check(!active && link.owner.binding == endpoint)
        claimDevice(host, link, grant, label)
    }

    internal fun <T> inspectHandoff(block: () -> T): T = queue.handoff {
        check(!active)
        block()
    }

    internal fun gateAdmin(installApproved: Boolean = false): GateAdmin = queue.handoff {
        check(!active)
        GateAdmin(host, endpoint) { host.keyTool(bundle, installApproved) }.also { active = true }
    }

    // Only a fresh, interactively approved Full-access connection can enter this path.
    internal fun ownerFallback(receipt: OwnerFallback, fullAccessApproved: Boolean, exclusive: Boolean,
                               recovery: FallbackPublication? = null): OwnerLibrary = queue.handoff {
        check(!active && receipt.plan.owner.binding == endpoint)
        if (!fullAccessApproved) throw SetupFailure("Approve the Full-access key in Manage access first.")
        if (!exclusive) throw SetupFailure(SINGLE_WRITER_WARNING)
        OwnerLibrary.fallback(host, receipt, recovery).also { active = true }
    }

    // Explicit personal setup only. A failed helper connection never enters this path.
    internal fun personal(create: Boolean, acknowledged: Boolean, expected: OwnerIdentity? = null): OwnerLibrary =
        queue.handoff {
            check(!active)
            if (!acknowledged) throw SetupFailure(SINGLE_WRITER_WARNING)
            OwnerLibrary.connect(host, endpoint, create, expected).also { active = true }
        }

    /** One pinned SSH session for setup. Approval is scoped to the exact inspected proposal. */
    private var ownerPlan: OwnerPlan? = null

    fun planOwner(offerHelper: Boolean, saved: ConnectionState? = null): OwnerPlan {
        check(!active)
        ownerPlan = null
        return inspectOwner(host, bundle, endpoint, offerHelper, saved).also { ownerPlan = it }
    }

    fun openPersonal(plan: OwnerPlan, acknowledged: Boolean, recovery: Map<String, JsonObject> = emptyMap()): RemoteProvider =
        queue.handoff(reconnect = !plan.createsLibrary) {
            check(!active && plan === ownerPlan && plan.artifact == null)
            if (!acknowledged) throw SetupFailure(SINGLE_WRITER_WARNING)
            val expected = if (plan.createsLibrary) null else OwnerIdentity(plan.binding, plan.profileId)
            if (recovery.isNotEmpty()) {
                require(expected != null && recovery.keys.all { op ->
                    queue.snapshot().any { it.operationId == op && it.libraryId == plan.binding.libraryId &&
                        it.work == Work.UPLOAD && it.uncertain }
                })
            }
            OwnerLibrary.connect(host, plan.binding, plan.createsLibrary, expected, recovery, plan.profileId)
                .also { active = true }
        }

    fun administer(plan: OwnerPlan, approved: Boolean): io.github.fpqc.doxa.cloudlibrary.v4.OwnerBootstrap =
        queue.handoff {
            check(!active && plan === ownerPlan && plan.artifact != null)
            if (!approved) throw SetupFailure("Approve Full-access setup first.")
            if (queue.snapshot().isNotEmpty()) throw SetupFailure("Finish pending transfers before changing access.")
            plan.install(host, bundle)
            io.github.fpqc.doxa.cloudlibrary.v4.OwnerBootstrap(GateAdmin(host, plan.binding) { "./$GATE" }, plan.binding)
                .also { active = true }
        }

    override fun close(){ if(!active) host.close() }
}
