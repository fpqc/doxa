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
internal fun SftpSizeDialog(atLimit: Boolean, heed: () -> Unit, proceed: () -> Unit) {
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
                    Text(cloudText(R.string.cl_lib_one_thousand_and_one_books), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(cloudText(R.string.cl_lib_unlike_scheherazade_doxa_tan_has_her_limits), Modifier.weight(1f))
                    Image(painterResource(R.drawable.doxa_tan_nights), contentDescription = null, modifier = Modifier.size(120.dp))
                }
                Text(if (atLimit) cloudText(R.string.cl_lib_your_personal_sftp_library_has_reached_the_recommended)
                    else cloudText(R.string.cl_lib_these_uploads_would_take_your_personal_sftp_library))
                Text(cloudText(R.string.cl_lib_beyond_this_limit_performance_and_data_consistency_are))

                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                val padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                OutlinedButton(heed, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    border = border, contentPadding = padding) {
                    Text(cloudText(R.string.cl_lib_heed_the_librarian), color = colors.onSurface, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
                OutlinedButton(proceed, Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                    border = border, contentPadding = padding) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(cloudText(R.string.cl_lib_press_on_like_the_king_of_thieves), color = orange,
                            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        Text(cloudText(R.string.cl_lib_continue_at_your_own_risk), color = colors.onSurfaceVariant,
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
    client.additions.firstOrNull()?.takeIf { client.canManageLibrary && it.source.current() }?.let { prompt ->
        val cancel = { client.answerAddAgain(prompt, false) }
        AlertDialog(
            onDismissRequest = cancel,
            title = { Text(cloudText(R.string.cl_lib_readd)) },
            text = { Text(cloudText(R.string.cl_lib_readd_body, prompt.title)) },
            dismissButton = { TextButton(cancel) { Text(cloudText(R.string.cl_lib_cancel)) } },
            confirmButton = { TextButton({ client.answerAddAgain(prompt, true) }) { Text(cloudText(R.string.cl_lib_readd)) } },
        )
        return
    }
    val batch=client.batch
    if(client.canManageLibrary && batch.isNotEmpty()) {
        var save by remember(batch) { mutableStateOf(false) }
        AlertDialog(onDismissRequest={ client.answer(false,false) },title={ Text(cloudText(R.string.cl_lib_add_to_cloud_library)) },
            text={ Column { Text(cloudText(R.string.cl_lib_choose_where_to_keep_these_books_selected, batch.size))
                CheckLine(cloudText(R.string.cl_lib_remember_this_answer_for_this_library),save) { save=it } } },
            dismissButton={ TextButton({ client.answer(false,save) }) { Text(cloudText(R.string.cl_lib_only_on_this_device)) } },
            confirmButton={ TextButton({ client.answer(true,save) }) { Text(cloudText(R.string.cl_lib_upload_to_cloud)) } })
        return
    }
    client.extractionPrompt?.takeIf { client.canManageLibrary }?.let { row ->
        val dismiss={ client.extractionPrompt=null }
        AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_re_extract_metadata)) },
            text={ Text(cloudText(R.string.cl_lib_doxa_can_recover_metadata_from_this_device_s)) },
            dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
            confirmButton={ TextButton({ dismiss();client.recoverMetadata(row) }) { Text(cloudText(R.string.cl_lib_re_extract_metadata_16486)) } })
        return
    }
    client.verifyPrompt?.takeIf { client.canManageLibrary }?.let { row ->
        val dismiss={ client.verifyPrompt=null }
        AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_verify_upload)) },
            text={ Text(if (state?.mode == Mode.SFTP)
                cloudText(R.string.cl_lib_sftp_verification_reads_the_entire_file_over_your)
                else cloudText(R.string.cl_lib_doxa_will_check_this_device_s_copy_against)) },
            dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
            confirmButton={ TextButton({ dismiss();client.request(listOf(row),manual=true) }) { Text(cloudText(R.string.cl_lib_verify)) } })
        return
    }
    client.removal?.takeIf { client.canManageLibrary && it.provider === client.manager.provider }?.let { prompt ->
        key(prompt) {
            val single = prompt.items.singleOrNull()
            val host = prompt.provider.state.binding.host
            val dismiss = { client.removal = null }
            val confirm = { client.confirm(prompt) }
            if (single == null) {
                BatchDeletionDialog(host, prompt.items.map { it.row.cardTitle() }, dismiss, confirm)
            } else {
                var checked by remember { mutableStateOf(false) }
                AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_permanently_delete)) },
                    text={ Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(cloudText(R.string.cl_lib_on, single.row.displayName, host))
                        if (state?.mode == Mode.RESTRICTED && state.profileKey != null)
                            Text(cloudText(R.string.cl_lib_delete_this_book_for_everyone_and_remove_this))
                        else Text(cloudText(R.string.cl_lib_remove_cloud_files_the_device_copy_and_all, single.plan.files))
                        Text(cloudText(R.string.cl_lib_confirmation, single.plan.digest.take(16)))
                        if(state?.mode==Mode.SFTP) Text(cloudText(R.string.cl_lib_use_only_one_writing_device_sftp_cannot_exclude))
                        CheckLine(cloudText(R.string.cl_lib_i_understand_this_cannot_be_undone),checked) { checked=it }
                    } },
                    dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
                    confirmButton={ TextButton(confirm,enabled=checked) { Text(cloudText(R.string.cl_lib_permanently_delete_2eea1)) } })
            }
        }
        return
    }
    if(client.hidePrompt.isNotEmpty()) {
        val rows=client.hidePrompt
        val dismiss={ client.hidePrompt=emptyList() }
        AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_remove_download_and_hide)) },
            text={ Text(if (client.canSyncReading)
                cloudText(R.string.cl_lib_remove_verified_downloads_here_and_hide_these_books)
                else cloudText(R.string.cl_lib_remove_verified_downloads_and_hide_these_books_on)) },
            dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
            confirmButton={ TextButton({ client.hideLocal(rows) }) { Text(cloudText(R.string.cl_lib_remove_download_and_hide_9cf13)) } })
    }
}

@Composable
internal fun ReadingDialogs(client:PrimaryLibrary) {
    val reading=client.reading
    reading.offer?.let { offer ->
        val loc=offer.remote.getValue("locator").jsonObject
        val page=loc["page"]?.jsonPrimitive?.intOrNull?.let { cloudText(R.string.cl_lib_page, it+1) }
            ?: loc["chapter"]?.jsonPrimitive?.intOrNull?.let { cloudText(R.string.cl_lib_chapter, it+1) } ?: cloudText(R.string.cl_lib_the_saved_position)
        val dismiss={ reading.respond(offer,false) }
        AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_continue_from_on_your_other_device, page)) },
            dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_stay_here)) } },
            confirmButton={ TextButton({ reading.respond(offer,true) }) { Text(cloudText(R.string.cl_lib_continue)) } })
        return
    }
    reading.reviewing?.let { note ->
        val versions=note.heads.versions
        var selected by remember(note) { mutableIntStateOf(0) }
        val version=versions[selected]
        var edit by remember(version) { mutableStateOf(version.noteText.orEmpty()) }
        val dismiss={ reading.reviewing=null }
        val enabled=client.manager.provider!=null && client.canSyncReading
        AlertDialog(onDismissRequest=dismiss,title={ Text(cloudText(R.string.cl_lib_note_conflict)) },text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Suppress("DEPRECATION")
                ScrollableTabRow(selected,edgePadding=0.dp) {
                    versions.forEachIndexed { i,v ->
                        Tab(i==selected,{ selected=i },text={ Text(v.device.take(8)+" · "+date(v.updated)) })
                    }
                }
                OutlinedTextField(edit,{ edit=it },readOnly=!enabled,label={ Text(cloudText(R.string.cl_lib_note)) })
                TextButton({ edit=note.heads.combined() },enabled=enabled) { Text(cloudText(R.string.cl_lib_combine)) }
                TextButton({ reading.resolve(note,version.noteText) },enabled=enabled) { Text(cloudText(R.string.cl_lib_keep_this_one)) }
            }
        },dismissButton={ TextButton(dismiss) { Text(cloudText(R.string.cl_lib_close)) } },
            confirmButton={ TextButton({ reading.resolve(note,edit) },enabled=enabled) { Text(cloudText(R.string.cl_lib_save)) } })
    }
}

@Composable
internal fun BatchDeletionDialog(host: String, titles: List<String>, dismiss: () -> Unit, confirm: () -> Unit) {
    var checked by remember(host, titles) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(cloudText(R.string.cl_lib_permanently_delete)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(cloudText(R.string.cl_lib_delete_batch, titles.size, host))
                titles.forEachIndexed { index, title ->
                    Text("${index + 1}. $title", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                }
                CheckLine(cloudText(R.string.cl_lib_i_understand_this_cannot_be_undone), checked) { checked = it }
            }
        },
        dismissButton = { TextButton(dismiss) { Text(cloudText(R.string.cl_lib_cancel)) } },
        confirmButton = {
            TextButton(confirm, enabled = checked && titles.isNotEmpty()) {
                Text(cloudText(R.string.cl_lib_permanently_delete_2eea1), color = if (checked)
                    MaterialTheme.colorScheme.error else Color.Unspecified)
            }
        }
    )
}
