package io.github.fpqc.doxa.cloudlibrary.v4

import io.github.fpqc.doxa.cloudlibrary.v3.*
import java.io.File
import java.nio.file.FileSystem
import kotlinx.serialization.json.*
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.sftp.server.SftpSubsystem
import org.apache.sshd.sftp.server.SftpSubsystemFactory

/** Keep even absolute SFTP paths in the fixture and give JSch a real non-root home. */
internal fun SshServer.fixtureHomes(parent: File, directory: String) {
    fileSystemFactory = VirtualFileSystemFactory(parent.toPath())
    subsystemFactories = listOf(object : SftpSubsystemFactory() {
        override fun createSubsystem(channel: ChannelSession): SftpSubsystem =
            object : SftpSubsystem(channel, this) {
                override fun setFileSystem(fs: FileSystem) {
                    super.setFileSystem(fs)
                    defaultDir = fs.getPath("/$directory")
                }
            }
    })
}

internal const val FIXTURE_GATE = "./.local/lib/doxa-remote/gate"

/** Interop uses all actual release assets. A developer can also supply a standalone test binary. */
internal fun keyFixtureBundle(): HelperBundle {
    System.getProperty("doxa.catalog.fixture.assets")?.let { assets ->
        return HelperBundle { File(assets, it).inputStream() }
    }
    val x64 = File(requireNotNull(System.getenv("DOXA_GATE_BINARY"))).readBytes()
    fun bytes(name: String) = if (name == Architecture.X64.target) x64 else name.encodeToByteArray()
    val manifest = buildJsonObject {
        put("schema", 4)
        put("version", "0.1.0")
        for (name in listOf("minProtocol", "maxProtocol", "protocol")) put(name, "1.0")
        put("sourceDigest", "a".repeat(64))
        put("sourceRevision", "b".repeat(40))
        putJsonObject("targets") {
            for (arch in Architecture.entries) putJsonObject(arch.target) {
                put("target", arch.target)
                put("architecture", arch.target.substringBefore('-'))
                put("length", bytes(arch.target).size)
                put("sha256", bytes(arch.target).sha())
            }
        }
    }
    return HelperBundle { if (it == "manifest.json") manifest.canonical().inputStream() else bytes(it).inputStream() }
}
