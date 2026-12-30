package io.github.fpqc.doxa.cloudlibrary.v3

import com.jcraft.jsch.*
import kotlinx.serialization.json.*
import java.io.*
import java.security.MessageDigest
import java.util.UUID

internal data class Entry(val uid:Int,val mode:Int,val size:Long,val directory:Boolean,val regular:Boolean)

internal interface Host : Closeable {
    val connected: Boolean get() = true
    val atomicReplace: Boolean get() = false
    val home:String
    fun stat(path:String): Entry?
    fun list(path:String): List<String>
    fun recent(path:String): List<String> = list(path)
    fun bundles(paths:List<String>): Map<String,BundleRead> = paths.associateWith { dir ->
        checkDirectory(dir)
        val content=stat("$dir/content")
        require(content==null || content.regular)
        val record=stat("$dir/record.json")
        require(record==null || record.regular)
        BundleRead(content?.size,record!=null,record?.takeIf { it.size in 1L..65536L }?.let {
            get("$dir/record.json").use { it.bounded(65536) }
        })
    }
    fun unresolved(dirs:List<String>)=dirs.filter { dir ->
        checkDirectory(dir)
        stat("$dir/intent.json")!=null && stat("$dir/receipt.json")==null
    }
    fun publish(from:String,to:String) {
        require(stat(to)==null)
        rename(from,to)
    }
    fun mkdir(path:String)
    fun chmod(path:String,mode:Int)
    fun put(path:String,body:InputStream,append:Boolean=false)
    fun get(path:String): InputStream
    fun rename(from:String,to:String)
    fun remove(path:String,directory:Boolean)
    fun <T> execute(command:String, request:InputStream, consume:(InputStream)->T):T
}

// User data goes only through SFTP operations or framed stdin.
internal class JschHost(private val session:Session): Host {
    private val sftp = lazy {
        (session.openChannel("sftp") as ChannelSftp).apply {
            setLocalWindowSizeMax(16*1024*1024)
            bulkRequests=256
            connect(20_000)
        }
    }
    private val channel get()=sftp.value
    override val connected get() = session.isConnected && (!sftp.isInitialized() || channel.isConnected)
    override val atomicReplace get() = channel.getExtension("posix-rename@openssh.com") == "1"
    override val home get()=channel.home
    override fun stat(path:String)=try {
        val a=channel.lstat(path)
        val type=a.permissions and 0xf000
        require(!a.isLink && type in listOf(0x4000,0x8000))
        Entry(a.uId,a.permissions and 4095,a.size,a.isDir,type==0x8000)
    } catch(e:SftpException){
        if(e.id!=ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e
        null
    }
    override fun list(path:String)=channel.ls(path).map { it.filename }.filterNot { it=="."||it==".." }
    override fun recent(path:String) = channel.ls(path).asSequence()
        .filter { it.filename!="." && it.filename!=".." }
        .sortedByDescending { it.attrs.mTime.toUInt() }.map { it.filename }.toList()

    // Keep the subsystem separate from the ordinary JSch channel. Never
    // reuse a stream after a short read, cancellation or protocol error.
    private var pipeline:SftpBatch?=null
    private fun <T> batch(block:(SftpBatch)->T):T {
        val current=pipeline ?: SftpBatch(session).also { pipeline=it }
        try { return block(current) } catch (e:Exception) {
            pipeline=null
            current.close()
            throw e
        }
    }
    override fun bundles(paths:List<String>)=batch { it.records(paths) }
    override fun unresolved(dirs:List<String>)=batch { it.unresolved(dirs) }
    override fun publish(from:String,to:String)=batch { it.publish(from,to) }
    override fun mkdir(path:String)=channel.mkdir(path)
    override fun chmod(path:String,mode:Int)=channel.chmod(mode,path)
    override fun put(path:String,body:InputStream,append:Boolean){
        channel.put(body,path,if(append) ChannelSftp.APPEND else ChannelSftp.OVERWRITE)
    }
    override fun get(path:String):InputStream=channel.get(path)
    override fun rename(from:String,to:String)=channel.rename(from,to)
    override fun remove(path:String,directory:Boolean){
        if(directory) channel.rmdir(path) else channel.rm(path)
    }
    override fun <T> execute(command:String,request:InputStream,consume:(InputStream)->T):T {
        val exec=session.openChannel("exec") as ChannelExec
        try{
            exec.setCommand(command)
            exec.setPty(false)
            exec.setInputStream(request,true)
            val stream=exec.inputStream
            exec.connect(20_000)
            val result=stream.use(consume)
            val until=System.nanoTime()+5_000_000_000L
            while(!exec.isClosed&&System.nanoTime()<until) Thread.sleep(10)
            if(!exec.isClosed||exec.exitStatus!=0) throw SetupFailure("Remote command did not complete")
            return result
        }finally{exec.disconnect()}
    }
    override fun close()=session.disconnect()
}

internal fun safePath(path:String):String {
    require(path.startsWith('/')&&path.encodeToByteArray().size<=4096)
    require(path.drop(1).split('/').all { it.isNotEmpty()&&it!="."&&it!=".." })
    require(path.none { it.isISOControl()||it in "*?\\" })
    return path
}
internal fun Host.checkDirectory(path:String){
    var part=""
    safePath(path).drop(1).split('/').forEach {
        part+="/$it"
        require(stat(part)?.directory==true)
    }
}

internal fun JsonElement.canonical():ByteArray {
    fun emit(v:JsonElement):String=when(v){
        is JsonObject -> v.keys.sorted().joinToString(",", "{","}") { JsonPrimitive(it).toString()+":"+emit(v.getValue(it)) }
        is JsonArray -> v.joinToString(",","[","]") { emit(it) }
        is JsonPrimitive -> v.toString().also {
            require(v.isString||it in setOf("null","true","false")||
                (v.longOrNull?.let { n->n in -9007199254740991L..9007199254740991L&&n.toString()==it }==true))
        }
    }
    return emit(this).encodeToByteArray(throwOnInvalidSequence=true)
}
internal fun decode(bytes:ByteArray):JsonObject = decodeCanonicalElement(bytes).jsonObject
internal fun decodeCanonicalElement(bytes:ByteArray, enclosingDepth:Int=0):JsonElement {
    require(enclosingDepth in 0..32)
    var quoted=false
    var escape=false
    var depth=enclosingDepth
    val text=bytes.decodeToString(throwOnInvalidSequence=true)
    for(c in text) when {
        escape->escape=false
        quoted&&c=='\\'->escape=true
        c=='"'->quoted=!quoted
        !quoted&&(c=='{'||c=='[')->require(++depth<=32)
        !quoted&&(c=='}'||c==']')->require(--depth>=0)
    }
    val value=Json.parseToJsonElement(text)
    require(value.canonical().contentEquals(bytes))
    return value
}
internal fun InputStream.frame():JsonObject {
    val input=DataInputStream(this)
    val size=input.readInt()
    require(size in 1..65536)
    return decode(ByteArray(size).also(input::readFully))
}
internal fun InputStream.checked(out:OutputStream,length:Long,expected:String){
    require(length>=0&&hashName.matches(expected))
    val hash=MessageDigest.getInstance("SHA-256")
    var left=length
    val b=ByteArray(65536)
    while(left>0){
        val n=read(b,0,minOf(left,b.size.toLong()).toInt())
        if(n<0) throw EOFException()
        hash.update(b,0,n)
        out.write(b,0,n)
        left-=n
    }
    require(read()==-1&&hash.digest().hex()==expected)
}

internal class Shell private constructor(private val host:Host,private val launcher:String,private val forced:Boolean) {
    // An unrestricted login must fail the device handshake instead of launching an unbound helper.
    constructor(host:Host,artifact:Artifact,forced:Boolean) :
        this(host, if (forced) "false" else "./" + artifact.path, forced)

    companion object {
        fun gateAdmin(host: Host) = Shell(host, "./.local/lib/doxa-remote/gate --admin", false)
        fun gateDevice(host: Host) = Shell(host, "false", true)
    }

    fun bootstrap()=host.execute("$launcher --version",byteArrayOf().inputStream()){
        val reply=it.frame()
        require(it.read()==-1&&reply["ok"]==JsonPrimitive(true))
        reply.getValue("result").jsonObject
    }
    fun call(command:String,args:JsonObject=JsonObject(emptyMap()),binding:Binding?=null,
             operation:String?=null,input:InputStream?=null,output:OutputStream?=null,
             page:((JsonObject)->Unit)?=null, expectedRootId:String?=null,
             maxOutput:Long=Long.MAX_VALUE, expectedAccessRevision:Long?=null):JsonObject {
        val id=UUID.randomUUID().toString()
        val body=buildJsonObject {
            put("protocol","1.0"); put("requestId",id); put("command",command); put("args",args)
            if(binding!=null){
                put("libraryId",binding.libraryId)
                if(!forced) put("root",binding.root)
            }
            if (expectedRootId != null) {
                require(!forced && command in setOf("activate", "grant", "revoke", "roster", "enable links", "recover", "assign", "withdraw", "reactivate",
                    "users", "change permission", "revoke user", "invite reader", "reader invitations", "reader invitation", "cancel reader"))
                put("expectedRootId", expectedRootId)
            }
            if (expectedAccessRevision != null) {
                require(forced && expectedAccessRevision > 0 && command in setOf("stage", "commit", "delete",
                    "replace", "invite", "invitations", "invitation", "confirm", "cancel", "revoke device"))
                put("expectedAccessRevision", expectedAccessRevision)
            }
            if(operation!=null) put("operationId",operation)
        }.canonical()
        require(body.size<=65536 && (input!=null)==(command=="stage" || command=="replace") && (output!=null)==(command=="read"))
        val buf=ByteArrayOutputStream()
        DataOutputStream(buf).apply { writeInt(body.size);write(body) }
        val request=SequenceInputStream(buf.toByteArray().inputStream(),input?:byteArrayOf().inputStream())
        return host.execute(launcher,request){ stream->
            fun reply():JsonObject {
            val r=stream.frame()
            require(r.text("requestId")==id && r.text("protocol")=="1.0")
            if(r["ok"]!=JsonPrimitive(true)){
                val reason=r.text("code")
                if (expectedAccessRevision != null && reason == "ACCESS_CHANGED")
                    throw io.github.fpqc.doxa.cloudlibrary.v4.UserAccessChanged()
                throw SetupFailure(if(reason.matches(Regex("[A-Z_]{1,32}"))) reason else "Invalid helper reply")
            }
            return r.getValue("result").jsonObject
            }
            var result=reply()
            if(page!=null) {
                while(true) {
                    page(result)
                    if(result["final"]==JsonPrimitive(true)) break
                    result=reply()
                }
            }
            if(output==null) require(stream.read()==-1)
            else {
                if (args["kind"] == JsonPrimitive("content") && result["sha256"] != args["sha256"])
                    throw IntegrityFailure("Digest mismatch")
                require(result.long("length") <= maxOutput)
                stream.checked(output,result.long("length"),result.text("sha256"))
            }
            result
        }
    }
}
