package io.github.fpqc.doxa.shared.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.fpqc.doxa.shared.pdf.PdfInkTool
import io.github.fpqc.doxa.shared.pdf.PdfToolConfig
import io.github.fpqc.doxa.shared.pdf.SharedPdfAnnotationDefaults
import io.github.fpqc.doxa.shared.pdf.sharedPdfStrokeWidthRange
import kotlin.math.roundToInt

internal enum class SharedPdfAnnotationSettingsPanel {
    PEN,
    HIGHLIGHTER,
    ERASER
}

@Composable
internal fun SharedPdfAnnotationToolSettingsPanel(
    panel: SharedPdfAnnotationSettingsPanel,
    tools: List<PdfInkTool>,
    selectedTool: PdfInkTool,
    selectedColor: Int,
    strokeWidth: Float,
    toolConfigs: Map<PdfInkTool, PdfToolConfig>,
    penPalette: List<Int>,
    highlighterPalette: List<Int>,
    onToolSelected: (PdfInkTool) -> Unit,
    onColorSelected: (Int) -> Unit,
    onStrokeWidthChange: (Float) -> Unit,
    onPaletteChange: (List<Int>) -> Unit,
    isHighlighterSnapEnabled: Boolean,
    onHighlighterSnapChange: (Boolean) -> Unit,
    // Android parity (ToolSettingsPopup maxPopupHeight): caps the popup so it
    // scrolls instead of overflowing on small screens. Null keeps the
    // unconstrained desktop behavior.
    maxHeight: Dp? = null,
) {
    val isEraser = panel == SharedPdfAnnotationSettingsPanel.ERASER
    val isHighlighter = panel == SharedPdfAnnotationSettingsPanel.HIGHLIGHTER
    val effectiveTool = if (isEraser) PdfInkTool.ERASER else selectedTool
    val strokeRange = effectiveTool.sharedPdfStrokeWidthRange()
    val sliderValue = strokeWidth.coerceIn(strokeRange.start, strokeRange.endInclusive)
    val activeColor = if (isEraser) Color.White else Color(selectedColor)

    Surface(
        color = Color(0xFF1E1E1E),
        contentColor = Color.White,
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 0.dp,
        shadowElevation = 12.dp,
        modifier = Modifier
            .width(360.dp)
            .then(if (maxHeight != null) Modifier.heightIn(max = maxHeight) else Modifier)
            .padding(12.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (isEraser) {
                EraserPreview(sliderValue)
            } else {
                InkToolChoices(
                    tools, selectedTool, selectedColor, toolConfigs, sliderValue,
                    isHighlighterSnapEnabled, onToolSelected,
                )
            }

            Spacer(Modifier.height(16.dp))

            if (isHighlighter) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = readerString("label_straight_line", "Straight line"),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Switch(
                        checked = isHighlighterSnapEnabled,
                        onCheckedChange = onHighlighterSnapChange,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = activeColor.copy(alpha = 1f),
                            uncheckedThumbColor = Color.Gray,
                            uncheckedTrackColor = Color(0xFF424242)
                        ),
                        modifier = Modifier.scale(0.8f)
                    )
                }
                Spacer(Modifier.height(16.dp))
            }

            SharedPdfStyledPropertySlider(
                value = sliderValue,
                onValueChange = onStrokeWidthChange,
                valueRange = strokeRange,
                isOpacity = false,
                trackColor = Color(0xFF424242),
                thumbColor = Color(0xFF757575),
                activeColor = activeColor
            )

            if (isHighlighter) {
                Spacer(Modifier.height(16.dp))
                val alpha = Color(selectedColor).alpha.coerceIn(0.1f, 1f)
                SharedPdfStyledPropertySlider(
                    value = alpha,
                    onValueChange = { nextAlpha ->
                        onColorSelected(selectedColor.withSharedPdfAnnotationAlpha(nextAlpha))
                    },
                    valueRange = 0.1f..1f,
                    isOpacity = true,
                    trackColor = activeColor.copy(alpha = 1f),
                    thumbColor = activeColor.copy(alpha = 1f),
                    activeColor = activeColor
                )
            }

            if (!isEraser) {
                Spacer(Modifier.height(16.dp))
                InkPalette(
                    selectedTool, selectedColor, isHighlighter, penPalette, highlighterPalette,
                    onColorSelected, onPaletteChange,
                )
            }
        }
    }
}

@Composable
private fun EraserPreview(sliderValue: Float) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(125.dp),
        contentAlignment = Alignment.Center
    ) {
        val diameter = (sliderValue * 800f).coerceIn(4f, 150f).dp
        Box(modifier = Modifier.size(diameter), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.3f),
                    radius = size.minDimension / 2f
                )
                drawCircle(
                    color = Color.White,
                    radius = sharedPdfSelectionRingRadius(size.minDimension, 2.dp.toPx()),
                    style = Stroke(width = 2.dp.toPx())
                )
            }
        }
    }
}

@Composable
private fun InkToolChoices(
    tools: List<PdfInkTool>,
    selectedTool: PdfInkTool,
    selectedColor: Int,
    toolConfigs: Map<PdfInkTool, PdfToolConfig>,
    sliderValue: Float,
    isHighlighterSnapEnabled: Boolean,
    onToolSelected: (PdfInkTool) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(150.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            tools.forEach { tool ->
                val toolColor = Color(
                    if (tool == selectedTool) {
                        selectedColor
                    } else {
                        toolConfigs[tool]?.colorArgb
                            ?: SharedPdfAnnotationDefaults.configFor(tool).colorArgb
                    }
                )
                SharedPdfSettingsToolItem(
                    tool = tool,
                    inkColor = toolColor,
                    isSelected = tool == selectedTool,
                    strokeWidth = sliderValue,
                    isHighlighterSnapEnabled = isHighlighterSnapEnabled,
                    onClick = { onToolSelected(tool) }
                )
            }
        }
    }
}

@Composable
private fun SharedPdfSettingsToolItem(
    tool: PdfInkTool,
    inkColor: Color,
    isSelected: Boolean,
    strokeWidth: Float,
    isHighlighterSnapEnabled: Boolean,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isSelected) 1.15f else 0.9f,
        label = "shared_pdf_settings_tool_scale"
    )

    Box(
        modifier = Modifier
            .width(44.dp)
            .height(150.dp)
            .scale(scale)
            // Stable handle for the PDF annotation instrumentation tests; the panel carried this
            // tag in Android before it moved into shared.
            .testTag("SettingsItem_${tool.name}")
            .semantics { selected = isSelected }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.BottomCenter
    ) {
        SharedPdfPenIcon(
            tool = tool,
            color = inkColor.copy(alpha = 1f),
            inkColor = inkColor,
            isSelected = isSelected,
            strokeWidth = strokeWidth,
            modifier = Modifier.fillMaxSize(),
            showHighlighterSnap = isHighlighterSnapEnabled
        )
    }
}


@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SharedPdfStyledPropertySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    isOpacity: Boolean,
    trackColor: Color,
    thumbColor: Color,
    activeColor: Color
) {
    val displayValue = remember(value, valueRange) { sharedPdfSettingsDisplayPercent(value, valueRange) }
    val onePercentDelta = (valueRange.endInclusive - valueRange.start) / 100f
    val canDecrease = value > valueRange.start + 0.0001f
    val canIncrease = value < valueRange.endInclusive - 0.0001f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                // Stable handles for the PDF annotation instrumentation tests, which drove the
                // thickness stepper before this panel moved from Android into shared.
                .testTag("Property_Minus")
                .clickable(enabled = canDecrease) {
                    onValueChange((value - onePercentDelta).coerceAtLeast(valueRange.start))
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "\u2014",
                color = if (canDecrease) Color.White else Color.White.copy(alpha = 0.3f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.width(4.dp))

        Box(modifier = Modifier.weight(1f)) {
            Slider(
                state = rememberControlledSliderState(value, valueRange),
                onValueChange = onValueChange,
                colors = SliderDefaults.colors(
                    thumbColor = Color.Transparent,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.height(32.dp),
                thumb = {
                    Surface(
                        shape = CircleShape,
                        color = thumbColor,
                        modifier = Modifier
                            .size(26.dp)
                            .padding(2.dp),
                        shadowElevation = 4.dp,
                        border = if (isOpacity) null else BorderStroke(1.dp, Color.Gray)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = displayValue.toString(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                track = { _ ->
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp)
                    ) {
                        val trackHeight = size.height
                        val cornerRadius = CornerRadius(trackHeight / 2f)
                        if (isOpacity) {
                            drawRoundRect(
                                color = Color.Gray,
                                size = size,
                                cornerRadius = cornerRadius
                            )
                            val roundedClipPath = Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        rect = Rect(Offset.Zero, size),
                                        cornerRadius = cornerRadius
                                    )
                                )
                            }
                            clipPath(roundedClipPath) {
                                val boxSize = 12f
                                val columns = (size.width / boxSize).toInt() + 1
                                val rows = (size.height / boxSize).toInt() + 1
                                for (column in 0 until columns) {
                                    for (row in 0 until rows) {
                                        drawRect(
                                            color = if ((column + row) % 2 == 0) {
                                                Color(0xFF555555)
                                            } else {
                                                Color(0xFF333333)
                                            },
                                            topLeft = Offset(column * boxSize, row * boxSize),
                                            size = Size(boxSize, boxSize)
                                        )
                                    }
                                }
                                drawRect(color = activeColor)
                            }
                        } else {
                            drawRoundRect(
                                color = trackColor.copy(alpha = 0.5f),
                                size = size,
                                cornerRadius = cornerRadius
                            )
                            val dotRadius = 1.5.dp.toPx()
                            val padding = trackHeight / 2f
                            val availableWidth = size.width - (padding * 2f)
                            val dotCount = 8
                            val spacing = availableWidth / (dotCount - 1)
                            for (index in 0 until dotCount) {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.2f),
                                    radius = dotRadius,
                                    center = Offset(padding + (index * spacing), size.height / 2f)
                                )
                            }
                        }
                    }
                }
            )
        }

        Spacer(Modifier.width(4.dp))

        Box(
            modifier = Modifier
                .size(32.dp)
                .testTag("Property_Plus")
                .clickable(enabled = canIncrease) {
                    onValueChange((value + onePercentDelta).coerceAtMost(valueRange.endInclusive))
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+",
                color = if (canIncrease) Color.White else Color.White.copy(alpha = 0.3f),
                fontSize = 22.sp,
                fontWeight = FontWeight.Normal
            )
        }
    }
}

internal fun sharedPdfSettingsDisplayPercent(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>
): Int {
    val range = valueRange.endInclusive - valueRange.start
    val fraction = if (range == 0f) 0f else (value - valueRange.start) / range
    return (fraction * 100f).roundToInt().coerceIn(1, 100)
}
