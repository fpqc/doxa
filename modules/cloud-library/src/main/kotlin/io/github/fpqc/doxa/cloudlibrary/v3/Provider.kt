package io.github.fpqc.doxa.cloudlibrary.v3

import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.*
import java.util.UUID

class CloudConnectionLost(cause: Throwable? = null) : IOException("SSH connection closed", cause)

enum class Command(val wire:String,val writes:Boolean=false) {
    STAT("stat"), LIST("list"), SCAN("scan"), HASH("hash"), READ("read"), STATUS("status"),
    EVENT_LIST("event list"),STAGE("stage",true),COMMIT("commit",true),
    APPEND("event append",true),DELETE("delete",true),CLEANUP("cleanup",true)
}

/** Blocking transport boundary. The caller owns the temporary download until verification succeeds. */
interface RemoteProvider:Closeable {
    val state:ConnectionState
    val profileReader: io.github.fpqc.doxa.cloudlibrary.v4.ProfileReader? get() = null
    val readOnly:Boolean
    fun request(command:Command,args:JsonObject=JsonObject(emptyMap()),operation:String?=null,
                input:InputStream?=null,output:OutputStream?=null):JsonObject
}

internal abstract class BoundProvider(
    protected val host:Host,initial:ConnectionState,final override val readOnly:Boolean
):RemoteProvider {
    final override var state = initial
        protected set
    protected val binding=state.binding
    abstract fun initialize()
    protected abstract fun exchange(command:Command,args:JsonObject,operation:String?,
                                    input:InputStream?,output:OutputStream?):JsonObject
    protected var closed=false
        private set
    @Synchronized final override fun request(command:Command,args:JsonObject,operation:String?,
                                             input:InputStream?,output:OutputStream?):JsonObject {
        if (closed || !host.connected) throw CloudConnectionLost()
        if(command.writes){
            check(!readOnly)
            check(state.mode!=Mode.SFTP || state.sftpWarningAccepted)
        }
        if(command.writes||command==Command.STATUS) require(operation!=null&&uuidName.matches(operation))
        else require(operation==null)
        require((command==Command.STAGE)==(input!=null)&&(command==Command.READ)==(output!=null))
        return withConnection { exchange(command,args,operation,input,output) }
    }
    protected fun <T> withConnection(work: () -> T): T {
        if (closed || !host.connected) throw CloudConnectionLost()
        return try {
            work()
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A stale channel can fail after the preflight, including while reading a reply.
            if (!host.connected || e is java.net.SocketException || e is java.net.SocketTimeoutException ||
                e is com.jcraft.jsch.JSchException ||
                (e is com.jcraft.jsch.SftpException && e.id in 6..7)) throw CloudConnectionLost(e)
            throw e
        }
    }
    @Synchronized override fun close(){closed=true;host.close()}
}

/** One helper invocation, with the same bounds and token checks on both launchers. */
internal interface StreamingInventory {
    fun streamScan(rev: Long, accept: (JsonObject) -> Unit)
}

internal fun Shell.scanRecords(binding: Binding, rev: Long, accept: (JsonObject) -> Unit) {
    var last=""
    var count=0
    var bytes=0L
    val rows=ArrayList<JsonObject>()
    call("scan",buildJsonObject { put("records",true);put("stream",true) },binding,page={ page ->
        require(page.long("revision")==rev)
        val entries=page.getValue("entries").jsonArray
        count+=entries.size
        bytes+=page.canonical().size
        require(entries.size<=128 && count<=100000 && bytes<=64L*1024*1024)
        val end=page["cursor"]==JsonNull
        require(page["final"]==JsonPrimitive(end))
        if (!end) {
            val cursor=page.text("cursor")
            require(entries.isNotEmpty() && cursor.length<=1024 && cursor>last)
            last=cursor
        }
        entries.forEach { rows.add(it.jsonObject) }
    })
    // Only inspect covers and missing records after the shared scan lock is released.
    rows.forEach(accept)
}

internal class ShellProvider(host:Host,state:ConnectionState,private val shell:Shell,readOnly:Boolean)
    :BoundProvider(host,state,readOnly), StreamingInventory {
    @Synchronized override fun streamScan(rev: Long, accept: (JsonObject) -> Unit) {
        withConnection { shell.scanRecords(binding, rev, accept) }
    }
    fun bindIdentity(identity: String) { state = state.copy(rootId = identity) }
    override fun initialize(){
        check(!readOnly)
        shell.call("init",binding=binding,operation=UUID.randomUUID().toString())
    }
    override fun exchange(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?)=
        shell.call(command.wire,args,binding,operation,input,output)
}

@Serializable enum class Work { DOWNLOAD, UPLOAD, POSITION, EVENTS, DELETE, CLEANUP }
@Serializable data class Pending(
    val libraryId:String,val bookHash:String,val generationId:String,val localId:String,
    val work:Work,
    // Generate an ID for new work only. A restored upload needs its original receipt key.
    @Required val operationId:String=UUID.randomUUID().toString(),
    val uncertain:Boolean=false,
    val profileKey:String?=null
) {
    init {
        BookGeneration(libraryId, bookHash, generationId)
        require(localId.isNotBlank() && uuidName.matches(operationId))
        require(work != Work.DOWNLOAD || !uncertain)
        require(profileKey == null || hashName.matches(profileKey))
    }
    fun sameBook(other:Pending)=libraryId==other.libraryId&&bookHash==other.bookHash&&generationId==other.generationId&&
        profileKey==other.profileKey
}

/** Persist identifiers only. An interrupted mutation requires status before replay or handoff. */
class TransferQueue(initial:List<Pending> = emptyList(),private val save:(List<Pending>)->Unit={}) {
    private var items=initial.toList()
    private var active:Pending?=null
    private var changing=false
    @Synchronized fun snapshot()=items.toList()
    private fun persist(next:List<Pending>){ save(next);items=next }
    @Synchronized fun enqueue(item:Pending):Pending {
        check(!changing)
        items.find { it.operationId==item.operationId }?.let { require(it==item);return it }
        if(item.work==Work.DOWNLOAD) items.find { it.work==item.work&&it.sameBook(item) }?.let { return it }
        persist(items+item)
        return item
    }
    /** Do not discard evidence for a started operation, even if its response was lost. */
    @Synchronized fun cancelUploads(libraryId:String, operations:Set<String>) {
        check(!changing)
        val next = items.filterNot {
            it.libraryId == libraryId && it.work == Work.UPLOAD && it.operationId in operations &&
                !it.uncertain && it.operationId != active?.operationId
        }
        if (next.size != items.size) persist(next)
    }
    @Synchronized fun start(libraryId:String,operationId:String?=null):Pending? {
        if(changing||active!=null) return null
        val item=items.firstOrNull { it.libraryId==libraryId && (operationId==null || it.operationId==operationId) }?:return null
        check(!item.uncertain)
        if(item.work!=Work.DOWNLOAD) persist(items.map { if(it==item) it.copy(uncertain=true) else it })
        active=item
        return item
    }
    @Synchronized fun finish(id:String,confirmed:Boolean) {
        check(active?.operationId==id)
        active=null
        if(confirmed) persist(items.filterNot { it.operationId==id })
    }
    // Staged bytes may have survived a disconnect. Never reuse their operation path.
    @Synchronized fun restage(id:String):Pending {
        check(!changing && active==null)
        val old=items.single { it.operationId==id }
        require(old.work==Work.UPLOAD && old.uncertain)
        val fresh=old.copy(operationId=UUID.randomUUID().toString(),uncertain=false)
        persist(items.map { if(it==old) fresh else it })
        return fresh
    }
    @Synchronized fun reconcile(id:String,committed:Boolean) {
        check(!changing&&active==null&&items.any{it.operationId==id&&it.uncertain})
        persist(if(committed) items.filterNot{it.operationId==id} else items.map {
            if(it.operationId==id)it.copy(uncertain=false) else it
        })
    }
    internal fun <T> handoff(reconnect: Boolean = false, block:()->T):T {
        synchronized(this){
            if(changing||active!=null||(!reconnect && items.any{it.uncertain})) throw SetupFailure("Finish transfers and reconcile pending changes first.")
            changing=true
        }
        return try { block() } finally { synchronized(this){changing=false} }
    }
}
