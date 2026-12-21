package io.github.fpqc.doxa

import android.os.Bundle
import android.os.SystemClock.elapsedRealtime
import androidx.test.platform.app.InstrumentationRegistry
import com.jcraft.jsch.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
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
            "SSH" -> {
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
                    val channel = session.openChannel("exec") as ChannelExec
                    channel.setCommand("doxa-benchmark-bytes")
                    channel.setOutputStream(sink)
                    channel.connect(20000)
                    while (!channel.isClosed && elapsedRealtime() - before < 120000) Thread.sleep(5)
                    assertEquals(0, channel.exitStatus)
                } finally {
                    session.disconnect()
                }
            }
            else -> error("Unknown benchmark")
        }
        val duration = elapsedRealtime() - before
        synchronized(sink) {
            assertEquals(122735993L, count)
            assertEquals(args.getString("usbDigest"), Base64.getEncoder().encodeToString(digest.digest()))
            runner.sendStatus(2, Bundle().apply {
                putString("stream", "\nmode=$mode bytes=$count payloadMs=${end-start} totalMs=$duration digest=ok\n")
            })
        }
    }
}
