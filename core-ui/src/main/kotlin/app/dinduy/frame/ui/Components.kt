package app.dinduy.frame.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** Shape that springs from its previous polygon to [target] whenever the target changes. */
@Composable
fun animatedShapeTo(target: RoundedPolygon): Shape {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target !== to) {
            from = to
            to = target
            progress.snapTo(0f)
            progress.animateTo(1f, FrameMotion.spatialFast())
        }
    }
    val morph = remember(from, to) { morphOf(from, to) }
    return MorphShape(morph, progress.value)
}

// Menghitung Morph itu mahal (pencocokan fitur kurva); bentuk-bentuk UI itu itu-itu saja, jadi di-cache. Hanya dipakai di main thread.
private val morphCache = HashMap<Pair<RoundedPolygon, RoundedPolygon>, Morph>()

private fun morphOf(a: RoundedPolygon, b: RoundedPolygon): Morph = morphCache.getOrPut(a to b) { Morph(a, b) }

/**
 * Round icon button that morphs to a rounded square while pressed or selected (Expressive).
 * Always at least 48 dp for the touch target.
 */
@Composable
fun ExpressiveIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 48.dp,
    containerColor: Color? = null,
    contentColor: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = rememberHaptics()
    val shape = animatedShapeTo(if (pressed || selected) FrameShapes.Squircle else FrameShapes.Circle)
    val bg = containerColor ?: if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = contentColor ?: if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    val alpha by animateFloatAsState(if (enabled) 1f else 0.38f, FrameMotion.effects(), label = "iconAlpha")
    Box(
        modifier
            .size(size.coerceAtLeast(48.dp))
            .clip(shape)
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptics.perform(HapticKind.TICK)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = fg.copy(alpha = fg.alpha * alpha))
    }
}

enum class PillTone { FILLED, TONAL, OUTLINED, TEXT }

/** Capsule button whose corners tighten while pressed. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PillTone = PillTone.TONAL,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = rememberHaptics()
    val corner by animateDpAsState(if (pressed) 14.dp else 28.dp, FrameMotion.spatialFast(), label = "pillCorner")
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        PillTone.FILLED -> cs.primary to cs.onPrimary
        PillTone.TONAL -> cs.secondaryContainer to cs.onSecondaryContainer
        PillTone.OUTLINED, PillTone.TEXT -> Color.Transparent to cs.primary
    }
    var m = modifier
        .height(48.dp)
        .clip(RoundedCornerShape(corner))
        .background(bg.copy(alpha = if (enabled) 1f else 0.38f))
    if (tone == PillTone.OUTLINED) m = m.border(BorderStroke(1.dp, cs.outline), RoundedCornerShape(corner))
    Row(
        m.clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
            haptics.perform(HapticKind.TICK)
            onClick()
        }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A selectable chip that morphs between a pill and a rounded square. */
@Composable
fun ToggleChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val corner by animateDpAsState(if (selected) 12.dp else 20.dp, FrameMotion.spatialFast(), label = "chipCorner")
    val cs = MaterialTheme.colorScheme
    val bg by androidx.compose.animation.animateColorAsState(if (selected) cs.primaryContainer else cs.surfaceContainerHigh, FrameMotion.effects(), label = "chipBg")
    val fg = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
    val haptics = rememberHaptics()
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .clickable(role = Role.Button) { haptics.perform(HapticKind.TICK); onClick() }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** Connected button group: outer ends fully round, the selected segment is a full pill, the rest have tight corners. */
@Composable
fun ConnectedToggleGroup(options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    val cs = MaterialTheme.colorScheme
    Row(modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        options.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            val outer by animateDpAsState(if (selected) 22.dp else 22.dp, FrameMotion.spatialFast(), label = "outer")
            val inner by animateDpAsState(if (selected) 22.dp else 6.dp, FrameMotion.spatialFast(), label = "inner")
            val first = i == 0
            val last = i == options.lastIndex
            val shape = RoundedCornerShape(
                topStart = if (first) outer else inner, bottomStart = if (first) outer else inner,
                topEnd = if (last) outer else inner, bottomEnd = if (last) outer else inner,
            )
            val bg by androidx.compose.animation.animateColorAsState(if (selected) cs.primary else cs.surfaceContainerHigh, FrameMotion.effects(), label = "segBg")
            Box(
                Modifier.weight(1f).height(44.dp).clip(shape).background(bg)
                    .clickable(role = Role.Tab) { haptics.perform(HapticKind.TICK); onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (selected) cs.onPrimary else cs.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
    }
}

enum class TransportMode { PLAY, PAUSE, RECORD, RECORDING, BUSY }

/**
 * The main transport button. It morphs shape and icon with context:
 * play (round), pause (cookie), record (squircle with a red dot), recording (stop), busy (spinner shape).
 */
@Composable
fun MorphingTransportButton(
    mode: TransportMode,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    size: Dp = 64.dp,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val shape = animatedShapeTo(
        when (mode) {
            TransportMode.PLAY -> FrameShapes.Circle
            TransportMode.PAUSE -> FrameShapes.Squircle
            TransportMode.RECORD -> FrameShapes.Circle
            TransportMode.RECORDING -> FrameShapes.Squircle
            TransportMode.BUSY -> FrameShapes.Cookie
        },
    )
    val bg by androidx.compose.animation.animateColorAsState(
        when (mode) {
            TransportMode.RECORD, TransportMode.RECORDING -> cs.errorContainer
            TransportMode.PAUSE -> cs.secondaryContainer
            else -> cs.primary
        },
        FrameMotion.effects(), label = "transportBg",
    )
    Box(
        modifier.size(size).clip(shape).background(bg)
            .semantics { this.contentDescription = contentDescription; role = Role.Button }
            .pointerInput(onLongClick) {
                detectTapGestures(
                    onLongPress = { if (onLongClick != null) { haptics.perform(HapticKind.START); onLongClick() } },
                    onTap = { haptics.perform(HapticKind.CONFIRM); onClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(mode, animationSpec = FrameMotion.effects(), label = "transportIcon") { m ->
            when (m) {
                TransportMode.PLAY -> Icon(Icons.Rounded.PlayArrow, null, tint = cs.onPrimary, modifier = Modifier.size(size * 0.5f))
                TransportMode.PAUSE -> Icon(Icons.Rounded.Pause, null, tint = cs.onSecondaryContainer, modifier = Modifier.size(size * 0.5f))
                TransportMode.RECORD -> Icon(Icons.Rounded.FiberManualRecord, null, tint = cs.error, modifier = Modifier.size(size * 0.5f))
                TransportMode.RECORDING -> Icon(Icons.Rounded.Stop, null, tint = cs.onErrorContainer, modifier = Modifier.size(size * 0.5f))
                TransportMode.BUSY -> Box(Modifier.size(size * 0.3f).clip(RoundedCornerShape(50)).background(cs.onPrimary))
            }
        }
    }
}

/**
 * Thick slider with a gap around a tall handle (Expressive). Optional [detents] pull the value in with a haptic click.
 */
@Composable
fun ExpressiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    detents: List<Float> = emptyList(),
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    trackHeight: Dp = 28.dp,
    contentDescription: String? = null,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onValueChange)
    val currentFinished by rememberUpdatedState(onValueChangeFinished)
    var pressed by remember { mutableStateOf(false) }
    var lastDetent by remember { mutableStateOf<Float?>(null) }
    val handleWidth by animateDpAsState(if (pressed) 4.dp else 6.dp, FrameMotion.spatialFast(), label = "handleW")
    val density = LocalDensity.current
    val span = valueRange.endInclusive - valueRange.start

    fun fromX(x: Float, width: Float): Float {
        var v = valueRange.start + (x / width).coerceIn(0f, 1f) * span
        val d = detents.firstOrNull { abs(it - v) < span * 0.02f }
        if (d != null) { v = d; if (lastDetent != d) { haptics.perform(HapticKind.DETENT); lastDetent = d } } else lastDetent = null
        return v
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(trackHeight + 20.dp)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = { offset ->
                    pressed = true
                    currentOnChange(fromX(offset.x, size.width.toFloat()))
                    tryAwaitRelease()
                    pressed = false
                    currentFinished?.invoke()
                })
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { pressed = true },
                    onDragEnd = { pressed = false; currentFinished?.invoke() },
                    onDragCancel = { pressed = false; currentFinished?.invoke() },
                    onHorizontalDrag = { change, _ -> currentOnChange(fromX(change.position.x, size.width.toFloat())) },
                )
            },
    ) {
        val h = trackHeight.toPx()
        val cy = size.height / 2f
        val gap = 6.dp.toPx()
        val hw = handleWidth.toPx()
        val frac = if (span == 0f) 0f else ((currentValue - valueRange.start) / span).coerceIn(0f, 1f)
        val x = frac * size.width
        val full = h / 2f
        val small = 4.dp.toPx()
        val activeEnd = (x - gap - hw / 2f).coerceAtLeast(0f)
        val inactiveStart = (x + gap + hw / 2f).coerceAtMost(size.width)
        if (activeEnd > 0f) {
            val p = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, cy - h / 2f, activeEnd, cy + h / 2f,
                    androidx.compose.ui.geometry.CornerRadius(full), androidx.compose.ui.geometry.CornerRadius(small), androidx.compose.ui.geometry.CornerRadius(small), androidx.compose.ui.geometry.CornerRadius(full)))
            }
            drawPath(p, cs.primary.copy(alpha = if (enabled) 1f else 0.38f))
        }
        if (inactiveStart < size.width) {
            val p = Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(inactiveStart, cy - h / 2f, size.width, cy + h / 2f,
                    androidx.compose.ui.geometry.CornerRadius(small), androidx.compose.ui.geometry.CornerRadius(full), androidx.compose.ui.geometry.CornerRadius(full), androidx.compose.ui.geometry.CornerRadius(small)))
            }
            drawPath(p, cs.surfaceContainerHighest)
        }
        for (d in detents) {
            val dx = ((d - valueRange.start) / span).coerceIn(0f, 1f) * size.width
            if (abs(dx - x) > gap * 3) drawCircle(cs.onSurfaceVariant.copy(alpha = 0.5f), 2.dp.toPx(), Offset(dx, cy))
        }
        drawRoundRect(cs.primary, Offset(x - hw / 2f, cy - (h + 8.dp.toPx()) / 2f), Size(hw, h + 8.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(hw / 2f))
    }
    @Suppress("UNUSED_VARIABLE") val unused = density
}

/**
 * A number you can drag. Slide left or right on it to change the value (one tick per step),
 * tap it to type an exact number. Calls [onScrubStart] and [onScrubEnd] so callers can group the drag into one undo step.
 */
@Composable
fun ScrubField(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    unit: String = "",
    step: Float = 1f,
    decimals: Int = 0,
    range: ClosedFloatingPointRange<Float> = -1_000_000f..1_000_000f,
    snapPoints: List<Float> = emptyList(),
    onScrubStart: () -> Unit = {},
    onScrubEnd: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val currentValue by rememberUpdatedState(value)
    val currentChange by rememberUpdatedState(onValueChange)
    var editing by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    val bg by androidx.compose.animation.animateColorAsState(if (scrubbing) cs.primaryContainer else cs.surfaceContainerHigh, FrameMotion.effects(), label = "scrubBg")
    val stepPx = with(LocalDensity.current) { 10.dp.toPx() }
    Column(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .pointerInput(step, range, snapPoints) {
                var acc = 0f
                var lastStepIndex = 0
                detectHorizontalDragGestures(
                    onDragStart = { acc = currentValue; lastStepIndex = floor(acc / step).toInt(); scrubbing = true; haptics.perform(HapticKind.START); onScrubStart() },
                    onDragEnd = { scrubbing = false; haptics.perform(HapticKind.END); onScrubEnd() },
                    onDragCancel = { scrubbing = false; onScrubEnd() },
                    onHorizontalDrag = { change, dx ->
                        change.consume()
                        acc += dx / stepPx * step
                        var v = acc.coerceIn(range.start, range.endInclusive)
                        val snap = snapPoints.firstOrNull { abs(it - v) < step * 1.5f }
                        if (snap != null) { if (snap != currentValue) haptics.perform(HapticKind.SNAP); v = snap }
                        else {
                            val idx = floor(v / step).toInt()
                            if (idx != lastStepIndex) { haptics.perform(HapticKind.TICK); lastStepIndex = idx }
                        }
                        currentChange(v)
                    },
                )
            }
            .clickable(role = Role.Button) { editing = true }
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .semantics { contentDescription = "$label ${formatNumber(value, decimals)}$unit" },
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
        Text(formatNumber(value, decimals) + unit, style = MaterialTheme.typography.titleMedium, color = cs.onSurface, maxLines = 1, fontWeight = FontWeight.Bold)
    }
    if (editing) {
        NumberInputDialog(title = label, initial = formatNumber(value, decimals), onConfirm = { v -> editing = false; if (v != null) { onScrubStart(); currentChange(v.coerceIn(range.start, range.endInclusive)); onScrubEnd() } }, onDismiss = { editing = false })
    }
}

fun formatNumber(v: Float, decimals: Int): String =
    if (decimals <= 0) v.roundToInt().toString() else String.format(java.util.Locale.US, "%.${decimals}f", v)

/** Dialog to type an exact number. [onConfirm] gets null when the text is not a number. */
@Composable
fun NumberInputDialog(title: String, initial: String, onConfirm: (Float?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.replace(',', '.').toFloatOrNull()) }) { Text(stringResource(R.string.action_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Wavy progress line (Expressive): the wave flows while [active] and settles flat when idle. */
@Composable
fun WavyProgress(progress: Float, modifier: Modifier = Modifier, active: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    var phase by remember { mutableFloatStateOf(0f) }
    val amplitude by animateFloatAsState(if (active) 1f else 0f, FrameMotion.spatialSlow(), label = "waveAmp")
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                if (last != 0L) phase += (t - last) / 1_000_000_000f * 6f
                last = t
            }
        }
    }
    Canvas(modifier.fillMaxWidth().height(20.dp)) {
        val stroke = 5.dp.toPx()
        val cy = size.height / 2f
        val end = (progress.coerceIn(0f, 1f)) * size.width
        val amp = 3.dp.toPx() * amplitude
        val wave = 22.dp.toPx()
        drawLine(cs.surfaceContainerHighest, Offset(end, cy), Offset(size.width, cy), stroke, StrokeCap.Round)
        if (end > 0f) {
            val p = Path()
            var x = 0f
            p.moveTo(0f, cy + amp * sin(phase))
            while (x < end) {
                x += 3f
                val xx = x.coerceAtMost(end)
                p.lineTo(xx, cy + amp * sin(phase + xx / wave * 6.2831855f))
            }
            drawPath(p, cs.primary, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

/** Loading indicator: a shape that keeps morphing through the shape vocabulary while it spins. */
@Composable
fun LoadingBlob(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val cs = MaterialTheme.colorScheme
    val cycle = FrameShapes.LoadingCycle
    var index by remember { mutableIntStateOf(0) }
    var rotation by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                if (last != 0L) rotation = (rotation + (t - last) / 1_000_000_000f * 120f) % 360f
                last = t
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(650); index = (index + 1) % cycle.size }
    }
    val shape = animatedShapeTo(cycle[index])
    Box(modifier.size(size).rotate(rotation).clip(shape).background(cs.primary))
}

/**
 * Standard (non-modal) bottom sheet: Material 3 drag handle, title row and scrollable content.
 * Drag down on the handle to close.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun BottomPanel(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeDescription: String = stringResource(R.string.action_close),
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 1.dp,
        shadowElevation = 3.dp,
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().pointerInput(Unit) {
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total > 60f) onClose() },
                        onVerticalDrag = { _, dy -> total += dy },
                    )
                },
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.BottomSheetDefaults.DragHandle() }
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                actions()
                ExpressiveIconButton(Icons.Rounded.Close, closeDescription, onClose)
            }
            content()
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Start)
}

/** Round color dot used for swatches. */
@Composable
fun ColorDot(color: Color, selected: Boolean, onClick: () -> Unit, contentDescription: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val corner by animateDpAsState(if (selected) 10.dp else size / 2, FrameMotion.spatialFast(), label = "dot")
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner)).background(color)
            .border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) cs.primary else cs.outlineVariant), RoundedCornerShape(corner))
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
    )
}

/**
 * One destination in a scrollable bottom toolbar. Same anatomy as a Material 3 navigation bar item:
 * the icon sits in a pill indicator that grows from the center when selected, with the label underneath.
 */
@Composable
fun ToolbarItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val grow by animateFloatAsState(if (selected) 1f else 0f, FrameMotion.spatialFast(), label = "toolbarIndicator")
    val alpha by animateFloatAsState(if (enabled) 1f else 0.38f, FrameMotion.effects(), label = "toolbarAlpha")
    Column(
        modifier.width(76.dp).clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button) { haptics.perform(HapticKind.TICK); onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.width(56.dp).height(32.dp), contentAlignment = Alignment.Center) {
            // Indikator tumbuh dari tengah lewat graphicsLayer (tanpa relayout tiap frame animasi).
            Box(
                Modifier.width(56.dp).height(32.dp)
                    .graphicsLayer { scaleX = grow; this.alpha = grow }
                    .clip(RoundedCornerShape(16.dp))
                    .background(cs.secondaryContainer),
            )
            Icon(icon, null, tint = (if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant).copy(alpha = alpha), modifier = Modifier.size(24.dp))
        }
        Text(
            label, Modifier.padding(top = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium, color = (if (selected) cs.onSurface else cs.onSurfaceVariant).copy(alpha = alpha),
        )
    }
}
