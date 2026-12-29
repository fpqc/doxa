package io.github.fpqc.doxa.cloudlibrary.v3

import java.util.concurrent.CancellationException

/** Called only by a full-account login. Never upgrade or replace the live library gate here. */
internal fun Host.keyTool(bundle: HelperBundle, installApproved: Boolean): String {
    try {
        val machine = execute("uname -m", byteArrayOf().inputStream()) { it.bounded(65) }
        val entry = bundle.artifact(Architecture.detect(machine))
        val uid = Installer(this, bundle, null).checkTree(false)
        val gate = "$home/$GATE"
        val file = stat(gate)
        if (file != null && file.regular && file.uid == uid && file.mode == 448 &&
            file.size == entry.size.toLong() && get(gate).use { it.bounded(entry.size) }.sha() == entry.digest)
            return "./$GATE"

        // Older gates predate key transactions. The utility never activates sharing or fences SFTP.
        val utility = Installer(this, bundle, null, keySetup = true)
        if (!utility.verify(ArtifactRecord(entry.digest, entry.size))) {
            if (!installApproved) throw SetupFailure("Allow Doxa to install the SSH key utility or add the public key manually.")
            utility.install(entry)
        }
        return "./$KEY_TOOLS/${entry.digest}/doxa-remote"
    } catch (e: CancellationException) {
        throw e
    } catch (e: SetupFailure) {
        throw e
    } catch (_: Exception) {
        throw SetupFailure("Could not verify the SSH key utility. Check SSH command and SFTP access to the account’s home folder.")
    }
}
