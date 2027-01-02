package io.github.fpqc.doxa

import android.content.ContentResolver
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val doxaPublicLine = Regex(
    """restrict(?:,command="[^"]+")? (?:ecdsa-sha2-nistp256|ssh-rsa) [A-Za-z0-9+/]+={0,2} """ +
        """(doxa-(?:full|admin|device)-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})(?: Doxa: [A-Za-z0-9._ -]{1,170})?"""
)

/** Preserve every server restriction and the generated comment, including the first owner’s command. */
internal class PublicKeyFile(line: String) {
    val name: String
    val bytes: ByteArray
    val tag: String

    init {
        require(line.length in 1..8191 && line.all { it in ' '..'~' })
        val label = requireNotNull(doxaPublicLine.matchEntire(line)).groupValues[1]
        name = "$label.pub"
        bytes = (line + "\n").encodeToByteArray()
        // Distinguish home-directory edits too. Save only the hash while Android shows the picker.
        tag = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}

@Composable
internal fun ExportPublicKeyButton(line: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember(line) { runCatching { PublicKeyFile(line) }.getOrNull() }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    fun notifyUser(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    val create = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { destination ->
        val expected = pending
        pending = null
        if (destination == null) return@rememberLauncherForActivityResult
        if (file == null || file.tag != expected) {
            notifyUser(cloudText(R.string.cl_setup_public_changed))
            return@rememberLauncherForActivityResult
        }
        writing = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(destination.scheme == ContentResolver.SCHEME_CONTENT)
                    checkNotNull(context.contentResolver.openOutputStream(destination, "wt")).use { it.write(file.bytes) }
                }
                notifyUser(cloudText(R.string.cl_setup_public_saved))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notifyUser(cloudText(R.string.cl_setup_public_failed))
            } finally {
                writing = false
            }
        }
    }
    TextButton({
        if (file == null) {
            notifyUser(cloudText(R.string.cl_setup_public_invalid))
        } else {
            pending = file.tag
            try {
                create.launch(file.name)
            } catch (_: Exception) {
                pending = null
                notifyUser(cloudText(R.string.cl_setup_picker_failed))
            }
        }
    }, modifier, enabled = enabled && pending == null && !writing) { Text(safeStringResource(R.string.cl_setup_public_save)) }
}
