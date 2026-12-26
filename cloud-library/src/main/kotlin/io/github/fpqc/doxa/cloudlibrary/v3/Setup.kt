package io.github.fpqc.doxa.cloudlibrary.v3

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
    val rootId: String? = null
)
@Serializable data class ArtifactRecord(val digest:String,val length:Int) {
    init { require(hashName.matches(digest)&&length in 1..16777216) }
    val path get()=".local/lib/doxa-remote/$digest/doxa-remote"
}

const val SINGLE_WRITER_WARNING="This server cannot prevent simultaneous writes. Use only one device at a time to make changes, including in Shell mode."
private val requiredDirs=setOf("objects","staging","sidecars","operations","lifecycle")
private val requiredFiles=setOf("library.json","lock","revision")
private const val BASE=".local/lib/doxa-remote"

internal fun Host.inspect(root:String):String? {
    // The selected path is the exact v3 root. Never create a v3 store beside legacy contents.
    checkDirectory(root)
    val names=list(root).toSet()
    if(names.isEmpty()) return null
    val allowed=requiredDirs+requiredFiles+"catalog"
    if(!names.containsAll(requiredDirs+requiredFiles)||!allowed.containsAll(names))
        throw SetupFailure("Expected an empty directory or an unmixed Doxa v3 library. No files were changed.")
    for(name in names) {
        val a=stat("$root/$name") ?: throw SetupFailure("Incomplete library")
        require(if(name in requiredFiles) a.regular else a.directory)
    }
    val meta=decode(get("$root/library.json").use { it.bounded(65536) })
    if(meta.long("schema")!=3L||meta.long("encoding")!=1L)
        throw SetupFailure("Only Doxa library schema 3 is supported.")
    if(meta["layout"]!=JsonPrimitive("bundle1")) throw SetupFailure("Unsupported pre-release library layout. Select a new empty folder. No files were changed.")
    require(meta.keys==setOf("schema","encoding","libraryId","createdAtMillis","layout")&&meta.long("createdAtMillis")>=0)
    return meta.text("libraryId").also { require(uuidName.matches(it)) }
}

enum class Approval { INSTALL, UPDATE, EXECUTE, SFTP_ONLY, FORCED, UNINSTALL }
class Proposal internal constructor(
    val action:Approval,val binding:Binding,val artifact:Artifact?,val createsLibrary:Boolean,
    val warning:Boolean,val removal:ArtifactRecord?=null
)

internal class Installer(private val host:Host,private val bundle:HelperBundle,private val root:String) {
    private val home get()=safePath(host.home)
    private fun checkTree(create:Boolean):Int {
        val base="$home/$BASE"
        require(root!=home && !root.startsWith("$base/") && !base.startsWith("$root/") && base!=root)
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
        val path="$home/${record.path}"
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
        val tmp="$home/$BASE/.stage-${UUID.randomUUID()}"
        host.mkdir(tmp)
        host.chmod(tmp,448)
        require(host.stat(tmp)?.mode==448)
        val file="$tmp/doxa-remote"
        host.put(file,bytes.inputStream())
        require(host.get(file).use { it.bounded(entry.size) }.sha()==entry.digest)
        host.chmod(file,448)
        val destination="$home/$BASE/${entry.digest}"
        require(host.stat(destination)==null)
        host.rename(tmp,destination)
        require(verify(rec))
    }
    fun uninstall(record:ArtifactRecord) {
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
    private val host:Host,private val bundle:HelperBundle,private val endpoint:Binding,
    private val prior:ConnectionState?,private val queue:TransferQueue
):Closeable {
    private val installer=Installer(host,bundle,endpoint.root)
    private var pending:Proposal?=null
    private var active=false
    init { require(prior==null||prior.binding==endpoint) }
    fun propose(mode:Mode):Proposal {
        check(!active)
        pending=null
        val existing=if(mode==Mode.RESTRICTED) endpoint.libraryId else host.inspect(endpoint.root)
        if(prior!=null && existing!=prior.binding.libraryId) throw SetupFailure("Library identity changed")
        val bound=endpoint.copy(libraryId=existing?:endpoint.libraryId)
        val entry=if(mode==Mode.SHELL){
            val reply=try {host.execute("uname -m",byteArrayOf().inputStream()){it.bounded(65)}}
                catch(_:Exception){throw SetupFailure("SSH detection unavailable. Choose SFTP-only or a restricted key.")}
            bundle.artifact(Architecture.detect(reply))
        }else null
        val action=when(mode){
            Mode.RESTRICTED->Approval.FORCED
            Mode.SFTP->Approval.SFTP_ONLY
            Mode.SHELL->when{
                installer.verify(ArtifactRecord(entry!!.digest,entry.size))->Approval.EXECUTE
                prior?.installed?.isNotEmpty()==true->Approval.UPDATE
                else->Approval.INSTALL
            }
        }
        return Proposal(action,bound,entry,existing==null,mode==Mode.SFTP&&prior?.sftpWarningAccepted!=true)
            .also { pending=it }
    }
    fun removal(record:ArtifactRecord):Proposal {
        check(!active && prior!=null && prior.mode!=Mode.RESTRICTED && record in prior.installed)
        require(host.inspect(endpoint.root)==endpoint.libraryId && installer.verify(record))
        return Proposal(Approval.UNINSTALL,endpoint,null,false,false,record).also { pending=it }
    }
    fun uninstall(approved:Proposal):ConnectionState=queue.handoff {
        check(pending===approved&&approved.action==Approval.UNINSTALL)
        pending=null
        val rec=requireNotNull(approved.removal)
        val state=requireNotNull(prior)
        installer.uninstall(rec)
        state.copy(installed=state.installed-rec,activeDigest=state.activeDigest?.takeUnless { it==rec.digest })
    }
    private fun reconnect(p: Proposal) = prior != null && prior.binding == p.binding && when (prior.mode) {
        Mode.SFTP -> p.action == Approval.SFTP_ONLY
        Mode.RESTRICTED -> p.action == Approval.FORCED
        Mode.SHELL -> p.action == Approval.EXECUTE && p.artifact?.digest == prior.activeDigest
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
            prior?.sftpWarningAccepted==true||approved.warning&&acknowledged,installed,prior?.rootId)
        val provider=if(mode==Mode.SFTP){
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
                    throw SetupFailure("Helper execution failed. Check execution permissions or select SFTP-only.")
                }
                require(version.text("version")==entry.version&&version.text("arch")==entry.architecture.helperName)
                artifacts=(artifacts+rec).distinct()
            }
            val caps=client.call("capabilities")
            val arch=Architecture.entries.single { it.helperName==caps.text("arch") }
            val actual=bundle.artifact(arch)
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
