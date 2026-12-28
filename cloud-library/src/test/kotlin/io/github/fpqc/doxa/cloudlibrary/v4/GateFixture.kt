package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.rules.TemporaryFolder
import java.io.*

internal abstract class ExecOnly : Host {
    override val home: String get() = error("Unexpected SFTP")
    override fun stat(path: String): Entry? = error("Unexpected SFTP")
    override fun list(path: String): List<String> = error("Unexpected SFTP")
    override fun mkdir(path: String) = error("Unexpected SFTP")
    override fun chmod(path: String, mode: Int) = error("Unexpected SFTP")
    override fun put(path: String, body: InputStream, append: Boolean) = error("Unexpected SFTP")
    override fun get(path: String): InputStream = error("Unexpected SFTP")
    override fun rename(from: String, to: String) = error("Unexpected SFTP")
    override fun remove(path: String, directory: Boolean) = error("Unexpected SFTP")
    override fun close() = Unit
}

/** Disposable shared storage. Every gated exchange launches a fresh test helper process. */
internal class GateFixture(temp: TemporaryFolder, binding: Binding) {
    private val binary = System.getenv("DOXA_GATE_BINARY").also { assumeTrue(!it.isNullOrEmpty()) }
    val account = temp.newFolder("user").canonicalFile
    val folder = account.resolve("books").also { check(it.mkdir()) }
    val endpoint = binding.copy(root = folder.path, fingerprint = "SHA256:" + "A".repeat(43))
    val ssh = account.resolve(".ssh").also { check(it.mkdir()) }
    val managed = ssh.resolve("doxa_authorized_keys").also { check(it.createNewFile()) }
    init {
        for (directory in listOf(account, ssh, managed)) {
            java.nio.file.Files.setPosixFilePermissions(directory.toPath(),
                java.nio.file.attribute.PosixFilePermissions.fromString(if (directory.isDirectory) "rwx------" else "rw-------"))
        }
    }

    val disk: Host = object : Host {
        override val home = account.path
        override fun stat(path: String) = File(path).takeIf { it.exists() }?.let {
            Entry(1, 448, it.length(), it.isDirectory, it.isFile)
        }
        override fun get(path: String) = File(path).inputStream()
        override fun list(path: String) = File(path).list()!!.toList()
        override fun mkdir(path: String) { check(File(path).mkdir()) }
        override fun rename(from: String, to: String) { check(File(from).renameTo(File(to))) }
        override fun put(path: String, body: InputStream, append: Boolean) {
            FileOutputStream(path, append).use { body.copyTo(it) }
        }
        override fun chmod(path: String, mode: Int) = error("Unexpected chmod")
        override fun remove(path: String, directory: Boolean) = error("Unexpected delete")
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T =
            error("Unexpected exec during SFTP")
        override fun close() = Unit
    }

    val gate = account.resolve(".local/lib/doxa-remote/gate")

    fun install() {
        File(requireNotNull(binary)).copyTo(gate)
        java.nio.file.Files.setPosixFilePermissions(gate.toPath(),
            java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
    }

    fun hostFor(device: GateGrant?, temporary: String? = null): Host = object : ExecOnly() {
        override fun <T> execute(command: String, request: InputStream, consume: (InputStream) -> T): T {
            val args = if (temporary != null) {
                assertEquals("false", command)
                val line = managed.readLines().single { " --invite $temporary " in it }
                line.substringAfter("command=\"").substringBefore('"').split(' ')
            } else if (device == null) {
                assertEquals("./.local/lib/doxa-remote/gate --admin", command)
                listOf(gate.path, "--admin")
            } else {
                assertEquals("false", command)
                device.line(account.path).substringAfter("command=\"").substringBefore('"').split(' ')
            }
            val child = ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).apply {
                if (device == null && temporary == null) environment().remove("SSH_ORIGINAL_COMMAND")
                else environment()["SSH_ORIGINAL_COMMAND"] = "false"
            }.start()
            try {
                child.outputStream.use { request.copyTo(it) }
                return child.inputStream.use(consume).also { assertEquals(0, child.waitFor()) }
            } finally {
                child.destroyForcibly()
            }
        }
    }
}
