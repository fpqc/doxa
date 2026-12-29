package io.github.fpqc.doxa.cloudlibrary.v3

import com.jcraft.jsch.ChannelSubsystem
import com.jcraft.jsch.Session
import java.io.*

/** SFTP v3 only. One synchronous owner, no extension negotiation or shell access.
 * Send independent requests together, validate every reply by ID, and never
 * follow a link during discovery. Closing a failed channel releases all handles.
 */
internal class SftpBatch(session: Session) : Closeable {
    private val channel = session.openChannel("subsystem") as ChannelSubsystem
    private val input = DataInputStream(channel.inputStream)
    private val output = DataOutputStream(BufferedOutputStream(channel.outputStream))
    private var sequence = 0

    init {
        try {
            channel.setSubsystem("sftp")
            channel.setWantReply(true)
            channel.setPty(false)
            channel.connect(20_000)
            output.writeInt(5)
            output.writeByte(1)
            output.writeInt(3)
            output.flush()
            val version = packet()
            require(version.readUnsignedByte() == 2 && version.readInt() == 3)
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    override fun close() = channel.disconnect()

    private fun packet(): DataInputStream {
        val n = input.readInt()
        require(n in 5..262144)
        return DataInputStream(ByteArray(n).also(input::readFully).inputStream())
    }

    private fun DataOutputStream.field(b: ByteArray) {
        writeInt(b.size)
        write(b)
    }

    private fun DataOutputStream.path(p: String) = field(safePath(p).encodeToByteArray())
    private fun DataInputStream.blob(max: Int): ByteArray {
        val size = readInt()
        require(size in 1..max)
        return ByteArray(size).also(::readFully)
    }

    private fun wave(count: Int, command: Int, expected: Int,
                     body: DataOutputStream.(Int) -> Unit): List<DataInputStream?> {
        require(count in 1..64)
        val first = sequence
        repeat(count) { i ->
            val b = ByteArrayOutputStream()
            DataOutputStream(b).apply {
                writeByte(command)
                writeInt(sequence++)
                body(i)
            }
            output.field(b.toByteArray())
        }
        output.flush()
        val results = arrayOfNulls<DataInputStream>(count)
        val received = BooleanArray(count)
        repeat(count) {
            val reply = packet()
            val type = reply.readUnsignedByte()
            val i = reply.readInt() - first
            require(i in received.indices && !received[i])
            received[i] = true
            if (type == 101) {
                val status = reply.readInt()
                if (command == 7 && status == 2) return@repeat
                if (expected != 101 || status != 0) throw IOException("SFTP request $command failed ($status)")
            } else {
                require(type == expected)
                results[i] = reply
            }
        }
        return results.toList()
    }

    // Standard FXP_RENAME refuses an occupied destination. JSch rename may
    // silently select the POSIX replacement extension when it is advertised.
    fun publish(from: String, to: String) {
        wave(1,18,101) { path(from); path(to) }
    }

    private fun stat(paths: List<String>, type: Int): List<Long?> =
        wave(paths.size,7,105) { path(paths[it]) }.map { reply ->
            reply?.run {
                val flags = readInt()
                require(flags and 4 != 0)
                val size = if (flags and 1 != 0) readLong() else -1L
                if (flags and 2 != 0) readLong()
                require(readInt() and 0xf000 == type)
                if (type == 0x8000) require(size >= 0)
                size
            }
        }

    fun unresolved(dirs: List<String>): List<String> {
        require(stat(dirs,0x4000).all { it != null })
        val files = stat(dirs.flatMap { listOf("$it/intent.json","$it/receipt.json") },0x8000)
        return dirs.filterIndexed { i,_ -> files[i*2]!=null && files[i*2+1]==null }
    }

    fun records(dirs: List<String>): Map<String,BundleRead> {
        require(dirs.size in 1..32)
        require(stat(dirs,0x4000).all { it != null })
        val sizes = stat(dirs.flatMap { listOf("$it/content","$it/record.json") },0x8000)
        val files = dirs.indices.filter { (sizes[it*2+1] ?: 0L) in 1L..65536L }
        val data = mutableMapOf<Int,ByteArray>()
        if (files.isNotEmpty()) {
            val handles = wave(files.size,3,102) {
                path(dirs[files[it]]+"/record.json")
                writeInt(1)
                writeInt(0)
            }.map { requireNotNull(it).blob(256) }
            val buffers = List(files.size) { ByteArrayOutputStream() }
            var pending = files.indices.toList()
            var rounds = 0
            while (pending.isNotEmpty()) {
                require(++rounds <= 64)
                val replies = wave(pending.size,5,103) {
                    val i = pending[it]
                    field(handles[i])
                    writeLong(buffers[i].size().toLong())
                    writeInt(minOf(32768, sizes[files[i]*2+1]!!.toInt()-buffers[i].size()))
                }
                pending.forEachIndexed { j,i ->
                    buffers[i].write(requireNotNull(replies[j]).blob(32768))
                    require(buffers[i].size().toLong() <= sizes[files[i]*2+1]!!)
                }
                pending = pending.filter { buffers[it].size().toLong() < sizes[files[it]*2+1]!! }
            }
            wave(files.size,4,101) { field(handles[it]) }
            files.forEachIndexed { i,index -> data[index] = buffers[i].toByteArray() }
        }
        return dirs.indices.associate { i ->
            dirs[i] to BundleRead(sizes[2*i],sizes[2*i+1]!=null,data[i])
        }
    }
}

internal data class BundleRead(val length: Long?, val hasRecord: Boolean, val bytes: ByteArray?)
