package io.github.fpqc.doxa.pdf

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable

/** A temporary open and a library tab can address the same URI. Resolving the fast ID
 * or retrying a password belongs to the current request and must not replace it. */
internal class PdfDocumentMount(
    val uri: Uri,
    val requestedId: String?,
    paneId: String?,
    val pendingPage: MutableState<Int?>,
    val selectedBox: MutableState<String?>,
    val password: MutableState<String?>,
    val printBlocked: MutableState<Boolean>,
) {
    // A spread switch can suspend while the pager lays out. Keep the target local to this mount.
    val pendingSpreadPage = mutableStateOf<Int?>(null)
    val resolvedId = mutableStateOf(paneId)
    val ready = mutableStateOf(false)
    val restored = mutableStateOf(false)
    val textBoxState = PdfViewerTextBoxSurfaceState()
}

@Composable
internal fun rememberPdfDocumentMount(
    uri: Uri,
    requestedId: String?,
    paneId: String?,
    initialPage: Int?,
): PdfDocumentMount = key(uri.toString(), requestedId, paneId) {
    val page = rememberSaveable { mutableStateOf(initialPage) }
    val box = rememberSaveable { mutableStateOf<String?>(null) }
    val password = rememberSaveable { mutableStateOf<String?>(null) }
    val blocked = rememberSaveable { mutableStateOf(false) }
    remember { PdfDocumentMount(uri, requestedId, paneId, page, box, password, blocked) }
}
