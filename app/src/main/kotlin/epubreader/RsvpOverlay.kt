package io.github.fpqc.doxa.epubreader

import android.icu.text.BreakIterator
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.fpqc.doxa.R
import io.github.fpqc.doxa.paginatedreader.Locator
import io.github.fpqc.doxa.shared.reader.RsvpDisplayStyle
import io.github.fpqc.doxa.shared.reader.RsvpFontMode
import io.github.fpqc.doxa.shared.reader.RsvpSettings
import io.github.fpqc.doxa.shared.ui.SharedReaderIcons
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun RsvpOverlay(
    session: RsvpSession,
    readerBackground: Color,
    readerText: Color,
    isDarkTheme: Boolean,
    reduceMotion: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onPausePosition: (Locator) -> Unit = {},
    canStartReadAloud: Boolean = false,
    onContinueWithReadAloud: () -> Unit = {},
    isRightToLeftPagination: Boolean = false,
    onFlipPageWhenPaused: (Int) -> Unit = {},
    hitTestBackgroundWord: (Offset) -> Locator? = { null },
) {
    var sheet by remember(session) { mutableStateOf(false) }
    val overlayFocus = remember { FocusRequester() }
    LaunchedEffect(session) { runCatching { overlayFocus.requestFocus() } }
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnPausePosition by rememberUpdatedState(onPausePosition)
    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                session.onHostBackgrounded()
                session.currentPositionSnapshot()?.let(currentOnPausePosition)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = session.isOpen) {
        if (sheet) sheet = false else if (!session.isClosing) onClose()
    }

    val focus = session.settings.darkFocusBackdrop
    val dark = focus || isDarkTheme
    val bg = if (focus) Color(0xFF141414) else readerBackground
    val fg = if (focus) Color(0xFFE6E6E6) else readerText
    val red = if (dark) Color(0xFFEF5350) else Color(0xFFD32F2F)
    val transparency = session.settings.backgroundTransparency.coerceIn(0f, 1f)
    val scrimAlpha = 1f - transparency
    val guide = fg.copy(alpha = if (transparency > 0f) 0.42f else if (dark) 0.24f else 0.18f)
    val dock = fg.copy(alpha = if (dark) 0.08f else 0.05f).compositeOver(bg)
    val dockColor = dock.copy(alpha = if (transparency > 0f) 0.90f else 1f)
    val ready = !session.isLoading && !session.isEmptyBook && !session.isLoadFailed &&
        !session.isAtBookEnd && session.currentWord != null

    Surface(
        modifier.fillMaxSize().focusRequester(overlayFocus).focusable().onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || sheet || session.isClosing) return@onPreviewKeyEvent false
            when (event.key) {
                Key.Spacebar -> if (ready) {
                    session.togglePlayPause()
                    true
                } else false
                Key.PageDown -> if (!session.isPlaying && ready) {
                    onFlipPageWhenPaused(1)
                    true
                } else false
                Key.PageUp -> if (!session.isPlaying && ready) {
                    onFlipPageWhenPaused(-1)
                    true
                } else false
                Key.DirectionRight -> if (!session.isPlaying && ready) {
                    onFlipPageWhenPaused(if (isRightToLeftPagination) -1 else 1)
                    true
                } else false
                Key.DirectionLeft -> if (!session.isPlaying && ready) {
                    onFlipPageWhenPaused(if (isRightToLeftPagination) 1 else -1)
                    true
                } else false
                else -> false
            }
        },
        color = bg.copy(alpha = scrimAlpha),
        contentColor = fg
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val haptics = LocalHapticFeedback.current
            val safeInsets = WindowInsets.safeDrawing
            val topSafePx = safeInsets.getTop(density).toFloat()
            val bottomSafePx = safeInsets.getBottom(density).toFloat()
            val containerHeightPx = with(density) { maxHeight.toPx() }
            val dockLimit = maxHeight * 0.46f
            val dockGapPx = with(density) { 16.dp.toPx() }
            var headerHeightPx by remember { mutableIntStateOf(0) }
            var dockHeightPx by remember { mutableIntStateOf(0) }
            val minHeaderY = topSafePx
            val maxHeaderY = (containerHeightPx - bottomSafePx - dockHeightPx - headerHeightPx - dockGapPx)
                .coerceAtLeast(minHeaderY)
            val travelPx = (maxHeaderY - minHeaderY).coerceAtLeast(0f)
            var isDraggingHeader by remember(session) { mutableStateOf(false) }
            var headerOffsetPx by remember(session) {
                mutableFloatStateOf(minHeaderY + session.settings.headerVerticalFraction * travelPx)
            }
            val effectiveHeaderY = if (isDraggingHeader) {
                headerOffsetPx.coerceIn(minHeaderY, maxHeaderY)
            } else {
                minHeaderY + session.settings.headerVerticalFraction.coerceIn(0f, 1f) * travelPx
            }
            val latestSession by rememberUpdatedState(session)
            val latestHaptics by rememberUpdatedState(haptics)
            val latestMinY by rememberUpdatedState(minHeaderY)
            val latestMaxY by rememberUpdatedState(maxHeaderY)
            val latestEffectiveHeaderY by rememberUpdatedState(effectiveHeaderY)
            val headerBg = if (transparency > 0f || isDraggingHeader) {
                bg.copy(alpha = maxOf(0.78f, scrimAlpha))
            } else Color.Transparent

            // Layer 1: full-screen stage so top-of-screen words above the header stay tappable.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    session.isLoading -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = fg)
                        Text(stringResource(R.string.rsvp_loading), Modifier.padding(12.dp))
                    }
                    session.isEmptyBook -> RsvpMessage(
                        R.string.rsvp_empty_book, R.string.rsvp_close, onClose
                    )
                    session.isLoadFailed -> RsvpMessage(
                        R.string.rsvp_load_failed, R.string.rsvp_retry
                    ) { session.retryOpen() }
                    session.isAtBookEnd -> RsvpMessage(
                        R.string.rsvp_book_finished, R.string.rsvp_restart_chapter
                    ) { session.seekInCurrentSpine(0f) }
                    else -> RsvpWordStage(
                        session, fg, red, guide, bg, transparency, isRightToLeftPagination,
                        onFlipPageWhenPaused, hitTestBackgroundWord
                    )
                }
            }

            // Layer 2: press-and-hold anywhere on the header bar to reposition vertically.
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset { IntOffset(0, effectiveHeaderY.roundToInt()) }
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .fillMaxWidth()
                    .onSizeChanged { headerHeightPx = it.height }
                    .pointerInput(Unit) {
                        detectTapGestures {}
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val releasedOrMoved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id }
                                        ?: return@withTimeoutOrNull true
                                    if (!change.pressed) return@withTimeoutOrNull true
                                    if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                        return@withTimeoutOrNull true
                                    }
                                }
                                @Suppress("UNREACHABLE_CODE") true
                            }
                            if (releasedOrMoved == true) return@awaitEachGesture
                            isDraggingHeader = true
                            var currentY = latestEffectiveHeaderY
                            headerOffsetPx = currentY
                            latestHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            try {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    change.consume()
                                    if (!change.pressed) break
                                    currentY = (currentY + change.positionChange().y).coerceIn(latestMinY, latestMaxY)
                                    headerOffsetPx = currentY
                                }
                            } finally {
                                if (isDraggingHeader) {
                                    isDraggingHeader = false
                                    val span = (latestMaxY - latestMinY).coerceAtLeast(1f)
                                    val fraction = if (latestMaxY > latestMinY) {
                                        ((headerOffsetPx - latestMinY) / span).coerceIn(0f, 1f)
                                    } else 0f
                                    latestSession.updateSettings { it.copy(headerVerticalFraction = fraction) }
                                }
                            }
                        }
                    },
                shape = if (transparency > 0f || isDraggingHeader) RoundedCornerShape(16.dp) else RoundedCornerShape(0.dp),
                color = headerBg,
                contentColor = fg,
                border = if (isDraggingHeader) BorderStroke(1.5.dp, red.copy(alpha = 0.85f)) else null
            ) {
                RsvpHeader(
                    session, reduceMotion,
                    showReadAloud = canStartReadAloud && ready,
                    onContinueWithReadAloud = onContinueWithReadAloud,
                    headerBg = Color.Transparent,
                    onClose = { if (!session.isClosing) onClose() }
                ) {
                    if (!session.isClosing) {
                        session.pause()
                        sheet = true
                    }
                }
            }

            // Layer 3: floating bottom dock (absorbs taps on its padding so they don't seek behind it).
            if (ready) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .heightIn(max = dockLimit)
                        .onSizeChanged { dockHeightPx = it.height }
                        .pointerInput(Unit) { detectTapGestures {} },
                    shape = RoundedCornerShape(28.dp),
                    color = dockColor,
                    contentColor = fg
                ) {
                    RsvpDock(session)
                }
            }
        }
    }
    if (sheet) RsvpSettingsSheet(session, red) { sheet = false }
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
    red: Color,
    guide: Color,
    bg: Color,
    transparency: Float,
    isRightToLeftPagination: Boolean,
    onFlipPageWhenPaused: (Int) -> Unit,
    hitTestBackgroundWord: (Offset) -> Locator?,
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
    val latestSession by rememberUpdatedState(session)
    val latestRtl by rememberUpdatedState(isRightToLeftPagination)
    val latestOnFlipPage by rememberUpdatedState(onFlipPageWhenPaused)
    val latestTransparency by rememberUpdatedState(transparency)
    val latestHitTestBackgroundWord by rememberUpdatedState(hitTestBackgroundWord)
    var stageCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var bandHalfHeightPx by remember { mutableFloatStateOf(0f) }
    Canvas(
        Modifier.fillMaxSize()
            .onGloballyPositioned { stageCoordinates = it }
            .semantics {
                role = Role.Button
                onClick(label = label) {
                    if (!latestSession.isClosing) latestSession.togglePlayPause()
                    true
                }
            }
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                val flipThresholdPx = 48.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalX = 0f
                    var totalY = 0f
                    var draggingHorizontal = false
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (change.isConsumed && !draggingHorizontal) {
                            cancelled = true
                            break
                        }
                        val delta = change.positionChange()
                        totalX += delta.x
                        totalY += delta.y
                        if (!latestSession.isPlaying && !latestSession.isClosing) {
                            if (!draggingHorizontal && abs(totalX) > slop && abs(totalX) > abs(totalY) * 1.2f) {
                                draggingHorizontal = true
                            }
                            if (draggingHorizontal) change.consume()
                        } else if (abs(totalX) > slop || abs(totalY) > slop) {
                            cancelled = true
                        }
                    }
                    if (draggingHorizontal) {
                        if (!cancelled && abs(totalX) >= flipThresholdPx && !latestSession.isPlaying && !latestSession.isClosing) {
                            val rawDelta = if (totalX < 0f) 1 else -1
                            latestOnFlipPage(if (latestRtl) -rawDelta else rawDelta)
                        }
                    } else if (!cancelled && !latestSession.isClosing) {
                        val coords = stageCoordinates?.takeIf { it.isAttached }
                        val stageCenterY = (coords?.size?.height ?: 0) / 2f
                        val outsideBand = bandHalfHeightPx > 0f && abs(down.position.y - stageCenterY) > bandHalfHeightPx
                        if (latestTransparency > 0f && outsideBand && coords != null) {
                            val hit = latestHitTestBackgroundWord(coords.localToWindow(down.position))
                            if (hit != null) {
                                latestSession.seekToAnchor(hit, hit.chapterIndex, continuePlaying = latestSession.isPlaying)
                            } else {
                                latestSession.togglePlayPause()
                            }
                        } else {
                            latestSession.togglePlayPause()
                        }
                    }
                }
            }
    ) {
        val halfBand = minOf(size.height / 2f - 1.dp.toPx(), style.fontSize.toPx() * 0.8f + 26.dp.toPx())
        bandHalfHeightPx = halfBand
        if (halfBand <= 0f) return@Canvas
        if (transparency > 0f) {
            val bandAlpha = (0.84f * (1f - transparency * 0.55f)).coerceIn(0.32f, 0.88f)
            if (locked) {
                drawRect(
                    bg.copy(alpha = bandAlpha),
                    topLeft = Offset(0f, center.y - halfBand),
                    size = Size(size.width, 2f * halfBand)
                )
            } else {
                drawRoundRect(
                    bg.copy(alpha = bandAlpha),
                    topLeft = Offset(12.dp.toPx(), center.y - halfBand),
                    size = Size((size.width - 24.dp.toPx()).coerceAtLeast(1f), 2f * halfBand),
                    cornerRadius = CornerRadius(24.dp.toPx())
                )
            }
        }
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
            if (locked) drawCircle(red, 5.dp.toPx(), center)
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
            withStyle(SpanStyle(color = red, fontWeight = FontWeight.SemiBold)) {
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
private fun RsvpHeader(
    session: RsvpSession,
    reduceMotion: Boolean,
    headerBg: Color,
    showReadAloud: Boolean,
    onContinueWithReadAloud: () -> Unit,
    onClose: () -> Unit,
    settings: () -> Unit,
) {
    val opacity by animateFloatAsState(
        if (session.isPlaying && !session.settings.keepControlsVisible) 0.55f else 1f,
        animationSpec = tween(if (reduceMotion) 0 else 180),
        label = "RSVP controls"
    )
    Row(
        Modifier.fillMaxWidth().background(headerBg).alpha(opacity).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RsvpIcon(Icons.Default.Close, R.string.rsvp_close, onClose)
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                session.chapterTitle.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall
            )
            RsvpBookProgress(session)
        }
        val mode = session.settings.displayStyle
        Surface(
            onClick = {
                session.setDisplayStyle(
                    if (mode == RsvpDisplayStyle.LETTER_LOCK) RsvpDisplayStyle.NORMAL
                    else RsvpDisplayStyle.LETTER_LOCK
                )
            },
            shape = RoundedCornerShape(50),
            color = LocalContentColor.current.copy(alpha = 0.1f),
            contentColor = LocalContentColor.current
        ) {
            Text(
                stringResource(mode.label), Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                style = MaterialTheme.typography.labelLarge
            )
        }
        if (showReadAloud) RsvpIcon(SharedReaderIcons.TextToSpeech, R.string.rsvp_continue_read_aloud) {
            if (!session.isClosing) onContinueWithReadAloud()
        }
        RsvpIcon(Icons.Default.Settings, R.string.rsvp_settings, settings)
    }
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
private fun RsvpDock(session: RsvpSession) {
    val playing = session.isPlaying
    val expanded = !playing || session.settings.keepControlsVisible
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                RsvpIcon(Icons.Default.SkipPrevious, R.string.rsvp_prev_chapter) { session.jumpSpine(-1) }
                RsvpIcon(SharedReaderIcons.FastRewind, R.string.rsvp_prev_sentence) { session.jumpSentence(false) }
                FilledIconButton(onClick = { session.togglePlayPause() }, modifier = Modifier.size(56.dp)) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        stringResource(if (playing) R.string.rsvp_pause else R.string.rsvp_play),
                        Modifier.size(24.dp)
                    )
                }
                RsvpIcon(SharedReaderIcons.FastForward, R.string.rsvp_next_sentence) { session.jumpSentence(true) }
                RsvpIcon(Icons.Default.SkipNext, R.string.rsvp_next_chapter) { session.jumpSpine(1) }
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RsvpSettingsSheet(session: RsvpSession, red: Color, dismiss: () -> Unit) {
    val settings = session.settings
    ModalBottomSheet(
        onDismissRequest = dismiss,
        scrimColor = Color.Black.copy(alpha = if (settings.backgroundTransparency > 0f) 0.16f else 0.32f),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.rsvp_settings_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.rsvp_display_style), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RsvpDisplayStyle.entries.forEach { mode ->
                    StyleCard(mode, settings, red, Modifier.weight(1f)) { session.setDisplayStyle(mode) }
                }
            }
            SettingLabel(R.string.rsvp_speed_wpm, stringResource(R.string.rsvp_wpm_value, settings.wpm))
            WpmSlider(settings.wpm, R.string.rsvp_speed_wpm) { session.setWpm(it) }
            HorizontalDivider()
            SettingSwitch(R.string.rsvp_ramp_title, R.string.rsvp_ramp_desc, settings.rampEnabled) { enabled ->
                session.updateSettings { it.copy(rampEnabled = enabled) }
            }
            if (settings.rampEnabled) RampSettings(session)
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
                        onClick = { session.updateSettings { it.copy(fontMode = font) } },
                        label = { Text(stringResource(name), fontFamily = font.family) }
                    )
                }
            }
            SettingLabel(R.string.rsvp_font_size, "${settings.fontSizeSp.roundToInt()} sp")
            val fontLabel = stringResource(R.string.rsvp_font_size)
            Slider(
                value = settings.fontSizeSp,
                onValueChange = { size -> session.updateSettings { it.copy(fontSizeSp = size.roundToInt().toFloat()) } },
                valueRange = RsvpSettings.MIN_FONT_SIZE_SP..RsvpSettings.MAX_FONT_SIZE_SP,
                modifier = Modifier.semantics { contentDescription = fontLabel }
            )
            SettingSwitch(
                R.string.rsvp_smart_pause, R.string.rsvp_smart_pause_desc, settings.smartPunctuationPause
            ) { enabled -> session.updateSettings { it.copy(smartPunctuationPause = enabled) } }
            SettingSwitch(
                R.string.rsvp_dark_focus, R.string.rsvp_dark_focus_desc, settings.darkFocusBackdrop
            ) { enabled -> session.updateSettings { it.copy(darkFocusBackdrop = enabled) } }
            val transparencyPercent = (settings.backgroundTransparency * 100f).roundToInt()
            val transparencyLabel = stringResource(R.string.rsvp_background_transparency)
            SettingLabel(R.string.rsvp_background_transparency, "$transparencyPercent%")
            Text(
                stringResource(R.string.rsvp_background_transparency_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = settings.backgroundTransparency,
                onValueChange = { value ->
                    val snapped = (value * 20f).roundToInt() / 20f
                    session.updateSettings { it.copy(backgroundTransparency = snapped) }
                },
                valueRange = RsvpSettings.MIN_BACKGROUND_TRANSPARENCY..RsvpSettings.MAX_BACKGROUND_TRANSPARENCY,
                steps = 19,
                modifier = Modifier.semantics { contentDescription = transparencyLabel }
            )
            SettingSwitch(
                R.string.rsvp_track_word_background, R.string.rsvp_track_word_background_desc,
                settings.trackWordInBackground
            ) { enabled -> session.updateSettings { it.copy(trackWordInBackground = enabled) } }
            SettingSwitch(
                R.string.rsvp_keep_controls_visible, R.string.rsvp_keep_controls_visible_desc, settings.keepControlsVisible
            ) { enabled -> session.updateSettings { it.copy(keepControlsVisible = enabled) } }
        }
    }
}

@Composable
private fun StyleCard(
    mode: RsvpDisplayStyle,
    settings: RsvpSettings,
    red: Color,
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
            val sample = remember(locked, red) {
                buildAnnotatedString {
                    append("Fo")
                    if (locked) withStyle(SpanStyle(color = red, fontWeight = FontWeight.SemiBold)) {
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
private fun RampSettings(session: RsvpSession) {
    val settings = session.settings
    SettingLabel(
        R.string.rsvp_ramp_target_wpm,
        stringResource(R.string.rsvp_wpm_value, settings.rampTargetWpm)
    )
    WpmSlider(settings.rampTargetWpm, R.string.rsvp_ramp_target_wpm) { value ->
        session.updateSettings { it.copy(rampTargetWpm = value) }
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
            session.updateSettings { it.copy(rampDurationSeconds = (value / 15f).roundToInt() * 15) }
        },
        steps = (max - min) / 15 - 1,
        valueRange = min.toFloat()..max.toFloat(),
        modifier = Modifier.semantics { contentDescription = durationLabel }
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Digits(stringResource(R.string.rsvp_ramp_rate_hint, session.rampState.wpmPerMinuteRate()))
        Spacer(Modifier.weight(1f))
        TextButton(onClick = { session.resetRamp() }) { Text(stringResource(R.string.rsvp_ramp_reset)) }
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
