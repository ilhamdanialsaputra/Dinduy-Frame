package app.dinduy.frame.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.Easing
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerProperties
import app.dinduy.frame.model.MotionStyle
import app.dinduy.frame.model.QuickAnimation
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.rememberHaptics
import app.dinduy.frame.ui.R as UiR
import androidx.compose.runtime.withFrameNanos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** "Animations": one-tap presets and Record Motion. Presets write their own Motion points; nothing here happens by itself. */
@Composable
fun MotionPanel(vm: EditorViewModel, ui: EditorUiState, layer: Layer, pos: TimeUs, settings: SettingsValues) {
    PanelBody {
        SectionTitle(stringResource(UiR.string.section_quick_animate))
        QuickRow(vm, QuickAnimation.entries.filter { it.isIn }, UiR.string.qa_group_in)
        QuickRow(vm, QuickAnimation.entries.filter { it.isOut }, UiR.string.qa_group_out)
        QuickRow(vm, QuickAnimation.entries.filter { it.isLoop }, UiR.string.qa_group_loop)
        EqualRow {
            PillButton(stringResource(UiR.string.action_record_motion), vm::startRecordMotion, Modifier.weight(1f), Icons.Rounded.FiberManualRecord, PillTone.TONAL)
            PillButton(stringResource(UiR.string.action_clear_animation), vm::clearAnimation, Modifier.weight(1f), tone = PillTone.OUTLINED)
        }
        EqualRow {
            PillButton(stringResource(UiR.string.panel_keyframe), { vm.openPanel(Panel.KEYFRAME) }, Modifier.weight(1f), Icons.Rounded.AutoAwesome, PillTone.FILLED)
        }
    }
}

/**
 * "Curve": how the value travels through the gap between two points. One tap on a preset, or draw your own curve; it
 * applies to every animated property of the layer (position, size, rotation, transparency, volume), as in CapCut.
 */
@Composable
fun CurvePanel(vm: EditorViewModel, layer: Layer, pos: TimeUs) {
    val easing = vm.segmentEasing(pos)
    val cs = MaterialTheme.colorScheme
    PanelBody {
        if (easing == null) {
            Text(stringResource(UiR.string.hint_curve_none), Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
            EqualRow { PillButton(stringResource(UiR.string.kf_add_here), { vm.toggleKeyframeHere(forceAdd = true) }, Modifier.weight(1f), Icons.Rounded.Add, PillTone.FILLED) }
        } else {
            SectionTitle(stringResource(UiR.string.section_motion_style))
            LiveStyleGrid(MotionStyle.matching(easing)) { vm.setSegmentEasing(it.easing) }
            SectionTitle(stringResource(UiR.string.section_bezier))
            val bez = easing as? Easing.CubicBezier ?: Easing.CubicBezier(0.4f, 0f, 0.2f, 1f)
            BezierEditor(bez, onStart = { vm.beginEdit("curve") }, onChange = { vm.setSegmentEasing(it) }, onEnd = { vm.endEdit() })
            SectionTitle(stringResource(UiR.string.section_spring))
            val sp = easing as? Easing.Spring ?: Easing.Spring()
            EditSlider(vm, "spring_stiffness", stringResource(UiR.string.prop_stiffness), "${sp.stiffness.roundToInt()}", sp.stiffness, 50f..1500f, { v -> vm.setSegmentEasing(sp.copy(stiffness = v)) })
            EditSlider(vm, "spring_damping", stringResource(UiR.string.prop_damping), "%.2f".format(sp.dampingRatio), sp.dampingRatio, 0.1f..1.2f, { v -> vm.setSegmentEasing(sp.copy(dampingRatio = v)) }, listOf(1f))
            SpringPlot(sp)
            EqualRow { ToggleChip(stringResource(UiR.string.ms_hold), easing == Easing.Hold, { vm.setSegmentEasing(Easing.Hold) }) }
        }
    }
}

/**
 * "Motion points", the CapCut way. The big + adds a point at the playhead for position, size, rotation and transparency
 * (and volume for sound). The list below has one diamond per property for single-property points. Moving the playhead and
 * changing a value never adds a point on its own.
 */
@Composable
fun KeyframePanel(vm: EditorViewModel, ui: EditorUiState, layer: Layer, pos: TimeUs) {
    val local = pos - vm.absoluteStartOf(layer)
    val tracks = LayerProperties.tracks(layer, onlyAnimated = false)
    val standard = LayerProperties.standardKeys(layer)
    val shown = tracks.filter { it.key in standard || it.keyframes.isNotEmpty() }
    val here = LayerProperties.hasStandardKeyAt(layer, local)
    val selectedEasing: Easing? = remember(layer, ui.keyframeSelection) { tracks.flatMap { it.keyframes }.firstOrNull { it.id in ui.keyframeSelection }?.easing }
    val cs = MaterialTheme.colorScheme
    PanelBody {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(Icons.Rounded.SkipPrevious, stringResource(UiR.string.cd_prev_motion_point), { vm.seekToKeyframe(false) }, containerColor = cs.secondaryContainer)
            PillButton(
                stringResource(if (here) UiR.string.kf_remove_here else UiR.string.kf_add_here), { vm.toggleKeyframeHere() },
                Modifier.weight(1f), if (here) Icons.Rounded.Delete else Icons.Rounded.Add, if (here) PillTone.TONAL else PillTone.FILLED,
            )
            ExpressiveIconButton(Icons.Rounded.SkipNext, stringResource(UiR.string.cd_next_motion_point), { vm.seekToKeyframe(true) }, containerColor = cs.secondaryContainer)
        }
        Text(stringResource(UiR.string.kf_hint), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        SectionTitle(stringResource(UiR.string.kf_properties))
        for (t in shown) {
            val status = LayerProperties.statusOf(layer, t.key, local, t.effectId)
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(propLabel(t.key, t.effectId, layer)), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (t.keyframes.isEmpty()) stringResource(UiR.string.kf_none) else stringResource(UiR.string.kf_points_count, t.keyframes.size),
                        style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant,
                    )
                }
                KeyDiamond(status, { vm.toggleKeyframe(t.key, t.effectId) })
            }
        }
        SectionTitle(stringResource(UiR.string.section_motion_points))
        EqualRow {
            PillButton(stringResource(UiR.string.action_show_rows), { vm.toggleMotionRows(layer.id) }, Modifier.weight(1f), Icons.Rounded.Timeline, if (layer.id in ui.expandedMotion) PillTone.FILLED else PillTone.TONAL)
            PillButton(stringResource(UiR.string.action_clear_animation), vm::clearAnimation, Modifier.weight(1f), tone = PillTone.OUTLINED)
        }
        EqualRow {
            ExpressiveIconButton(Icons.Rounded.Delete, stringResource(UiR.string.action_delete_points), vm::deleteSelectedKeyframes, enabled = ui.keyframeSelection.isNotEmpty(), containerColor = cs.secondaryContainer)
            ExpressiveIconButton(Icons.Rounded.ContentCopy, stringResource(UiR.string.action_copy_points), vm::copyKeyframes, enabled = ui.keyframeSelection.isNotEmpty(), containerColor = cs.secondaryContainer)
            ExpressiveIconButton(Icons.Rounded.ContentPaste, stringResource(UiR.string.action_paste_points), vm::pasteKeyframes, containerColor = cs.secondaryContainer)
        }
        SectionTitle(stringResource(UiR.string.section_motion_style))
        if (ui.keyframeSelection.isEmpty()) {
            Text(stringResource(UiR.string.hint_select_motion_point), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        } else {
            LiveStyleGrid(MotionStyle.matching(selectedEasing ?: Easing.Linear)) { vm.setKeyframeEasing(it.easing) }
            SectionTitle(stringResource(UiR.string.section_bezier))
            val bez = selectedEasing as? Easing.CubicBezier ?: Easing.CubicBezier(0.4f, 0f, 0.2f, 1f)
            BezierEditor(bez, onStart = { vm.beginEdit("bezier") }, onChange = { vm.setKeyframeEasing(it) }, onEnd = { vm.endEdit() })
            SectionTitle(stringResource(UiR.string.section_spring))
            val sp = selectedEasing as? Easing.Spring ?: Easing.Spring()
            EditSlider(vm, "spring_stiffness", stringResource(UiR.string.prop_stiffness), "${sp.stiffness.roundToInt()}", sp.stiffness, 50f..1500f, { v -> vm.setKeyframeEasing(sp.copy(stiffness = v)) })
            EditSlider(vm, "spring_damping", stringResource(UiR.string.prop_damping), "%.2f".format(sp.dampingRatio), sp.dampingRatio, 0.1f..1.2f, { v -> vm.setKeyframeEasing(sp.copy(dampingRatio = v)) }, listOf(1f))
            SpringPlot(sp)
            EqualRow { ToggleChip(stringResource(UiR.string.ms_hold), selectedEasing == Easing.Hold, { vm.setKeyframeEasing(Easing.Hold) }) }
        }
    }
}

@Composable
private fun QuickRow(vm: EditorViewModel, items: List<QuickAnimation>, groupRes: Int) {
    Text(stringResource(groupRes), Modifier.padding(horizontal = 20.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ChipRow(items, { false }, { stringResource(quickLabel(it)) }, { vm.quickAnimate(it) })
}

/** Grid of small live previews: each cell shows a dot moving with that Motion style, so you pick by looking. */
@Composable
fun LiveStyleGrid(selected: MotionStyle?, onPick: (MotionStyle) -> Unit) {
    val phase = remember { mutableFloatStateOf(0f) }
    val haptics = rememberHaptics()
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withFrameNanos { t ->
                if (start == 0L) start = t
                val s = ((t - start) / 1_000_000_000.0) % 2.2
                phase.floatValue = (s / 1.4).coerceIn(0.0, 1.0).toFloat()
            }
        }
    }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in MotionStyle.entries.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (style in row) {
                    val isSel = style == selected
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(if (isSel) cs.primaryContainer else cs.surfaceContainerHigh)
                            .clickable { haptics.perform(HapticKind.CONFIRM); onPick(style) }.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
                            val pad = 12.dp.toPx()
                            val y = size.height / 2f
                            drawLine(cs.outlineVariant, Offset(pad, y), Offset(size.width - pad, y), 3.dp.toPx())
                            val e = style.easing.transform(phase.floatValue)
                            val x = pad + e * (size.width - 2 * pad)
                            drawCircle(if (isSel) cs.primary else cs.onSurfaceVariant, 8.dp.toPx(), Offset(x.coerceIn(0f, size.width), y))
                        }
                        Text(stringResource(styleLabel(style)), style = MaterialTheme.typography.labelSmall, maxLines = 1, color = if (isSel) cs.onPrimaryContainer else cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** Drag the two control points of a cubic bezier with your fingers. y may go past 0..1 for overshoot. */
@Composable
fun BezierEditor(value: Easing.CubicBezier, onStart: () -> Unit, onChange: (Easing.CubicBezier) -> Unit, onEnd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    var current by remember(value) { mutableStateOf(value) }
    val currentNow by rememberUpdatedState(current)
    val hitPx = with(LocalDensity.current) { 36.dp.toPx() }
    Canvas(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(220.dp).clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerHigh)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    fun toPt(x: Float, y: Float) = Offset(x * w, h - ((y + 0.5f) / 2f) * h)
                    val p1 = toPt(currentNow.x1, currentNow.y1)
                    val p2 = toPt(currentNow.x2, currentNow.y2)
                    val first = (down.position - p1).getDistance() <= (down.position - p2).getDistance()
                    if ((if (first) (down.position - p1) else (down.position - p2)).getDistance() > hitPx) return@awaitEachGesture
                    haptics.perform(HapticKind.START)
                    onStart()
                    while (true) {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        val nx = (c.position.x / w).coerceIn(0f, 1f)
                        val ny = (((h - c.position.y) / h) * 2f - 0.5f).coerceIn(-0.5f, 1.5f)
                        val updated = if (first) currentNow.copy(x1 = nx, y1 = ny) else currentNow.copy(x2 = nx, y2 = ny)
                        current = updated
                        onChange(updated)
                    }
                    onEnd()
                }
            },
    ) {
        val w = size.width
        val h = size.height
        fun pt(x: Float, y: Float) = Offset(x * w, h - ((y + 0.5f) / 2f) * h)
        drawLine(cs.outlineVariant, pt(0f, 0f), pt(1f, 0f), 2f)
        drawLine(cs.outlineVariant, pt(0f, 1f), pt(1f, 1f), 2f)
        val path = Path()
        for (i in 0..60) {
            val t = i / 60f
            val p = pt(t, current.transform(t))
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, cs.primary, style = Stroke(4.dp.toPx()))
        drawLine(cs.tertiary, pt(0f, 0f), pt(current.x1, current.y1), 2.dp.toPx())
        drawLine(cs.tertiary, pt(1f, 1f), pt(current.x2, current.y2), 2.dp.toPx())
        drawCircle(cs.tertiary, 11.dp.toPx(), pt(current.x1, current.y1))
        drawCircle(cs.tertiary, 11.dp.toPx(), pt(current.x2, current.y2))
    }
}

@Composable
fun SpringPlot(spring: Easing.Spring) {
    val cs = MaterialTheme.colorScheme
    Canvas(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().height(90.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerHigh)) {
        val path = Path()
        for (i in 0..80) {
            val t = i / 80f
            val v = spring.transform(t)
            val x = t * size.width
            val y = size.height - ((v + 0.3f) / 1.9f) * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawLine(cs.outlineVariant, Offset(0f, size.height - (1.3f / 1.9f) * size.height), Offset(size.width, size.height - (1.3f / 1.9f) * size.height), 1.5f)
        drawPath(path, cs.primary, style = Stroke(3.dp.toPx()))
    }
}
