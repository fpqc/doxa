package io.github.fpqc.doxa

import android.os.Bundle
import android.os.SystemClock.elapsedRealtime
import androidx.test.platform.app.InstrumentationRegistry
import com.jcraft.jsch.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64

/** Direct socket and bare JSch controls. No Doxa controller, parser, database or file writes. */
class UsbThroughputBenchmark {
    @Test fun measure() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("usbTransport"))
        val mode = args.getString("usbTransport")
        val expected = args.getString("usbBytes")?.toLong() ?: 122735993L
        require(expected > 0)
        val windowMiB = args.getString("usbWindowMiB")?.toInt() ?: if (mode == "SSH") 1 else 2
        require(windowMiB in 1..64)
        val window = windowMiB * 1024 * 1024
        val port = requireNotNull(args.getString("sftpBatchPort")).toInt()
        val pin = requireNotNull(args.getString("sftpFingerprint"))
        val runner = InstrumentationRegistry.getInstrumentation()
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        var start = 0L
        var end = 0L
        val sink = object : OutputStream() {
            override fun write(b: Int) = error("Expected packets")
            @Synchronized override fun write(data: ByteArray, off: Int, len: Int) {
                if (count == 0L) start = elapsedRealtime()
                digest.update(data, off, len)
                count += len
                end = elapsedRealtime()
            }
        }
        val before = elapsedRealtime()
        when (mode) {
            "TCP" -> Socket("127.0.0.1", port).use {
                it.soTimeout = 30000
                it.getInputStream().copyTo(sink, 65536)
            }
            "SSH", "SSH_FILE", "SFTP", "SFTP64", "SFTP256", "SCP" -> {
                val client = JSch()
                client.hostKeyRepository = object : HostKeyRepository by client.hostKeyRepository {
                    override fun check(host: String, key: ByteArray): Int {
                        val hash = MessageDigest.getInstance("SHA-256").digest(key)
                        val identity = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
                        return if (identity == pin) HostKeyRepository.OK else HostKeyRepository.CHANGED
                    }
                }
                val session = client.getSession("reader", "127.0.0.1", port)
                try {
                    session.setConfig("StrictHostKeyChecking", "yes")
                    session.setConfig("PreferredAuthentications", "password")
                    session.setPassword(File(runner.targetContext.cacheDir, "usb-sftp.password").readBytes())
                    session.timeout = 30000
                    session.connect(20000)
                    when (mode) {
                        "SFTP", "SFTP64", "SFTP256" -> {
                            val channel = session.openChannel("sftp") as ChannelSftp
                            val depth = mode.removePrefix("SFTP").ifEmpty { "4" }.toInt()
                            channel.bulkRequests = depth
                            channel.connectWithWindow(window)
                            assertEquals(depth, channel.bulkRequests)
                            channel.get("/fixture.epub").use { it.copyTo(sink, 65536) }
                        }
                        "SCP" -> receiveScp(session, expected, sink, window)
                        else -> {
                            val channel = session.openChannel("exec") as ChannelExec
                            channel.setCommand(if (mode == "SSH_FILE") "doxa-benchmark-file" else "doxa-benchmark-bytes")
                            channel.setOutputStream(sink)
                            channel.connectWithWindow(window)
                            while (!channel.isClosed && elapsedRealtime() - before < 120000) Thread.sleep(5)
                            assertEquals(0, channel.exitStatus)
                        }
                    }
                } finally {
                    session.disconnect()
                }
            }
            else -> error("Unknown benchmark")
        }
        val duration = elapsedRealtime() - before
        synchronized(sink) {
            assertEquals(expected, count)
            assertEquals(args.getString("usbDigest"), Base64.getEncoder().encodeToString(digest.digest()))
            runner.sendStatus(2, Bundle().apply {
                putString("stream", "\nmode=$mode bytes=$count payloadMs=${end-start} totalMs=$duration digest=ok windowMiB=$windowMiB\n")
            })
        }
    }

    private fun Channel.connectWithWindow(window: Int) {
        setLocalWindowSizeMax(window)
        connect(20000)
        assertEquals(window, getLocalWindowSizeMax())
    }

    // Single, fixed file only. Never use a server-supplied name as a local path.
    private fun receiveScp(session: Session, expected: Long, sink: OutputStream, window: Int) {
        val channel = session.openChannel("exec") as ChannelExec
        channel.setCommand("scp -f fixture.epub")
        val input = DataInputStream(channel.inputStream)
        val output = channel.outputStream
        fun acknowledge() {
            output.write(0)
            output.flush()
        }
        channel.connectWithWindow(window)
        acknowledge()
        val header = StringBuilder()
        while (true) {
            val c = input.readUnsignedByte()
            if (c == 10) break
            check(header.length < 128 && c in 32..126)
            header.append(c.toChar())
        }
        check(Regex("C[0-7]{4} $expected fixture[.]epub").matches(header))
        acknowledge()
        var left = expected
        val buffer = ByteArray(65536)
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            check(n > 0)
            sink.write(buffer, 0, n)
            left -= n
        }
        assertEquals(0, input.readUnsignedByte())
        acknowledge()
        assertEquals(-1, input.read())
        val deadline = elapsedRealtime() + 10000
        while (!channel.isClosed && elapsedRealtime() < deadline) Thread.sleep(5)
        assertEquals(0, channel.exitStatus)
    }
}
