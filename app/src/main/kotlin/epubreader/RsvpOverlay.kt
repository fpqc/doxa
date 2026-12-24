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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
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
import io.github.fpqc.doxa.shared.ui.ReaderMinimalSlider
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.tts.ReaderTtsOverlaySize
import androidx.compose.ui.res.painterResource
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
    onPageStep: (Int) -> Unit,
    flow: RsvpPages? = null,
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
    var size by remember(session) { mutableStateOf(ReaderTtsOverlaySize.LARGE) }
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
    BackHandler(!sheet && !session.isClosing, onClose)
    BoxWithConstraints(
        Modifier.fillMaxSize().zIndex(100f).padding(bottom = sliderInset)
            .background(Color.Black.copy(alpha = session.settings.pageDim)).statusBarsPadding()
    ) {
        // Keep fixation at the same screen coordinate when the controls change size.
        val dockLimit = minOf(196.dp, maxHeight * 0.42f)
        val band = minOf((session.settings.fontSizeSp * 1.6f + 54).dp, maxHeight * 0.26f)
        Box(Modifier.fillMaxSize().padding(bottom = dockLimit),
            contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().height(band)
                .onGloballyPositioned { flow?.bandBottom = it.boundsInWindow().bottom }
                .background(bg.copy(alpha = 0.8f)),
                contentAlignment = Alignment.Center) { stage() }
        }
        val shown = if (ready) size else ReaderTtsOverlaySize.LARGE
        val micro = shown == ReaderTtsOverlaySize.SMALL
        Surface(
            Modifier.align(if (micro) Alignment.BottomEnd else Alignment.BottomCenter)
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .widthIn(max = 560.dp).heightIn(max = dockLimit)
                .onGloballyPositioned { flow?.playerTop = it.boundsInWindow().top }
                .then(if (micro) Modifier else Modifier.fillMaxWidth()),
            shape = RoundedCornerShape(28.dp), color = colors.surfaceContainerHigh, border = border
        ) {
            if (shown == ReaderTtsOverlaySize.LARGE) {
                RsvpDock(session, onPageStep, ready, flow != null, { size = it }, {
                    session.pause()
                    sheet = true
                }, onClose)
            } else {
                CompactRsvpDock(session, shown) { size = it }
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
private fun RsvpDock(
    session: RsvpSession,
    onPageStep: (Int) -> Unit,
    ready: Boolean,
    continuous: Boolean,
    resize: (ReaderTtsOverlaySize) -> Unit,
    settings: () -> Unit,
    close: () -> Unit,
) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 8.dp)) { RsvpSpeed(session) }
            IconButton(settings, Modifier.size(36.dp)) {
                Icon(Icons.Default.Settings, stringResource(R.string.rsvp_settings), Modifier.size(18.dp))
            }
            if (ready) {
                IconButton({ resize(ReaderTtsOverlaySize.MEDIUM) }, Modifier.size(36.dp)) {
                    Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.rsvp_mini), Modifier.size(16.dp))
                }
                IconButton({ resize(ReaderTtsOverlaySize.SMALL) }, Modifier.size(36.dp)) {
                    Icon(Icons.Default.KeyboardArrowRight, stringResource(R.string.rsvp_micro), Modifier.size(16.dp))
                }
            }
            IconButton(close, Modifier.size(40.dp)) {
                Icon(Icons.Default.Close, stringResource(R.string.rsvp_close), Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.error)
            }
        }
        if (ready) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RsvpIcon(Icons.Default.Remove, R.string.rsvp_decrease_speed) { session.adjustWpm(-25) }
                WpmSlider(session.rampState.displayWpm(), R.string.rsvp_speed_wpm, Modifier.weight(1f)) {
                    session.setWpm(it)
                }
                RsvpIcon(Icons.Default.Add, R.string.rsvp_increase_speed) { session.adjustWpm(25) }
            }
            RsvpTransport(session, onPageStep, continuous)
        }
    }
}

@Composable
private fun CompactRsvpDock(
    session: RsvpSession,
    size: ReaderTtsOverlaySize,
    resize: (ReaderTtsOverlaySize) -> Unit,
) {
    val mini = size == ReaderTtsOverlaySize.MEDIUM
    Row(Modifier.heightIn(min = 64.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mini) {
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(session.chapterTitle?.takeIf { it.isNotBlank() } ?: stringResource(R.string.menu_rsvp_speed_read),
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Digits(stringResource(R.string.rsvp_wpm_value, session.rampState.displayWpm()),
                    MaterialTheme.typography.labelSmall)
            }
            IconButton({ session.jumpSection(false) }, Modifier.size(40.dp)) {
                Icon(Icons.Default.SkipPrevious, stringResource(R.string.rsvp_prev_chapter))
            }
        }
        val primary = MaterialTheme.colorScheme.primary
        IconButton(session::togglePlayPause) {
            Box(Modifier.size(if (mini) 44.dp else 36.dp)
                .background(primary.copy(alpha = 0.2f), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(if (session.isPlaying) R.drawable.pause else R.drawable.play),
                    stringResource(if (session.isPlaying) R.string.rsvp_pause else R.string.rsvp_play),
                    Modifier.size(if (mini) 22.dp else 20.dp), tint = primary)
            }
        }
        if (mini) {
            IconButton({ session.jumpSection(true) }, Modifier.size(40.dp)) {
                Icon(Icons.Default.SkipNext, stringResource(R.string.rsvp_next_chapter))
            }
        }
        CompactPlayerSizeButtons(size, resize)
    }
}

@Composable
private fun RsvpTransport(session: RsvpSession, onPageStep: (Int) -> Unit, continuous: Boolean) {
    val playing = session.isPlaying
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        RsvpIcon(Icons.Default.SkipPrevious, R.string.rsvp_prev_chapter) { session.jumpSection(forward = false) }
        RsvpIcon(SharedReaderIcons.FastRewind, if (continuous) R.string.rsvp_prev_screen else R.string.rsvp_prev_page) { onPageStep(-1) }
        FilledIconButton(onClick = { session.togglePlayPause() }, modifier = Modifier.size(56.dp)) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                stringResource(if (playing) R.string.rsvp_pause else R.string.rsvp_play),
                Modifier.size(24.dp)
            )
        }
        RsvpIcon(SharedReaderIcons.FastForward, if (continuous) R.string.rsvp_next_screen else R.string.rsvp_next_page) { onPageStep(1) }
        RsvpIcon(Icons.Default.SkipNext, R.string.rsvp_next_chapter) { session.jumpSection(forward = true) }
    }
}

@Composable
private fun RsvpSpeed(session: RsvpSession) {
    val ramp = session.rampState
    val increasing = ramp.enabled && ramp.targetWpm > ramp.startWpm
    Row(verticalAlignment = Alignment.CenterVertically) {
        Digits(stringResource(R.string.rsvp_wpm_value, ramp.displayWpm()), MaterialTheme.typography.titleMedium)
        if (increasing) {
            TextButton(onClick = session::resetRamp, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(stringResource(R.string.rsvp_ramp_reset))
            }
        }
    }
    if (increasing) {
        Digits(stringResource(R.string.rsvp_ramp_badge, ramp.targetWpm))
        LinearProgressIndicator(progress = { session.rampState.rampProgress() },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp))
    }
}

@Composable
private fun WpmSlider(wpm: Int, label: Int, modifier: Modifier = Modifier, change: (Int) -> Unit) {
    val description = stringResource(label)
    val min = RsvpSettings.MIN_WPM
    val max = RsvpSettings.MAX_WPM
    ReaderMinimalSlider(
        value = wpm.toFloat(),
        onValueChange = { change((it / 25f).roundToInt() * 25) },
        valueRange = min.toFloat()..max.toFloat(),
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
        SettingLabel(R.string.rsvp_page_dim, "${(settings.pageDim * 100).roundToInt()}%")
        val label = stringResource(R.string.rsvp_page_dim)
        ReaderMinimalSlider(settings.pageDim, { dim -> updateSettings { it.copy(pageDim = dim) } },
            valueRange = 0f..1f, modifier = Modifier.semantics { contentDescription = label })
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
        ReaderMinimalSlider(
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
    ReaderMinimalSlider(
        value = seconds.toFloat(),
        onValueChange = { value ->
            updateSettings { it.copy(rampDurationSeconds = (value / 15f).roundToInt() * 15) }
        },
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
