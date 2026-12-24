package io.github.fpqc.doxa.epubreader

import android.icu.text.BreakIterator
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpFontMode
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons
import kotlin.math.roundToInt

@Composable
internal fun RsvpOverlay(
    session: RsvpSession,
    readerBackground: Color,
    readerText: Color,
    sliderInset: Dp,
    onClose: () -> Unit,
) {
    var sheet by remember(session) { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) session.onHostBackgrounded()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val colors = MaterialTheme.colorScheme
    val focus = session.settings.darkFocusBackdrop
    val bg = if (focus) Color.Black else readerBackground
    val fg = if (focus) Color.White else readerText
    val accent = if (bg.luminance() < 0.4f) Color(0xFFEF5350) else Color(0xFFD32F2F)
    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            RsvpIcon(Icons.Default.Close, R.string.rsvp_close) { if (!session.isClosing) onClose() }
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(session.chapterTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.menu_rsvp_speed_read),
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                RsvpBookProgress(session)
            }
            val mode = session.settings.displayStyle
            FilledTonalButton(onClick = {
                session.setDisplayStyle(if (mode == RsvpDisplayStyle.LETTER_LOCK) RsvpDisplayStyle.NORMAL
                    else RsvpDisplayStyle.LETTER_LOCK)
            }, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text(stringResource(mode.label), style = MaterialTheme.typography.labelLarge)
            }
            RsvpIcon(Icons.Default.Settings, R.string.rsvp_settings) {
                session.pause()
                sheet = true
            }
        }
    }
    val stage: @Composable () -> Unit = {
        CompositionLocalProvider(LocalContentColor provides fg) {
            when {
                session.isLoading || session.isClosing -> CircularProgressIndicator(color = fg)
                session.isEmptyBook -> Text(stringResource(R.string.rsvp_empty_book))
                session.isLoadFailed -> RsvpMessage(R.string.rsvp_load_failed, R.string.rsvp_retry, session::retryOpen)
                session.isAtBookEnd -> RsvpMessage(R.string.rsvp_book_finished, R.string.rsvp_restart_chapter) {
                    session.restartCurrentChapter()
                }
                else -> RsvpWordStage(session, fg, accent, fg.copy(alpha = 0.35f))
            }
        }
    }
    val ready = session.currentWord != null && !session.isClosing
    val border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.8f))
    if (session.settings.detached) {
        BackHandler(!sheet && !session.isClosing, onClose)
        // Leave exposed page areas and the book slider in the reader's hit test path.
        BoxWithConstraints(
            Modifier.fillMaxSize().zIndex(100f).padding(bottom = sliderInset)
                .background(Color.Black.copy(alpha = session.settings.pageDim)).statusBarsPadding()
        ) {
            val compact = maxHeight < 420.dp
            val dockLimit = if (compact) maxHeight * 0.38f else minOf(254.dp, maxHeight * 0.42f)
            val band = minOf((session.settings.fontSizeSp * 1.6f + 54).dp, maxHeight * 0.26f)
            Surface(Modifier.align(Alignment.TopCenter), shape = RoundedCornerShape(16.dp),
                color = colors.surfaceContainerHigh.copy(alpha = 0.94f), content = header)
            // Reserve the same dock footprint throughout playback, including seeks and loading.
            Box(Modifier.fillMaxSize().padding(top = 48.dp, bottom = dockLimit + 12.dp),
                contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth().height(band).background(bg.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center) { stage() }
            }
            if (ready) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 6.dp)
                        .widthIn(max = 460.dp).fillMaxWidth().heightIn(max = dockLimit),
                    shape = RoundedCornerShape(28.dp), color = colors.surfaceContainerHigh.copy(alpha = 0.96f),
                    border = border
                ) { RsvpDock(session, compact) }
            }
        }
    } else {
        Dialog(
            onDismissRequest = { if (!session.isClosing) onClose() },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
        ) {
            Surface(Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
                shape = RoundedCornerShape(28.dp), color = colors.surfaceContainerHigh, border = border) {
                Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    header()
                    Box(Modifier.fillMaxWidth().heightIn(max = 200.dp).fillMaxHeight(0.36f)
                        .background(bg, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) { stage() }
                    if (ready) RsvpDock(session)
                }
            }
        }
    }
    if (sheet) RsvpSettingsSheet(session, accent) { sheet = false }
}

@Composable
private fun RsvpMessage(message: Int, action: Int, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(message), style = MaterialTheme.typography.titleMedium)
        Button(onClick, Modifier.padding(top = 12.dp)) { Text(stringResource(action)) }
    }
}

private val RsvpFontMode.family: FontFamily
    get() = when (this) {
        RsvpFontMode.MONOSPACE -> FontFamily.Monospace
        RsvpFontMode.READER_SANS -> FontFamily.SansSerif
        RsvpFontMode.READER_SERIF -> FontFamily.Serif
    }

@Composable
private fun RsvpWordStage(
    session: RsvpSession,
    fg: Color,
    accent: Color,
    guide: Color,
) {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val characters = remember { BreakIterator.getCharacterInstance() }
    val settings = session.settings
    val locked = settings.displayStyle == RsvpDisplayStyle.LETTER_LOCK
    val style = TextStyle(
        color = fg,
        fontFamily = settings.fontMode.family,
        fontSize = settings.fontSizeSp.sp
    )
    val label = stringResource(if (session.isPlaying) R.string.rsvp_tap_to_pause else R.string.rsvp_tap_to_start)
    Canvas(Modifier.fillMaxSize().clickable(onClickLabel = label, role = Role.Button) {
        session.togglePlayPause()
    }) {
        val halfBand = minOf(size.height / 2f - 1.dp.toPx(), style.fontSize.toPx() * 0.8f + 26.dp.toPx())
        if (halfBand <= 0f) return@Canvas
        if (locked) {
            val tick = minOf(24.dp.toPx(), halfBand * 0.4f)
            for (side in listOf(-1f, 1f)) {
                val y = center.y + side * halfBand
                drawLine(guide, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                drawLine(guide, Offset(center.x, y), Offset(center.x, y - side * tick), 1.5.dp.toPx())
            }
        }

        // Read the fast-changing cursor only during drawing.
        val word = session.currentWord
        if (session.isFixationBeat || word == null || word.text.isEmpty()) {
            if (locked) drawCircle(accent, 5.dp.toPx(), center)
            return@Canvas
        }
        var index = word.safeOrpIndex
        var end = index + 1
        if (locked && word.text.any { it.code >= 128 }) {
            characters.setText(word.text)
            end = characters.following(index)
            index = characters.preceding(end)
        }
        val text = if (locked) buildAnnotatedString {
            append(word.text.substring(0, index))
            withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) {
                append(word.text.substring(index, end))
            }
            append(word.text.substring(end))
        } else AnnotatedString(word.text)
        if (text.isEmpty()) return@Canvas
        val layout = measurer.measure(text, style, softWrap = false, maxLines = 1)
        val width = layout.size.width.toFloat()
        val height = layout.size.height.toFloat()
        if (width <= 0f || height <= 0f) return@Canvas
        val pivot = if (locked) {
            // AnnotatedString and getBoundingBox both use UTF-16 offsets; union across the grapheme.
            var minLeft = Float.POSITIVE_INFINITY
            var maxRight = Float.NEGATIVE_INFINITY
            for (offset in index until end) {
                val bounds = layout.getBoundingBox(offset)
                if (bounds.width > 0f && bounds.left.isFinite() && bounds.right.isFinite()) {
                    if (bounds.left < minLeft) minLeft = bounds.left
                    if (bounds.right > maxRight) maxRight = bounds.right
                }
            }
            val midpoint = if (minLeft <= maxRight) (minLeft + maxRight) / 2f else {
                (layout.getHorizontalPosition(index, true) + layout.getHorizontalPosition(end, true)) / 2f
            }
            midpoint.takeIf { it.isFinite() }?.coerceIn(0f, width) ?: width / 2f
        } else width / 2f

        // Uniformly shrink around the actual pivot, avoiding a second text layout.
        val available = (center.x - 16.dp.toPx()).coerceAtLeast(1f)
        val extent = maxOf(pivot, width - pivot)
        val verticalSpace = if (locked) halfBand - minOf(24.dp.toPx(), halfBand * 0.4f) else halfBand
        val factor = minOf(1f, available / extent, 2f * verticalSpace / height)
        withTransform({ scale(factor, factor, center) }) {
            drawText(layout, topLeft = Offset(center.x - pivot, center.y - height / 2f))
        }
    }
}

private val RsvpDisplayStyle.label: Int
    get() = when (this) {
        RsvpDisplayStyle.LETTER_LOCK -> R.string.rsvp_mode_letter_lock
        RsvpDisplayStyle.NORMAL -> R.string.rsvp_mode_normal
    }

@Composable
private fun RsvpBookProgress(session: RsvpSession) {
    val percent by remember(session) {
        derivedStateOf {
            session.bookProgress?.takeIf { it.isFinite() }?.let { (it.coerceIn(0f, 1f) * 100).roundToInt() }
        }
    }
    percent?.let { Digits("$it%") }
}

@Composable
private fun Digits(value: String, style: TextStyle = MaterialTheme.typography.labelMedium) {
    Text(value, style = style.copy(fontFeatureSettings = "tnum"), maxLines = 1)
}

@Composable
private fun RsvpIcon(icon: ImageVector, label: Int, action: () -> Unit) {
    IconButton(action, Modifier.size(48.dp)) {
        Icon(icon, stringResource(label), Modifier.size(24.dp))
    }
}

@Composable
private fun RsvpDock(session: RsvpSession, compact: Boolean = false) {
    val playing = session.isPlaying
    val expanded = session.settings.detached || !playing || session.settings.keepControlsVisible
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (compact) RsvpTransport(session)
        RsvpSpeed(session, playing, expanded)
        if (!expanded) {
            LinearProgressIndicator(
                progress = { session.chapterFraction() },
                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp).height(3.dp),
                color = LocalContentColor.current,
                trackColor = LocalContentColor.current.copy(alpha = 0.12f)
            )
            Text(
                stringResource(R.string.rsvp_tap_to_pause),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.alpha(0.72f)
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RsvpIcon(Icons.Default.Remove, R.string.rsvp_decrease_speed) { session.adjustWpm(-25) }
                WpmSlider(session.rampState.displayWpm(), R.string.rsvp_speed_wpm, Modifier.weight(1f)) {
                    session.setWpm(it)
                }
                RsvpIcon(Icons.Default.Add, R.string.rsvp_increase_speed) { session.adjustWpm(25) }
            }
            RsvpScrubber(session)
            if (!compact) RsvpTransport(session)
        }
    }
}

@Composable
private fun RsvpTransport(session: RsvpSession) {
    val playing = session.isPlaying
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RsvpIcon(Icons.Default.SkipPrevious, R.string.rsvp_prev_chapter) { session.jumpSection(forward = false) }
        RsvpIcon(SharedReaderIcons.FastRewind, R.string.rsvp_prev_sentence) { session.jumpSentence(false) }
        FilledIconButton(onClick = { session.togglePlayPause() }, modifier = Modifier.size(56.dp)) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                stringResource(if (playing) R.string.rsvp_pause else R.string.rsvp_play),
                Modifier.size(24.dp)
            )
        }
        RsvpIcon(SharedReaderIcons.FastForward, R.string.rsvp_next_sentence) { session.jumpSentence(true) }
        RsvpIcon(Icons.Default.SkipNext, R.string.rsvp_next_chapter) { session.jumpSection(forward = true) }
    }
}

@Composable
private fun RsvpSpeed(session: RsvpSession, playing: Boolean, expanded: Boolean) {
    val ramp = session.rampState
    val increasing = ramp.enabled && ramp.targetWpm > ramp.startWpm
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Digits(
            stringResource(R.string.rsvp_wpm_value, ramp.displayWpm()),
            if (playing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
        )
        if (increasing) {
            Box(
                Modifier.background(LocalContentColor.current.copy(alpha = 0.09f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Digits(stringResource(R.string.rsvp_ramp_badge, ramp.targetWpm))
            }
            if (expanded) {
                TextButton(onClick = { session.resetRamp() }) {
                    Text(stringResource(R.string.rsvp_ramp_reset), color = LocalContentColor.current)
                }
            }
        }
    }
    if (increasing) {
        LinearProgressIndicator(
            progress = { session.rampState.rampProgress() },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp)
        )
    }
}

private fun RsvpSession.chapterFraction(): Float =
    (currentWordIndex.toFloat() / (currentSpineWordCount - 1).coerceAtLeast(1)).coerceIn(0f, 1f)

@Composable
private fun RsvpScrubber(session: RsvpSession) {
    val count = session.currentSpineWordCount.coerceAtLeast(0)
    val position = (session.currentWordIndex + 1).coerceIn(0, count)
    val progress = stringResource(R.string.rsvp_word_progress, position, count)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Slider(
            value = session.chapterFraction(),
            onValueChange = { session.seekInCurrentSpine(it) },
            enabled = count > 1,
            modifier = Modifier.weight(1f).semantics { contentDescription = progress }
        )
        Digits(progress)
    }
}

@Composable
private fun WpmSlider(wpm: Int, label: Int, modifier: Modifier = Modifier, change: (Int) -> Unit) {
    val description = stringResource(label)
    val min = RsvpSettings.MIN_WPM
    val max = RsvpSettings.MAX_WPM
    Slider(
        value = wpm.toFloat(),
        onValueChange = { change((it / 25f).roundToInt() * 25) },
        valueRange = min.toFloat()..max.toFloat(),
        steps = (max - min) / 25 - 1,
        modifier = modifier.semantics { contentDescription = description }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RsvpSettingsSheet(session: RsvpSession, accent: Color, dismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.rsvp_settings_title), Modifier.padding(horizontal = 22.dp),
                style = MaterialTheme.typography.headlineSmall)
            RsvpOptions(session.settings, accent, session::setWpm, session::updateSettings)
        }
    }
}

@Composable
internal fun RsvpSettingsPage() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var settings by remember(context) { mutableStateOf(loadRsvpSettings(context)) }
    fun save(next: RsvpSettings) {
        settings = next.normalized()
        saveRsvpSettings(context, settings)
    }
    val accent = if (MaterialTheme.colorScheme.surface.luminance() < 0.4f) Color(0xFFEF5350) else Color(0xFFD32F2F)
    RsvpOptions(settings, accent, { save(settings.copy(wpm = it)) }) { save(it(settings)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RsvpOptions(
    settings: RsvpSettings,
    accent: Color,
    setWpm: (Int) -> Unit,
    updateSettings: ((RsvpSettings) -> RsvpSettings) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SettingSwitch(R.string.rsvp_detach, R.string.rsvp_detach_desc, settings.detached) { enabled ->
            updateSettings { it.copy(detached = enabled) }
        }
        if (settings.detached) {
            SettingLabel(R.string.rsvp_page_dim, "${(settings.pageDim * 100).roundToInt()}%")
            val label = stringResource(R.string.rsvp_page_dim)
            Slider(settings.pageDim, { dim -> updateSettings { it.copy(pageDim = dim) } },
                steps = 19, modifier = Modifier.semantics { contentDescription = label })
        }
        Text(stringResource(R.string.rsvp_display_style), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RsvpDisplayStyle.entries.forEach { mode ->
                StyleCard(mode, settings, accent, Modifier.weight(1f)) { updateSettings { it.copy(displayStyle = mode) } }
            }
        }
        SettingLabel(R.string.rsvp_speed_wpm, stringResource(R.string.rsvp_wpm_value, settings.wpm))
        WpmSlider(settings.wpm, R.string.rsvp_speed_wpm) { setWpm(it) }
        HorizontalDivider()
        SettingSwitch(R.string.rsvp_ramp_title, R.string.rsvp_ramp_desc, settings.rampEnabled) { enabled ->
            updateSettings { it.copy(rampEnabled = enabled) }
        }
        if (settings.rampEnabled) RampSettings(settings, updateSettings)
        HorizontalDivider()
        Text(stringResource(R.string.rsvp_font_style), style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RsvpFontMode.entries.forEach { font ->
                val name = when (font) {
                    RsvpFontMode.MONOSPACE -> R.string.rsvp_font_mono
                    RsvpFontMode.READER_SANS -> R.string.rsvp_font_sans
                    RsvpFontMode.READER_SERIF -> R.string.rsvp_font_serif
                }
                FilterChip(
                    selected = settings.fontMode == font,
                    onClick = { updateSettings { it.copy(fontMode = font) } },
                    label = { Text(stringResource(name), fontFamily = font.family) }
                )
            }
        }
        SettingLabel(R.string.rsvp_font_size, "${settings.fontSizeSp.roundToInt()} sp")
        val fontLabel = stringResource(R.string.rsvp_font_size)
        Slider(
            value = settings.fontSizeSp,
            onValueChange = { size -> updateSettings { it.copy(fontSizeSp = size.roundToInt().toFloat()) } },
            valueRange = RsvpSettings.MIN_FONT_SIZE_SP..RsvpSettings.MAX_FONT_SIZE_SP,
            modifier = Modifier.semantics { contentDescription = fontLabel }
        )
        SettingSwitch(
            R.string.rsvp_smart_pause, R.string.rsvp_smart_pause_desc, settings.smartPunctuationPause
        ) { enabled -> updateSettings { it.copy(smartPunctuationPause = enabled) } }
        SettingSwitch(
            R.string.rsvp_dark_focus, R.string.rsvp_dark_focus_desc, settings.darkFocusBackdrop
        ) { enabled -> updateSettings { it.copy(darkFocusBackdrop = enabled) } }
        if (!settings.detached) SettingSwitch(
            R.string.rsvp_keep_controls_visible, R.string.rsvp_keep_controls_visible_desc, settings.keepControlsVisible
        ) { enabled -> updateSettings { it.copy(keepControlsVisible = enabled) } }
    }
}

@Composable
private fun StyleCard(
    mode: RsvpDisplayStyle,
    settings: RsvpSettings,
    accent: Color,
    modifier: Modifier,
    select: () -> Unit
) {
    val locked = mode == RsvpDisplayStyle.LETTER_LOCK
    val selected = mode == settings.displayStyle
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = select,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) colors.secondaryContainer else colors.surfaceVariant,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
        border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, colors.primary) else null
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val rail = LocalContentColor.current.copy(alpha = 0.25f)
            val contentColor = LocalContentColor.current
            val measurer = rememberTextMeasurer(cacheSize = 1)
            val previewStyle = TextStyle(color = contentColor, fontFamily = settings.fontMode.family, fontSize = 21.sp)
            val sample = remember(locked, accent) {
                buildAnnotatedString {
                    append("Fo")
                    if (locked) withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) {
                        append("c")
                    } else append("c")
                    append("us")
                }
            }
            Canvas(Modifier.fillMaxWidth().height(52.dp)) {
                if (locked) {
                    val tick = 7.dp.toPx()
                    drawLine(rail, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                    drawLine(rail, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    drawLine(rail, Offset(center.x, 0f), Offset(center.x, tick), 1.dp.toPx())
                    drawLine(rail, Offset(center.x, size.height), Offset(center.x, size.height - tick), 1.dp.toPx())
                }
                val layout = measurer.measure(sample, previewStyle, softWrap = false, maxLines = 1)
                val pivot = if (locked) {
                    layout.getBoundingBox(2).center.x.takeIf { it.isFinite() } ?: (layout.size.width / 2f)
                } else layout.size.width / 2f
                drawText(layout, topLeft = Offset(center.x - pivot, center.y - layout.size.height / 2f))
            }
            Text(stringResource(mode.label), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(
                    if (locked) R.string.rsvp_display_letter_lock_desc else R.string.rsvp_display_normal_desc
                ),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun RampSettings(settings: RsvpSettings, updateSettings: ((RsvpSettings) -> RsvpSettings) -> Unit) {
    SettingLabel(
        R.string.rsvp_ramp_target_wpm,
        stringResource(R.string.rsvp_wpm_value, settings.rampTargetWpm)
    )
    WpmSlider(settings.rampTargetWpm, R.string.rsvp_ramp_target_wpm) { value ->
        updateSettings { it.copy(rampTargetWpm = value) }
    }
    val seconds = settings.rampDurationSeconds
    val duration = if (seconds < 60) "${seconds}s" else {
        "${seconds / 60}m ${(seconds % 60).toString().padStart(2, '0')}s"
    }
    SettingLabel(R.string.rsvp_ramp_duration, duration)
    val durationLabel = stringResource(R.string.rsvp_ramp_duration)
    val min = RsvpSettings.MIN_RAMP_DURATION_SEC
    val max = RsvpSettings.MAX_RAMP_DURATION_SEC
    Slider(
        value = seconds.toFloat(),
        onValueChange = { value ->
            updateSettings { it.copy(rampDurationSeconds = (value / 15f).roundToInt() * 15) }
        },
        steps = (max - min) / 15 - 1,
        valueRange = min.toFloat()..max.toFloat(),
        modifier = Modifier.semantics { contentDescription = durationLabel }
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Digits(stringResource(R.string.rsvp_ramp_rate_hint, io.github.fpqc.doxa.shared.reader.RsvpRampState.fromSettings(settings).wpmPerMinuteRate()))
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun SettingLabel(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Digits(value, MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SettingSwitch(title: Int, description: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = change)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
