package io.github.fpqc.doxa.cloudlibrary.v4

import org.apache.sshd.common.util.buffer.Buffer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.sftp.common.SftpConstants.*
import org.apache.sshd.sftp.server.SftpSubsystem
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import java.nio.file.AccessDeniedException
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** Observe both the JSch file channel and the independent batch channel at the SFTP packet boundary. */
internal class MeasuredSftp : SftpSubsystemFactory() {
    @Volatile var recording: SftpTrace? = null
    @Volatile var denied: String? = null
    val refusals = AtomicInteger()

    override fun createSubsystem(channel: ChannelSession): SftpSubsystem {
        val trace = recording
        return object : SftpSubsystem(channel, this@MeasuredSftp) {
            override fun doProcess(buffer: Buffer, length: Int, type: Int, id: Int) {
                // SSHD has consumed the length, command and id. Peek at the first field only
                // for path commands. Opaque handles and request IDs vary across sessions.
                if (trace != null) {
                    val path = when (type) {
                        SSH_FXP_OPEN, SSH_FXP_OPENDIR, SSH_FXP_LSTAT, SSH_FXP_STAT, SSH_FXP_REALPATH -> {
                            val offset = buffer.rpos()
                            buffer.string.also { buffer.rpos(offset) }
                        }
                        else -> null
                    }
                    trace.requests.add(SftpTrace.Request(type, path, length + Int.SIZE_BYTES))
                }
                super.doProcess(buffer, length, type, id)
            }

            override fun send(buffer: Buffer) {
                // SSHD already reserved the four-byte length prefix in the outbound buffer.
                trace?.recordReply(buffer)
                super.send(buffer)
            }

            override fun resolveFile(remote: String): Path {
                val blocked = denied
                if (blocked != null && (remote == blocked || remote.startsWith("$blocked/"))) {
                    refusals.incrementAndGet()
                    throw AccessDeniedException(remote)
                }
                return super.resolveFile(remote)
            }
        }
    }
}

internal data class SftpTrace(
    val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf()),
    val replies: MutableList<Int> = Collections.synchronizedList(mutableListOf()),
    @Volatile var dataBytes: Long = 0L
) {
    data class Request(val type: Int, val path: String?, val bytes: Int)

    @Synchronized fun recordReply(buffer: Buffer) {
        replies.add(buffer.available())
        // SFTP v3 DATA carries a length, type, request id and string length before the file bytes.
        if (buffer.array()[buffer.rpos() + Int.SIZE_BYTES].toInt() == SSH_FXP_DATA)
            dataBytes += buffer.available() - 13
    }

    fun checkShared(owner: OwnerIdentity) {
        // Connection checks may stat the owner directory and its books directory.
        for (request in requests) {
            val path = request.path ?: continue
            if (path.startsWith(owner.directory)) {
                assertTrue(path, path == owner.directory || path == "${owner.directory}/books")
                assertTrue(request.type == SSH_FXP_LSTAT || request.type == SSH_FXP_STAT)
            }
        }
    }

    fun checkScope(owner: OwnerIdentity, files: Set<ProfileFile>) {
        assertTrue(dataBytes > 0)
        assertEquals(requests.size, replies.size)
        assertTrue(requests.count { it.type == SSH_FXP_INIT } >= 2)
        assertTrue(requests.any { it.type == SSH_FXP_OPENDIR && it.path == "/books/objects" })
        val profiles = "/books/profiles"
        for (request in requests) {
            if (request.path == null) {
                // Unknown commands must not silently escape the path audit.
                assertTrue(request.toString(), request.type in setOf(SSH_FXP_INIT, SSH_FXP_READ,
                    SSH_FXP_READDIR, SSH_FXP_CLOSE, SSH_FXP_FSTAT))
                continue
            }
            val path = Path.of("/").resolve(request.path).normalize().toString().replace('\\', '/')
            if (path == profiles) assertTrue(request.type == SSH_FXP_LSTAT || request.type == SSH_FXP_STAT)
            if (path.startsWith("$profiles/"))
                assertTrue(path, path == owner.directory || path.startsWith("${owner.directory}/"))
        }
        val opened = requests.filter { it.type == SSH_FXP_OPEN }.map { it.path }.toSet()
        for (file in files) assertTrue("${owner.directory}/${file.relativePath()}" in opened)
    }

    fun report(label: String) {
        val types = requests.groupingBy { getCommandMessageName(it.type).removePrefix("SSH_FXP_") }.eachCount()
        println("$label requests=${requests.size} sftpRequestBytes=${requests.sumOf { it.bytes }} " +
            "sftpReplyBytes=${replies.sum()} fileReadBytes=$dataBytes commands=$types")
    }
}
