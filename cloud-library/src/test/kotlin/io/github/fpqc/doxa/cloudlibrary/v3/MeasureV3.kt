package io.github.fpqc.doxa.cloudlibrary.v3

import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import kotlin.uuid.Uuid

/**
 * K5 sensitivity probe. A virtual clock charges 100 ms per sequential Host operation or
 * command. Neither packet counts nor SSH throughput are inferred from this approximation.
 * All data lives in this VM. No network, accounts, mounted paths or library credentials.
 */
object MeasureV3 {
    private val id=UUID.randomUUID().toString()
    private val binding=Binding("fixture",22,"test","SHA256:test","/test",id)
    private val time=1800000000000L
    private const val limit=60000

    @JvmStatic fun main(args:Array<String>) {
        for(count in listOf(100,1000,5000,20000)) inventory(count)
        for(devices in listOf(1,2,8)) {
            positions(devices)
            for(batch in listOf(1,64)) history(devices,batch)
        }
    }

    private class MemoryHost:Host {
        override val home="/test"
        val dirs=mutableMapOf(home to linkedSetOf<String>())
        val files=mutableMapOf<String,ByteArray>()
        var calls=0L
        var pages=0L
        var gets=0L
        var bytes=0L
        fun reset() { calls=0;pages=0;gets=0;bytes=0 }
        private fun link(path:String) { dirs.getValue(path.substringBeforeLast('/')).add(path.substringAfterLast('/')) }
        override fun stat(path:String):Entry? {
            calls++
            return if(path in dirs) Entry(1,448,0,true,false)
                else files[path]?.let { Entry(1,384,it.size.toLong(),false,true) }
        }
        override fun list(path:String):List<String> {
            val result=dirs.getValue(path).toList()
            val n=maxOf(1,(result.size+127)/128)
            pages+=n;calls+=n
            return result
        }
        override fun get(path:String):InputStream {
            calls++;gets++
            return files.getValue(path).also { bytes+=it.size }.inputStream()
        }
        override fun mkdir(path:String) { dirs[path]=linkedSetOf();link(path) }
        override fun put(path:String,body:InputStream,append:Boolean) { files[path]=body.readBytes();link(path) }
        override fun rename(from:String,to:String) {
            files[to]=files.remove(from)!!
            dirs.getValue(from.substringBeforeLast('/')).remove(from.substringAfterLast('/'))
            link(to)
        }
        override fun chmod(path:String,mode:Int)=error("unexpected")
        override fun remove(path:String,directory:Boolean)=error("unexpected")
        override fun <T> execute(command:String,request:InputStream,consume:(InputStream)->T):T=error("unexpected")
        override fun close() {}
    }
    private fun elapsed(start:Long)=(System.nanoTime()-start)/1000000
    private fun inventory(count:Int) {
        val host=MemoryHost()
        val sftp=SftpProvider(host,ConnectionState(binding,Mode.SFTP,sftpWarningAccepted=true))
        sftp.initialize()
        val records=List(count) { i->
            val content="test-$i".encodeToByteArray()
            val k=BookGeneration(id,content.sha(),Uuid.generateV7().toString())
            val obj="/test/objects/"+k.bookHash
            val base=obj+"/"+k.generationId
            host.mkdir(obj);host.mkdir(base)
            val record=EntryRecord.create(k,content.size.toLong(),"book$i.epub","EPUB",
                buildJsonObject { put("title","Book $i") },time)
            host.put("$base/record.json",record.data.canonical().inputStream())
            host.put("$base/content",content.inputStream())
            record
        }
        val expected=records.associateBy { it.scope.bookHash }
        var prior:Inventory?=null
        for(case in listOf("cold","unchanged","catalog","reading")) {
            if(case=="catalog" || case=="reading") host.files["/test/revision"]=ByteArray(if(case=="catalog") 2 else 4)
            host.reset()
            val start=System.nanoTime()
            prior=sftp.inventory(prior)
            check(prior.books==expected)
            println("K5 $count SFTP-A $case calls=${host.calls} listPages=${host.pages} reads=${host.gets} bytes=${host.bytes} ms=${elapsed(start)} virtualMs=${100*host.calls}")
        }
        val rows=records.map { r -> buildJsonObject {
            put("sha256",r.scope.bookHash);put("generationId",r.scope.generationId);put("kind","object");put("record",r.data);put("sidecars",false)
        } }
        for(inline in listOf(true,false)) {
            var reads=0
            var pages=0
            var transferred=0L
            val shell=object:RemoteProvider {
                override val readOnly=true
                override val state=ConnectionState(binding,Mode.SHELL)
                override fun close() {}
                override fun request(command:Command,args:JsonObject,operation:String?,input:InputStream?,output:OutputStream?):JsonObject {
                    val reply=buildJsonObject {
                        put("libraryId",id);put("revision",4)
                        when(command) {
                            Command.STAT -> Unit
                            Command.READ -> {
                                val bytes=expected.getValue(args.text("sha256")).data.canonical()
                                output!!.write(bytes);reads++;transferred+=bytes.size
                                put("length",bytes.size);put("sha256",bytes.sha())
                            }
                            Command.SCAN -> {
                                pages++
                                val from=args["cursor"]?.jsonPrimitive?.int ?: 0
                                var i=from
                                var remaining=limit
                                putJsonArray("entries") {
                                    while(i<count && i-from<128) {
                                        val row=if(inline) rows[i] else JsonObject(rows[i]-"record")
                                        remaining-=row.canonical().size+1
                                        if(remaining<0) break
                                        add(row);i++
                                    }
                                }
                                put("cursor",if(i<count) JsonPrimitive(i.toString()) else JsonNull)
                                put("final",i==count)
                            }
                            else -> error("unexpected")
                        }
                    }.canonical()
                    transferred+=reply.size
                    return decode(reply)
                }
            }
            val start=System.nanoTime()
            val data=shell.inventory()
            check(data.books==expected && shell.inventory(data)===data)
            println("K5 $count Shell inline=$inline pages=$pages reads=$reads bytes=$transferred ms=${elapsed(start)} virtualColdMs=${100*(pages+reads+2)}")
        }
        val start=System.nanoTime()
        val data=sftp.discover(rebuild=true).inventory
        check(sftp.publishCatalog(data)==Publication.PUBLISHED)
        val made=elapsed(start)
        val snapshot=host.files.getValue("/test/catalog/current")
        host.reset()
        val readStart=System.nanoTime()
        val hit=sftp.discover()
        check(hit.source==Discovery.SHARED && hit.inventory.books==expected)
        println("K5 $count C SFTP bytes=${snapshot.size} rebuildAndPublishMs=$made cacheMs=${elapsed(readStart)} calls=${host.calls} listPages=${host.pages} reads=${host.gets} virtualMs=${100*host.calls}")
        host.reset()
        check(sftp.discover(hit.inventory).source==Discovery.LOCAL && host.calls==1L)
        snapshot[0]=0
        check(sftp.discover().source==Discovery.SCAN)

    }

    private fun positions(devices:Int) {
        val slots=mutableMapOf<Int,ByteArray>()
        var bytes=0L
        val start=System.nanoTime()
        val gen=Uuid.generateV7().toString()
        val ids=List(devices) { Uuid.random().toString() }
        repeat(5000) { i ->
            val d=i%devices
            val row=buildJsonObject {
                put("schema",3);put("bookHash","a".repeat(64));put("generationId",gen)
                put("deviceId",ids[d]);put("libraryId",id);put("format","EPUB")
                put("sequence",i/devices+1);put("updatedAtMillis",time+i)
                putJsonObject("locator") { put("page",i) }
            }.canonical()
            slots[d]=row;bytes+=row.size
            check(decode(slots.getValue(d)).getValue("locator")==decode(row).getValue("locator"))
        }
        check(slots.size==devices)
        println("K5 positions devices=$devices bytes=$bytes retained=${slots.values.sumOf { it.size }} ms=${elapsed(start)}")
    }

    private fun history(devices:Int,batch:Int) {
        val k=BookGeneration(id,"a".repeat(64),Uuid.generateV7().toString())
        val envs=mutableListOf<JsonObject>()
        val facts=mutableListOf<LibraryEvent>()
        val start=System.nanoTime()
        repeat(devices) {
            val dev=Uuid.random().toString()
            val stream=StreamState(k,dev)
            val writer=EventWriter(k,dev,true)
            val events=List(5000/devices) { i ->
                writer.draft(EventClock(time+i,0),i+1L,"highlight",Uuid.generateV7().toString(),null,buildJsonObject {
                    put("action","create")
                    putJsonObject("fields") { putJsonObject("locator") { put("offset",i) };put("color",i%5) }
                })!!
            }
            facts.addAll(events)
            var cursor=0
            while(cursor<events.size) {
                val env=stream.next(events.subList(cursor,minOf(cursor+batch,events.size)))
                stream.accept(env)
                envs.add(env)
                cursor=stream.sequence.toInt()
            }
        }
        val encoded=envs.map { it.canonical() }
        val first=elapsed(start)
        val restored=Journal(k,encoded.map { decode(it) }).history().project()
        check(restored.items.size==5000 && restored==EventHistory(k,facts).project())
        println("K5 annotations devices=$devices batch=$batch files=${encoded.size} bytes=${encoded.sumOf { it.size }} eventBytes=${facts.sumOf { it.row().size }} buildMs=$first replayAndCheckMs=${elapsed(start)-first}")
    }
}
