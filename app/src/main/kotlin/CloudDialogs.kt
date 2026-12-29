package io.github.fpqc.doxa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.fpqc.doxa.cloudlibrary.v3.Mode
import kotlinx.serialization.json.*
import java.text.DateFormat
import java.util.Date

private fun date(time:Long)=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(time))

@Composable
private fun CheckLine(text:String,value:Boolean,change:(Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Checkbox(value,change)
        Text(text)
    }
}

@Composable
internal fun CloudOptions(client:PrimaryLibrary) {
    val data=client.index
    client.catalogMessage?.let { Text(it) }
    Text("Library details",style=MaterialTheme.typography.titleMedium)
    data?.let { Text(it.books.size.toString()+" books · Last updated "+date(it.checked)) }
    if (client.canManageLibrary) LibraryManagement(client)
    else if (client.canSyncReading)
        Text("Download books and sync reading progress, annotations, hidden books and shelves with this profile. Metadata edits stay on this device.")
    else Text("Download books to read here. Progress, annotations, hidden books, shelves and metadata edits stay on this device.")
    for(id in client.hidden) {
        TextButton({ client.hide(id,false) }) { Text("Unhide "+(client.ui.catalog.value.books[id]?.name ?: id.take(12))) }
    }
    for(note in client.reading.conflicts) {
        TextButton({ client.reading.reviewing=note }) {
            Badge { Text("Conflict") }
            Text(" "+(client.ui.catalog.value.books[note.id]?.name ?: "Note"))
        }
    }
    if (client.ui.transfers.active == null) TransferLine(client)
}

@Composable
private fun LibraryManagement(client:PrimaryLibrary) {
    val data=client.index
    val ready=client.manager.provider!=null && !client.working
    Text("Add books through Doxa. Metadata edits stay in Doxa. Other apps still see the original file.")
    for((key,label) in listOf("wifi" to "Upload only on Wi-Fi","verify" to "Verify SFTP uploads automatically on Wi-Fi")) {
        if (key == "verify" && client.manager.state?.mode != Mode.SFTP) continue
        var checked by remember(client.manager.state,key) { mutableStateOf(client.enabled(key)) }
        CheckLine(label,checked) { checked=it;client.remember(key,it) }
    }
    TextButton({ client.resetChoice() }) { Text("Ask again when adding books") }
    Button({ client.refresh(true) },enabled=ready) { Text("Rebuild catalog") }
    var warn by remember { mutableStateOf(false) }
    TextButton({ warn=true },enabled=ready) { Text("Verify library") }
    if(warn) AlertDialog(onDismissRequest={ warn=false },title={ Text("Verify library?") },
        text={ Text("Reads every book without changing it. Large books may take a long time."+
            if(client.manager.state?.mode==Mode.SFTP) " SFTP reads all bytes over your connection. Data charges may apply." else "") },
        confirmButton={ TextButton({ warn=false;client.audit() }) { Text("Verify") } },
        dismissButton={ TextButton({ warn=false }) { Text("Cancel") } })
    val review=client.diagnostics?.takeIf { it.library==client.library }
    if (client.checkDamage) AlertDialog(onDismissRequest={ client.checkDamage=false },
        title={ Text("Check damaged books?") },
        text={ Text("Doxa will read affected books and covers over SFTP to verify library membership. Data charges may apply. Cancel to keep the previous catalog.") },
        confirmButton={ TextButton({ client.checkDamage=false; client.refresh(true,true) }) { Text("Check books") } },
        dismissButton={ TextButton({ client.checkDamage=false }) { Text("Cancel") } })
    if (review?.incomplete==true) Text("Catalog rebuild incomplete. Previous catalog kept. Check damaged books before using this library.")
    for((key,problem) in (review ?: data)?.problems.orEmpty().entries.take(30)) {
        Text(problem+" · "+key.take(12)+" · No changes made")
        val d=review?.recoverable?.get(key)
        if (d != null && client.manager.provider?.profileReader != null)
            Text("Keep the original. This damaged generation needs server review before it can be replaced.")
        else if(d!=null && client.manager.provider?.readOnly==false) {
            TextButton({ client.reviewRecovery(d) },enabled=ready) { Text("Recover as a new book") }
        } else if(review!=null && key !in review.books && !key.startsWith("leftover-")) {
            Text("Recovery blocked. The library could not verify this generation and its history.")
        }
    }
    client.recovery?.let { (plan,row) ->
        AlertDialog(onDismissRequest={ client.recovery=null },title={ Text("Recover as a new book?") },
            text={ Text(row.displayName+" · "+plan.damaged.key.bookHash.take(12)+
                "\nDoxa will upload a verified copy with empty history. Positions, annotations and pending changes stay with the old generation. Its files remain under Leftover files.") },
            confirmButton={ TextButton(client::startFresh,enabled=ready) { Text("Recover as a new book") } },
            dismissButton={ TextButton({ client.recovery=null }) { Text("Cancel") } })
    }
}

@Composable
internal fun TransferLine(client:PrimaryLibrary) {
    val s=client.status ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(s.title+" · "+s.phase,Modifier.weight(1f),maxLines=2)
            if(client.working) TextButton(client::cancel) { Text("Cancel") }
            else TextButton({ client.refresh() }) { Text("Retry") }
        }
        if(s.total>0) LinearProgressIndicator(progress={ (s.done.toFloat()/s.total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
    }
}

@Composable
private fun SftpSizeDialog(atLimit: Boolean, heed: () -> Unit, proceed: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val orange = if (colors.surface.luminance() < .2f) Color(0xFFEF710C) else Color(0xFFA83E00)
    val border = BorderStroke(1.dp, colors.outlineVariant)
    Dialog(onDismissRequest = heed, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(16.dp).widthIn(max = 460.dp).fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = border
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(24.dp)) {
                        val u = size.width / 24
                        val outline = Path().apply {
                            moveTo(12 * u, 3 * u)
                            lineTo(22 * u, 20 * u)
                            lineTo(2 * u, 20 * u)
                            close()
                        }
                        drawPath(outline, orange, style = Stroke(2 * u, join = StrokeJoin.Round))
                        drawLine(orange, Offset(12 * u, 10 * u), Offset(12 * u, 13 * u), 2 * u, StrokeCap.Round)
                        drawCircle(orange, u, Offset(12 * u, 16.5f * u))
                    }
                    Text("One Thousand and One Books", style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Unlike Scheherazade, Doxa-tan has her limits.", Modifier.weight(1f))
                    Image(painterResource(R.drawable.doxa_tan_nights), contentDescription = null, modifier = Modifier.size(120.dp))
                }
                Text(if (atLimit) "Your SFTP-only library has reached the recommended maximum of 1,000 books."
                    else "These uploads would take your SFTP-only library past the recommended maximum of 1,000 books.")
                Text("Beyond this limit, performance and data consistency are not guaranteed. " +
                    "Doxa-tan strongly recommends installing the Cloud Librarian helper.")
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                OutlinedButton(heed, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    border = border, contentPadding = padding) {
                    Text("Heed the librarian", color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
                OutlinedButton(proceed, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    border = border, contentPadding = padding) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Press on like the King of Thieves", color = orange,
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Text("Continue at your own risk", color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudDialogs(client:PrimaryLibrary) {
    val state = client.manager.state
    client.uploadWarning?.takeIf { state?.mode == Mode.SFTP && it.binding == state.binding }?.let { prompt ->
        SftpSizeDialog(prompt.atLimit, heed = { client.answerSizeWarning(prompt, false) },
            proceed = { client.answerSizeWarning(prompt, true) })
        return
    }
    val batch=client.batch
    if(client.canManageLibrary && batch.isNotEmpty()) {
        var save by remember(batch) { mutableStateOf(false) }
        AlertDialog(onDismissRequest={ client.answer(false,false) },title={ Text("Add to your cloud library?") },
            text={ Column { Text("Choose where to keep "+batch.size+" book(s).")
                CheckLine("Remember this answer for this library",save) { save=it } } },
            dismissButton={ TextButton({ client.answer(false,save) }) { Text("Only on this device") } },
            confirmButton={ TextButton({ client.answer(true,save) }) { Text("Upload to cloud") } })
        return
    }
    client.extractionPrompt?.takeIf { client.canManageLibrary }?.let { row ->
        val dismiss={ client.extractionPrompt=null }
        AlertDialog(onDismissRequest=dismiss,title={ Text("Re-extract metadata?") },
            text={ Text("Doxa can recover metadata from this device’s copy. The original file and record will stay unchanged. Covers stay on this device.") },
            dismissButton={ TextButton(dismiss) { Text("Cancel") } },
            confirmButton={ TextButton({ dismiss();client.recoverMetadata(row) }) { Text("Re-extract metadata") } })
        return
    }
    client.verifyPrompt?.takeIf { client.canManageLibrary }?.let { row ->
        val dismiss={ client.verifyPrompt=null }
        AlertDialog(onDismissRequest=dismiss,title={ Text("Verify upload?") },
            text={ Text(if (state?.mode == Mode.SFTP)
                "SFTP verification reads the entire file over your connection. Data charges may apply."
                else "Doxa will check this device’s copy against the file held by the Cloud Librarian.") },
            dismissButton={ TextButton(dismiss) { Text("Cancel") } },
            confirmButton={ TextButton({ dismiss();client.request(listOf(row),manual=true) }) { Text("Verify") } })
        return
    }
    client.removal?.takeIf { client.canManageLibrary }?.let { prompt ->
        var checked by remember(prompt) { mutableStateOf(false) }
        val dismiss={ client.removal=null }
        AlertDialog(onDismissRequest=dismiss,title={ Text("Permanently delete?") },
            text={ Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(prompt.row.displayName+" on "+client.manager.state?.binding?.host)
                if (state?.mode == Mode.RESTRICTED && state.profileKey != null)
                    Text("Delete this book for everyone and remove this device’s copy. Saved profile history stays on the server and cannot be used with a new copy of the book.")
                else Text("Remove "+prompt.plan.files+" cloud files, the device copy and all bookmarks and annotations. A deletion record remains. An older fallback catalog can retain metadata until its slot is reused.")
                Text("Confirmation "+prompt.plan.digest.take(16))
                if(client.manager.state?.mode==Mode.SFTP) Text("Use only one writing device. SFTP cannot exclude other writers.")
                CheckLine("I understand this cannot be undone",checked) { checked=it }
            } },
            dismissButton={ TextButton(dismiss) { Text("Cancel") } },
            confirmButton={ TextButton({ client.confirm(prompt) },enabled=checked) { Text("Permanently delete") } })
        return
    }
    if(client.hidePrompt.isNotEmpty()) {
        val rows=client.hidePrompt
        val dismiss={ client.hidePrompt=emptyList() }
        AlertDialog(onDismissRequest=dismiss,title={ Text("Delete on this device and hide?") },
            text={ Text(if (client.canSyncReading)
                "Remove verified downloads here and hide these books on devices using this profile. The shared books stay in the library."
                else "Remove verified downloads and hide these books on this device. The shared books stay in the library.") },
            dismissButton={ TextButton(dismiss) { Text("Cancel") } },
            confirmButton={ TextButton({ client.hideLocal(rows) }) { Text("Delete on this device and hide") } })
    }
}

@Composable
internal fun ReadingDialogs(client:PrimaryLibrary) {
    val reading=client.reading
    reading.offer?.let { offer ->
        val loc=offer.remote.getValue("locator").jsonObject
        val page=loc["page"]?.jsonPrimitive?.intOrNull?.let { "page "+(it+1) }
            ?: loc["chapter"]?.jsonPrimitive?.intOrNull?.let { "chapter "+(it+1) } ?: "the saved position"
        val dismiss={ reading.respond(offer,false) }
        AlertDialog(onDismissRequest=dismiss,title={ Text("Continue from $page on your other device?") },
            dismissButton={ TextButton(dismiss) { Text("Stay here") } },
            confirmButton={ TextButton({ reading.respond(offer,true) }) { Text("Continue") } })
        return
    }
    reading.reviewing?.let { note ->
        val versions=note.heads.versions
        var selected by remember(note) { mutableIntStateOf(0) }
        val version=versions[selected]
        var edit by remember(version) { mutableStateOf(version.noteText.orEmpty()) }
        val dismiss={ reading.reviewing=null }
        val enabled=client.manager.provider!=null && client.canSyncReading
        AlertDialog(onDismissRequest=dismiss,title={ Text("Note conflict") },text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Suppress("DEPRECATION")
                ScrollableTabRow(selected,edgePadding=0.dp) {
                    versions.forEachIndexed { i,v ->
                        Tab(i==selected,{ selected=i },text={ Text(v.device.take(8)+" · "+date(v.updated)) })
                    }
                }
                OutlinedTextField(edit,{ edit=it },readOnly=!enabled,label={ Text("Note") })
                TextButton({ edit=note.heads.combined() },enabled=enabled) { Text("Combine") }
                TextButton({ reading.resolve(note,version.noteText) },enabled=enabled) { Text("Keep this one") }
            }
        },dismissButton={ TextButton(dismiss) { Text("Close") } },
            confirmButton={ TextButton({ reading.resolve(note,edit) },enabled=enabled) { Text("Save") } })
    }
}
