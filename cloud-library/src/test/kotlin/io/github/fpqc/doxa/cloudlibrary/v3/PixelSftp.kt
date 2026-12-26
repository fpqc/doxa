package io.github.fpqc.doxa.cloudlibrary.v3

import java.io.File
import org.apache.sshd.common.config.keys.KeyUtils
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory

/** One virtual root, one temporary public key, no exec handler. Stop on supervisor EOF. */
fun main() {
    val base = File(".").canonicalFile
    check(base.parentFile == File(System.getProperty("user.home")) && base.name.startsWith("doxa-test-"))
    val pub = base.resolve("client.pub").readText()
    val keys = SimpleGeneratorHostKeyProvider(base.resolve("host").toPath()).apply { algorithm = "RSA" }
    val server = SshServer.setUpDefaultServer()
    server.host = "127.0.0.1"
    server.port = 0
    server.keyPairProvider = keys
    server.fileSystemFactory = VirtualFileSystemFactory(base.resolve("volume").toPath())
    server.subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
    server.setPublickeyAuthenticator { user,key,_ ->
        user == "reader" && pub.startsWith(PublicKeyEntry.toString(key) + " ")
    }
    try {
        server.start()
        println("${server.port} ${KeyUtils.getFingerPrint(keys.loadKeys(null).single().public)}")
        readlnOrNull()
    } finally {
        server.stop(true)
    }
}
