package io.github.fpqc.doxa.epubreader

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.fpqc.doxa.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun EpubDrawerImages.rememberImageSave(
    open: Boolean,
    hidden: Boolean,
): (EpubReaderImageReference) -> Unit {
    LaunchedEffect(this, open, hidden) { loadIfNeeded(open, hidden) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // A source can be a large inline data URI. Only its drawer identity belongs in saved state.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/*")) { uri ->
        val id = pending
        pending = null
        if (uri != null && id != null) scope.launch {
            val message = try {
                val image = checkNotNull(resolveDownload(id))
                withContext(Dispatchers.IO) {
                    val bytes = checkNotNull(image.readDownloadBytes())
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(bytes) }
                }
                context.getString(R.string.saved_image_message, image.suggestedDownloadFileName())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                context.getString(R.string.error_save_image)
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    return { image ->
        pending = image.id
        picker.launch(image.suggestedDownloadFileName())
    }
}
