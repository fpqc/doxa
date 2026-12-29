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
    val path get()=".local/lib/doxa-remote/$digest/doxa-remote"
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

enum class Approval { INSTALL, UPDATE, EXECUTE, SFTP_ONLY, FORCED, UNINSTALL }
class Proposal internal constructor(
    val action:Approval,val binding:Binding,val artifact:Artifact?,val createsLibrary:Boolean,
    val warning:Boolean,val removal:ArtifactRecord?=null, val fallbackReason:String?=null,
    val mayDeclineInstall:Boolean=false
) {
    // Verification and the capabilities handshake still run in accept().
    val needsConfirmation get() = createsLibrary || warning || when (action) {
        Approval.INSTALL, Approval.UPDATE, Approval.UNINSTALL -> true
        Approval.EXECUTE, Approval.FORCED, Approval.SFTP_ONLY -> false
    }
}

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
    fun uninstall(record:ArtifactRecord) {
        check(!keySetup)
        require(verify(record))
        val file="$home/${record.path}"
        host.remove(file,false)
        val parent=file.substringBeforeLast('/')
        if(host.list(parent).isNotEmpty()) throw SetupFailure("Version directory still contains files")
        host.remove(parent,true)
        require(host.stat(parent)==null)
    }
}

class RemoteSetup internal constructor(
    internal val host:Host,internal val bundle:HelperBundle,internal val endpoint:Binding,
    private val prior:ConnectionState?,private val queue:TransferQueue
):Closeable {
    private val installer=Installer(host,bundle,endpoint.root)
    private var pending:Proposal?=null
    private var active=false
    init { require(prior==null||prior.binding==endpoint) }

    internal fun openGate(grant: GateGrant): GateProvider = queue.handoff(reconnect = true) {
        check(!active && pending == null && prior == null && grant.owner.binding == endpoint)
        GateProvider.open(host, grant).also { it.checkPending(queue.snapshot()); active = true }
    }

    internal fun enroll(link: LinkIdentity, grant: GateGrant, label: String) = queue.handoff {
        check(!active && pending == null && prior == null && link.owner.binding == endpoint)
        claimDevice(host, link, grant, label)
    }

    internal fun <T> inspectHandoff(block: () -> T): T = queue.handoff {
        check(!active && pending == null && prior == null)
        block()
    }

    internal fun gateAdmin(installApproved: Boolean = false): GateAdmin = queue.handoff {
        check(!active && pending == null && prior == null)
        GateAdmin(host, endpoint) { host.keyTool(bundle, installApproved) }.also { active = true }
    }

    // Only a fresh, interactively approved Full-access connection can enter this path.
    internal fun ownerFallback(receipt: OwnerFallback, fullAccessApproved: Boolean, exclusive: Boolean,
                               recovery: FallbackPublication? = null): OwnerLibrary = queue.handoff {
        check(!active && pending == null && prior == null && receipt.plan.owner.binding == endpoint)
        if (!fullAccessApproved) throw SetupFailure("Approve the Full-access key in Manage access first.")
        if (!exclusive) throw SetupFailure(SINGLE_WRITER_WARNING)
        OwnerLibrary.fallback(host, receipt, recovery).also { active = true }
    }

    // Explicit personal setup only. A failed helper connection never enters this path.
    internal fun personal(create: Boolean, acknowledged: Boolean, expected: OwnerIdentity? = null): OwnerLibrary =
        queue.handoff {
            check(!active && pending == null && prior == null)
            if (!acknowledged) throw SetupFailure(SINGLE_WRITER_WARNING)
            OwnerLibrary.connect(host, endpoint, create, expected).also { active = true }
        }

    fun deviceLauncher(proposal: Proposal): String? {
        check(pending === proposal)
        return proposal.artifact?.let { "${safePath(host.home)}/${it.path}" }
    }

    fun propose(mode:Mode, allowLimitedAccount:Boolean = false, deviceOnly:Boolean = false):Proposal {
        check(!active)
        pending=null
        // A saved SFTP choice must not override an installation on another device.
        // Forced keys never attempt file access or architecture detection.
        val files = if (mode == Mode.RESTRICTED) emptyList() else host.helperFiles()
        val discovered = files.isNotEmpty()
        if (deviceOnly && (mode == Mode.SHELL || discovered))
            throw SetupFailure("Cloud Librarian is installed. Set up a restricted Cloud Librarian device key for this library.")
        val selected = if (discovered) Mode.SHELL else mode
        val existing=if(mode==Mode.RESTRICTED) endpoint.libraryId else host.inspect(endpoint.root)
        if(prior!=null && existing!=prior.binding.libraryId) throw SetupFailure("Library identity changed")
        if (deviceOnly && existing != endpoint.libraryId)
            throw SetupFailure("Device access needs the original library. Check the folder and library ID.")
        val bound=endpoint.copy(libraryId=existing?:endpoint.libraryId)
        val entry=if(selected==Mode.SHELL){
            val arch = try {
                val reply = try { host.execute("uname -m", byteArrayOf().inputStream()) { it.bounded(65) } }
                    catch (_: Exception) { throw SetupFailure("SSH command execution is unavailable.") }
                Architecture.detect(reply)
            } catch (e: SetupFailure) {
                if (discovered || !allowLimitedAccount) throw e
                host.requireHelperAbsent()
                return Proposal(Approval.SFTP_ONLY, bound, null, existing == null, true,
                    fallbackReason = e.reason).also { pending = it }
            }
            bundle.artifact(arch)
        }else null
        val action=when(selected){
            Mode.RESTRICTED->Approval.FORCED
            Mode.SFTP->Approval.SFTP_ONLY
            Mode.SHELL->when{
                installer.verify(ArtifactRecord(entry!!.digest,entry.size))->Approval.EXECUTE
                files.any { !it.startsWith(".stage-") } -> Approval.UPDATE
                else->Approval.INSTALL
            }
        }
        return Proposal(action,bound,entry,existing==null,selected==Mode.SFTP&&prior?.sftpWarningAccepted!=true,
            mayDeclineInstall = action == Approval.INSTALL && !discovered)
            .also { pending=it }
    }
    fun removal(record:ArtifactRecord):Proposal {
        check(!active && prior!=null && record in prior.installed)
        require(host.inspect(endpoint.root)==endpoint.libraryId && installer.verify(record))
        return Proposal(Approval.UNINSTALL,endpoint,null,false,false,record).also { pending=it }
    }
    fun uninstall(approved:Proposal):ConnectionState=queue.handoff {
        check(pending===approved&&approved.action==Approval.UNINSTALL)
        pending=null
        val rec=requireNotNull(approved.removal)
        val state=requireNotNull(prior)
        installer.uninstall(rec)
        val remaining = host.helperFiles().isNotEmpty()
        state.copy(installed=state.installed-rec, activeDigest=state.activeDigest?.takeUnless { it==rec.digest },
            mode = if (remaining) Mode.SHELL else Mode.SFTP, sftpWarningAccepted = false)
    }
    /** One pinned SSH session for setup. Approval is scoped to the exact inspected proposal. */
    private var ownerPlan: OwnerPlan? = null

    fun planOwner(offerHelper: Boolean, saved: ConnectionState? = null): OwnerPlan {
        check(!active && prior == null && pending == null)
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

    private fun reconnect(p: Proposal) = prior != null && prior.binding == p.binding && when (prior.mode) {
        Mode.SFTP -> p.action == Approval.SFTP_ONLY
        Mode.RESTRICTED -> p.action == Approval.FORCED
        // A new app bundle can replace the helper without changing transports.
        // Let the same pinned root reconnect to query status after an interrupted
        // write. accept() still verifies the new binary, protocol and remote root.
        Mode.SHELL -> when (p.action) {
            Approval.EXECUTE -> p.artifact?.digest == prior.activeDigest || prior.rootId != null
            Approval.UPDATE -> prior.rootId != null
            else -> false
        }
    }
    fun accept(approved:Proposal,acknowledged:Boolean=false):RemoteProvider=queue.handoff(reconnect(approved)) {
        check(!active && pending===approved && approved.action!=Approval.UNINSTALL)
        require(!approved.warning||acknowledged)
        pending=null
        val binding=approved.binding
        val forced=approved.action==Approval.FORCED
        if(!forced) require(host.inspect(binding.root)==if(approved.createsLibrary)null else binding.libraryId)
        val installed=prior?.installed.orEmpty()
        val mode=when(approved.action){
            Approval.SFTP_ONLY->Mode.SFTP
            Approval.FORCED->Mode.RESTRICTED
            else->Mode.SHELL
        }
        val state=ConnectionState(binding,mode,approved.artifact?.digest,
            mode==Mode.SFTP && (prior?.sftpWarningAccepted==true||approved.warning&&acknowledged),installed,prior?.rootId)
        val provider=if(mode==Mode.SFTP){
            host.requireHelperAbsent()
            SftpProvider(host,state).also { if(approved.createsLibrary) it.initialize() }
        }else{
            // A restricted key ignores the command. Never probe CPU, SFTP or install through it.
            val entry=approved.artifact?:bundle.artifact(Architecture.X64)
            val client=Shell(host,entry,forced)
            var artifacts=installed
            if(!forced){
                val rec=ArtifactRecord(entry.digest,entry.size)
                if(approved.action!=Approval.EXECUTE) installer.install(entry)
                require(installer.verify(rec))
                val version=try {client.bootstrap()}catch(_:Exception){
                    throw SetupFailure("Helper execution failed. Check execution permissions. SFTP-only is blocked while the helper is installed.")
                }
                require(version.text("version")==entry.version&&version.text("arch")==entry.architecture.helperName)
                artifacts=(artifacts+rec).distinct()
            }
            val caps=client.call("capabilities")
            val arch=Architecture.entries.single { it.helperName==caps.text("arch") }
            val actual=bundle.artifact(arch)
            if (forced && prior?.activeDigest != null && prior.activeDigest != actual.digest)
                throw SetupFailure("Cloud Librarian changed. Verify the installed version and update the device key line.")
            require((forced||actual==entry)&&caps.text("buildId")==actual.buildId&&caps.text("version")==actual.version)
            require(caps.long("schema")==3L&&caps.text("protocol")=="1.0"&&caps.long("maxHeader")==65536L)
            val ro=caps.getValue("readOnly").jsonPrimitive.also { require(!it.isString) }.boolean
            val ops=caps.getValue("operations").jsonArray.map { it.jsonPrimitive.content }.toSet()
            require(ro || "init" in ops)
            require(ops.containsAll(Command.entries.filter { !ro||!it.writes }.map { it.wire }))
            val ready=ShellProvider(host,state.copy(installed=artifacts,activeDigest=actual.digest),client,ro)
            if(approved.createsLibrary) ready.initialize()
            ready
        }
        val stat=provider.request(Command.STAT)
        if (provider is ShellProvider) {
            val identity = stat.text("rootId")
            require(identity.matches(Regex("[0-9]+-[0-9]+")))
            if (prior?.rootId != null && prior.rootId != identity) throw SetupFailure("Remote library directory changed")
            provider.bindIdentity(identity)
        }
        require(stat.text("libraryId")==binding.libraryId && stat.long("revision") >= 0)
        if (stat.long("revision") % 2 != 0L && !reconnect(approved))
            throw SetupFailure("Unresolved library change. Check operation status before switching modes.")
        active=true
        provider
    }
    override fun close(){ if(!active) host.close() }
}
