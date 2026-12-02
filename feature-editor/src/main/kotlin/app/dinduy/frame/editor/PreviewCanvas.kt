package app.dinduy.frame.editor

import android.graphics.Paint as NativePaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.FrameImage
import app.dinduy.frame.engine.PreviewState
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.Affine
import app.dinduy.frame.model.FloatSpace
import app.dinduy.frame.model.FrameEvaluator
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.RenderItem
import app.dinduy.frame.model.Snapping
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.Vec2Space
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.Haptics
import app.dinduy.frame.ui.rememberHaptics
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class HandleKind { ROTATE, CORNER, EDGE_X, EDGE_Y, ANCHOR }

private data class Handle(val kind: HandleKind, val index: Int, val pos: Offset)

private class Start(
    val layer: Layer,
    val local: TimeUs,
    val pos: Vec2,
    val scale: Vec2,
    val rot: Float,
    val anchor: Vec2,
    val base: Affine,
)

/**
 * The preview with direct manipulation: drag layers, resize and rotate with handles, pinch with two fingers,
 * magnetic snapping with guides and haptics, grid / safe area / rulers, motion path with draggable Motion points,
 * onion skin, and hold-to-peek the timeline. Reads [frame] and [preview] only while drawing so playback never recomposes the UI.
 */
@Composable
fun PreviewCanvas(
    vm: EditorViewModel,
    ui: EditorUiState,
    project: Project,
    frame: State<FrameImage?>,
    preview: State<PreviewState>,
    settings: SettingsValues,
    positionUs: () -> TimeUs,
    modifier: Modifier = Modifier,
    description: String = "",
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val projectNow by rememberUpdatedState(project)
    val uiNow by rememberUpdatedState(ui)
    val settingsNow by rememberUpdatedState(settings)
    var guides by remember { mutableStateOf<List<Pair<Boolean, Float>>>(emptyList()) } // (isVertical, canvasCoord)
    var readout by remember { mutableStateOf<String?>(null) }
    val primary = Color(0xFF00B0FF)
    val handleDp = with(density) { 28.dp.toPx() }
    val rotateGap = with(density) { 40.dp.toPx() }

    Canvas(
        modifier
            .fillMaxSize()
            .semantics { if (description.isNotEmpty()) contentDescription = description }
            .pointerInput(Unit) {
                var lastTapTime = 0L
                var lastTapPos = Offset.Zero
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = viewConfiguration.touchSlop
                    val longMs = viewConfiguration.longPressTimeoutMillis
                    val proj = projectNow
                    val u = uiNow
                    val st = settingsNow
                    val t = positionUs()
                    val view = ViewMap(size, proj, u.canvasZoom, u.canvasPan)
                    val items = FrameEvaluator.evaluate(proj, t.coerceAtMost(max(0L, proj.durationUs - 1))).items
                    val selectedIds = u.selection
                    val primaryItem = items.lastOrNull { it.layer.id in selectedIds }
                    val canEditSelected = selectedIds.isNotEmpty() && selectedIds.none { id -> proj.findLayer(id)?.locked == true }
                    val recording = u.recordMotion.active

                    if (u.eyedropper) {
                        val pt = view.toCanvas(down.position)
                        vm.sampleColor(pt.x, pt.y, u.colorTarget)
                        return@awaitEachGesture
                    }

                    // 1. What was touched?
                    var handle: Handle? = null
                    if (primaryItem != null && canEditSelected && preview.value.isPlaying.not() || (recording && primaryItem != null)) {
                        handle = handlesOf(primaryItem!!, view, rotateGap).firstOrNull { (it.pos - down.position).getDistance() <= handleDp }
                    }
                    var pathDot: Pair<String, Int>? = null
                    if (handle == null && primaryItem != null && u.selection.size == 1) {
                        val dots = motionPathDots(primaryItem.layer, primaryItem.layer.let { absStart(proj, it) }, view)
                        dots.firstOrNull { (it.second - down.position).getDistance() <= handleDp * 0.8f }?.let { pathDot = primaryItem.layer.id to it.first }
                    }
                    val hitItem = if (handle == null && pathDot == null) hitLayer(items, down.position, view, proj) else null
                    val bodyOfSelected = primaryItem != null && hitItem != null && hitItem.layer.id in selectedIds

                    // Handle or Motion point: act immediately.
                    if (handle != null && primaryItem != null) {
                        handleDrag(vm, haptics, st.snapping, down, handle, primaryItem, u.selection, proj, view, t, recording, { guides = it }, { readout = it })
                        guides = emptyList(); readout = null
                        return@awaitEachGesture
                    }
                    if (pathDot != null && primaryItem != null) {
                        val (layerId, idx) = pathDot!!
                        pathDotDrag(vm, haptics, down, layerId, idx, view)
                        return@awaitEachGesture
                    }

                    // 2. Wait to see if it is a tap, long press, drag or pinch.
                    val phase = withTimeoutOrNull(longMs) {
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.count { it.pressed } >= 2) return@withTimeoutOrNull "pinch"
                            val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "lost"
                            if (!c.pressed) return@withTimeoutOrNull "tap"
                            if ((c.position - down.position).getDistance() > slop) return@withTimeoutOrNull "move"
                        }
                    } ?: "long"

                    when (phase) {
                        "tap" -> {
                            val now = down.uptimeMillis
                            if (now - lastTapTime < 320 && (down.position - lastTapPos).getDistance() < 60f) {
                                vm.resetCanvasView(); haptics.perform(HapticKind.CONFIRM); lastTapTime = 0L
                            } else {
                                lastTapTime = now; lastTapPos = down.position
                                if (hitItem != null) vm.select(hitItem.layer.id, u.multiSelect)
                                else if (!u.multiSelect) vm.clearSelection()
                            }
                            return@awaitEachGesture
                        }
                        "lost" -> return@awaitEachGesture
                        "pinch" -> {
                            twoFingerGesture(vm, down, selectedIds.isNotEmpty() && canEditSelected, items, selectedIds, proj, view, t, recording, st.snapping, haptics)
                            return@awaitEachGesture
                        }
                        "long" -> {
                            if (hitItem == null) {
                                haptics.perform(HapticKind.START)
                                vm.setPeek(true)
                                while (true) {
                                    val e = awaitPointerEvent()
                                    if (e.changes.none { it.pressed }) break
                                }
                                vm.setPeek(false)
                                return@awaitEachGesture
                            }
                            haptics.perform(HapticKind.START)
                            if (hitItem.layer.id !in selectedIds) vm.select(hitItem.layer.id, u.multiSelect)
                        }
                        "move" -> {
                            if (hitItem != null && !bodyOfSelected) vm.select(hitItem.layer.id, u.multiSelect)
                        }
                    }

                    // 3. One finger drag: move the layer(s) under the finger; nothing to move on empty canvas.
                    val targetIds = vm.ui.value.selection
                    val moveItem = items.lastOrNull { it.layer.id in targetIds } ?: return@awaitEachGesture
                    if (hitItem == null || targetIds.any { proj.findLayer(it)?.locked == true }) return@awaitEachGesture
                    moveDrag(vm, haptics, st.snapping, down, targetIds, items, proj, view, t, recording, { guides = it })
                    guides = emptyList()
                }
            },
    ) {
        val img = frame.value
        val view = ViewMap(IntSize(size.width.toInt(), size.height.toInt()), project, ui.canvasZoom, ui.canvasPan)
        // Canvas backdrop and frame
        drawRect(Color.Black.copy(alpha = 0.0f))
        val dst = view.canvasRectInView()
        drawRect(cs.surfaceContainerLowest.copy(alpha = 0.6f), dst.topLeft, dst.size)
        if (img != null) {
            drawImage(
                img.bitmap.asImageBitmap(),
                srcOffset = IntOffset.Zero, srcSize = IntSize(img.bitmap.width, img.bitmap.height),
                dstOffset = IntOffset(dst.left.toInt(), dst.top.toInt()), dstSize = IntSize(dst.width.toInt(), dst.height.toInt()),
            )
        }
        drawRect(cs.outline.copy(alpha = 0.6f), dst.topLeft, dst.size, style = Stroke(1.dp.toPx()))
        if (settings.showGrid) drawGrid(view, cs.onSurface.copy(alpha = 0.18f))
        if (settings.showSafeArea) drawSafeArea(view, Color(0xFFFFC107).copy(alpha = 0.8f))
        if (settings.showRulers) drawRulers(view, cs.onSurface.copy(alpha = 0.75f), cs.surfaceContainerHigh.copy(alpha = 0.85f), density.density)

        val playing = preview.value.isPlaying
        val t = positionUs()
        val selected = ui.selection
        if (selected.isNotEmpty() && !playing) {
            val items = FrameEvaluator.evaluate(project, t.coerceAtMost(max(0L, project.durationUs - 1))).items
            if (ui.showOnion) drawOnion(project, selected, t, view, primary)
            for (id in selected) {
                val item = items.lastOrNull { it.layer.id == id } ?: continue
                drawSelection(item, view, primary, handleDp / 2.6f, rotateGap, selected.size == 1, settings.snapping, density.density)
            }
            val only = items.lastOrNull { it.layer.id in selected }
            if (only != null && selected.size == 1) drawMotionPath(only.layer, absStart(project, only.layer), t, view, Color(0xFFFF4081), density.density)
        }
        for ((vertical, coord) in guides) {
            val p = if (vertical) view.toView(Offset(coord, 0f)).x else view.toView(Offset(0f, coord)).y
            if (vertical) drawLine(primary, Offset(p, dst.top), Offset(p, dst.bottom), 1.5f * density.density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            else drawLine(primary, Offset(dst.left, p), Offset(dst.right, p), 1.5f * density.density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        }
        readout?.let { txt ->
            val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply { textSize = 14f * density.density; color = android.graphics.Color.WHITE }
            val w = paint.measureText(txt) + 24f * density.density
            drawRoundRect(Color.Black.copy(alpha = 0.7f), Offset(size.width / 2 - w / 2, 12f * density.density), Size(w, 30f * density.density), androidx.compose.ui.geometry.CornerRadius(15f * density.density))
            drawIntoCanvas { it.nativeCanvas.drawText(txt, size.width / 2 - w / 2 + 12f * density.density, 32f * density.density, paint) }
        }
    }
}

// ---------------------------------------------------------------------------------------------- geometry

/** Maps between canvas pixels and view pixels, including the user's zoom and pan. */
private class ViewMap(val size: IntSize, project: Project, val zoom: Float, val pan: Vec2) {
    val cw = project.canvas.width.toFloat()
    val ch = project.canvas.height.toFloat()
    val fit = min(size.width * 0.94f / cw, size.height * 0.94f / ch)
    val scale = fit * zoom
    val cx = size.width / 2f + pan.x
    val cy = size.height / 2f + pan.y

    fun toView(p: Offset) = Offset(cx + (p.x - cw / 2f) * scale, cy + (p.y - ch / 2f) * scale)
    fun toCanvas(p: Offset) = Offset((p.x - cx) / scale + cw / 2f, (p.y - cy) / scale + ch / 2f)
    fun canvasRectInView(): androidx.compose.ui.geometry.Rect {
        val a = toView(Offset(0f, 0f))
        val b = toView(Offset(cw, ch))
        return androidx.compose.ui.geometry.Rect(a, b)
    }
}

private fun absStart(project: Project, layer: Layer): TimeUs {
    fun walk(list: List<Layer>, base: TimeUs): TimeUs? {
        for (l in list) {
            if (l.id == layer.id) return base + l.startUs
            (l.content as? app.dinduy.frame.model.LayerContent.Group)?.let { g -> walk(g.children, base + l.startUs)?.let { return it } }
        }
        return null
    }
    return walk(project.layers, 0L) ?: layer.startUs
}

private fun corners(item: RenderItem): List<Offset> {
    val w = item.layer.size.x
    val h = item.layer.size.y
    return listOf(item.matrix.map(0f, 0f), item.matrix.map(w, 0f), item.matrix.map(w, h), item.matrix.map(0f, h)).map { Offset(it.x, it.y) }
}

private fun handlesOf(item: RenderItem, view: ViewMap, rotateGap: Float): List<Handle> {
    val c = corners(item).map { view.toView(it) }
    val out = ArrayList<Handle>()
    val topMid = (c[0] + c[1]) / 2f
    val center = (c[0] + c[2]) / 2f
    val dir = (topMid - center).let { d -> val l = d.getDistance(); if (l == 0f) Offset(0f, -1f) else d / l }
    out += Handle(HandleKind.ROTATE, 0, topMid + dir * rotateGap)
    for (i in 0 until 4) out += Handle(HandleKind.CORNER, i, c[i])
    out += Handle(HandleKind.EDGE_Y, 0, (c[0] + c[1]) / 2f)
    out += Handle(HandleKind.EDGE_X, 1, (c[1] + c[2]) / 2f)
    out += Handle(HandleKind.EDGE_Y, 2, (c[2] + c[3]) / 2f)
    out += Handle(HandleKind.EDGE_X, 3, (c[3] + c[0]) / 2f)
    val a = item.layer.transform.anchor.valueAt(item.localTimeUs, Vec2Space)
    val ap = item.matrix.map(a.x * item.layer.size.x, a.y * item.layer.size.y)
    out += Handle(HandleKind.ANCHOR, 0, view.toView(Offset(ap.x, ap.y)))
    return out
}

private fun hitLayer(items: List<RenderItem>, viewPoint: Offset, view: ViewMap, project: Project): RenderItem? {
    val p = view.toCanvas(viewPoint)
    for (item in items.asReversed()) {
        if (item.layer.locked || item.layer.hidden) continue
        if (item.content is app.dinduy.frame.model.ResolvedContent.Adjustment) continue
        val inv = item.matrix.inverse() ?: continue
        val l = inv.map(p.x, p.y)
        if (l.x >= 0f && l.y >= 0f && l.x <= item.layer.size.x && l.y <= item.layer.size.y) return item
    }
    return null
}

/** Affine of the layer's container: items carry (container * own * anchor shift), so we peel the layer's own part off. */
private fun containerBase(item: RenderItem): Affine {
    val own = FrameEvaluator.ownFrame(item.layer, item.localTimeUs)
    val a = item.layer.transform.anchor.valueAt(item.localTimeUs, Vec2Space)
    val frame = item.matrix * Affine.translate(a.x * item.layer.size.x, a.y * item.layer.size.y)
    val ownInv = own.inverse() ?: return Affine.IDENTITY
    return frame * ownInv
}

private fun linearInverseDelta(base: Affine, dx: Float, dy: Float): Vec2 {
    val inv = base.inverse() ?: return Vec2(dx, dy)
    return Vec2(inv.a * dx + inv.c * dy, inv.b * dx + inv.d * dy)
}

private fun startOf(project: Project, item: RenderItem): Start {
    val l = item.layer
    val local = item.localTimeUs
    return Start(
        l, local,
        l.transform.position.valueAt(local, Vec2Space), l.transform.scale.valueAt(local, Vec2Space),
        l.transform.rotation.valueAt(local, FloatSpace), l.transform.anchor.valueAt(local, Vec2Space), containerBase(item),
    )
}

// ---------------------------------------------------------------------------------------------- editing

private fun applyStarts(vm: EditorViewModel, starts: List<Start>, recording: Boolean, f: (Start) -> Triple<Vec2?, Vec2?, Float?>) {
    val ids = starts.map { it.layer.id }.toSet()
    val results = starts.associate { it.layer.id to f(it) }
    vm.editLayers("transform", ids) { l, local ->
        val r = results[l.id] ?: return@editLayers l
        val t = l.transform
        val lt = local.coerceIn(0L, l.durationUs)
        l.copy(
            transform = t.copy(
                position = r.first?.let { t.position.editedAt(lt, it, vm.forceKey) } ?: t.position,
                scale = r.second?.let { t.scale.editedAt(lt, it, vm.forceKey) } ?: t.scale,
                rotation = r.third?.let { t.rotation.editedAt(lt, it, vm.forceKey) } ?: t.rotation,
            ),
        )
    }
    if (recording) {
        val first = results.values.firstOrNull()
        if (first != null) vm.recordSample(first.first, first.second, first.third)
    }
}

private fun guideCandidates(items: List<RenderItem>, exclude: Set<String>, cw: Float, ch: Float): Pair<List<Float>, List<Float>> {
    val xs = arrayListOf(0f, cw / 2f, cw)
    val ys = arrayListOf(0f, ch / 2f, ch)
    for (it in items) {
        if (it.layer.id in exclude || it.content is app.dinduy.frame.model.ResolvedContent.Adjustment) continue
        val c = corners(it)
        xs += c.minOf { p -> p.x }; xs += c.maxOf { p -> p.x }; xs += c.map { p -> p.x }.average().toFloat()
        ys += c.minOf { p -> p.y }; ys += c.maxOf { p -> p.y }; ys += c.map { p -> p.y }.average().toFloat()
    }
    return xs to ys
}

private suspend fun AwaitPointerEventScope.moveDrag(
    vm: EditorViewModel, haptics: Haptics, snapping: Boolean, down: PointerInputChange, ids: Set<String>,
    items: List<RenderItem>, project: Project, view: ViewMap, t: TimeUs, recording: Boolean, onGuides: (List<Pair<Boolean, Float>>) -> Unit,
) {
    val movingItems = items.filter { it.layer.id in ids }
    val starts = movingItems.map { startOf(project, it) }
    val allCorners = movingItems.flatMap { corners(it) }
    val minX = allCorners.minOf { it.x }; val maxX = allCorners.maxOf { it.x }
    val minY = allCorners.minOf { it.y }; val maxY = allCorners.maxOf { it.y }
    val (xs, ys) = guideCandidates(items, ids, view.cw, view.ch)
    val threshold = 8f / view.scale
    if (!recording) vm.beginEdit("move")
    var lastGuideKey = ""
    var last = down.position
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == down.id } ?: break
        if (!c.pressed) break
        c.consume()
        var dx = (c.position.x - down.position.x) / view.scale
        var dy = (c.position.y - down.position.y) / view.scale
        val g = ArrayList<Pair<Boolean, Float>>()
        if (snapping) {
            Snapping.snapBox(minX + dx, maxX + dx, xs, threshold)?.let { (d, guide) -> dx += d; g += true to guide }
            Snapping.snapBox(minY + dy, maxY + dy, ys, threshold)?.let { (d, guide) -> dy += d; g += false to guide }
        }
        val key = g.joinToString { "${it.first}:${it.second}" }
        if (key != lastGuideKey) { if (g.isNotEmpty()) haptics.perform(HapticKind.SNAP); lastGuideKey = key }
        onGuides(g)
        applyStarts(vm, starts, recording) { s ->
            val d = linearInverseDelta(s.base, dx, dy)
            Triple(Vec2(s.pos.x + d.x, s.pos.y + d.y), null, null)
        }
        last = c.position
    }
    if (!recording) vm.endEdit()
    @Suppress("UNUSED_VARIABLE") val unused = last
}

private suspend fun AwaitPointerEventScope.handleDrag(
    vm: EditorViewModel, haptics: Haptics, snapping: Boolean, down: PointerInputChange, handle: Handle, item: RenderItem,
    ids: Set<String>, project: Project, view: ViewMap, t: TimeUs, recording: Boolean,
    onGuides: (List<Pair<Boolean, Float>>) -> Unit, onReadout: (String?) -> Unit,
) {
    haptics.perform(HapticKind.START)
    val start = startOf(project, item)
    val a = start.anchor
    val anchorWorldCanvas = item.matrix.map(a.x * item.layer.size.x, a.y * item.layer.size.y).let { Offset(it.x, it.y) }
    val anchorView = view.toView(anchorWorldCanvas)
    val startAngle = atan2(down.position.y - anchorView.y, down.position.x - anchorView.x)
    val startDist = max(1f, (down.position - anchorView).getDistance())
    val w = item.layer.size.x
    val h = item.layer.size.y
    // Layer axes in canvas space (for edge handles).
    val axisX = item.matrix.map(1f, 0f).let { Offset(it.x - item.matrix.tx, it.y - item.matrix.ty) }
    val axisY = item.matrix.map(0f, 1f).let { Offset(it.x - item.matrix.tx, it.y - item.matrix.ty) }
    val ax = axisX / max(0.0001f, axisX.getDistance())
    val ay = axisY / max(0.0001f, axisY.getDistance())
    if (!recording) vm.beginEdit("transform")
    var lastSnapped = false
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == down.id } ?: break
        if (!c.pressed) break
        c.consume()
        when (handle.kind) {
            HandleKind.ROTATE -> {
                val ang = atan2(c.position.y - anchorView.y, c.position.x - anchorView.x)
                var deg = start.rot + Math.toDegrees((ang - startAngle).toDouble()).toFloat()
                if (snapping) {
                    val s = Snapping.snapAngle(deg, 45f, 4f)
                    if (s.snapped && !lastSnapped) haptics.perform(HapticKind.SNAP)
                    lastSnapped = s.snapped
                    deg = s.value
                }
                onReadout(String.format(java.util.Locale.US, "%.0f°", deg))
                applyStarts(vm, listOf(start), recording) { Triple(null, null, deg) }
            }
            HandleKind.CORNER -> {
                var f = (c.position - anchorView).getDistance() / startDist
                if (snapping) {
                    val s = Snapping.snap(f, listOf(1f), 0.03f)
                    if (s.snapped && !lastSnapped) haptics.perform(HapticKind.SNAP)
                    lastSnapped = s.snapped
                    f = s.value
                }
                onReadout("${(start.scale.x * f * 100).toInt()}%")
                applyStarts(vm, listOf(start), recording) { Triple(null, Vec2(start.scale.x * f, start.scale.y * f), null) }
            }
            HandleKind.EDGE_X, HandleKind.EDGE_Y -> {
                val delta = view.toCanvas(c.position) - view.toCanvas(down.position)
                val axis = if (handle.kind == HandleKind.EDGE_X) ax else ay
                val along = delta.x * axis.x + delta.y * axis.y
                val sign = when {
                    handle.kind == HandleKind.EDGE_Y && handle.index == 0 -> -1f
                    handle.kind == HandleKind.EDGE_Y && handle.index == 2 -> 1f
                    handle.kind == HandleKind.EDGE_X && handle.index == 1 -> 1f
                    else -> -1f
                }
                val sizePx = if (handle.kind == HandleKind.EDGE_X) w * start.scale.x else h * start.scale.y
                val k = ((sizePx + along * sign * 2f) / sizePx).coerceAtLeast(0.02f)
                val ns = if (handle.kind == HandleKind.EDGE_X) Vec2(start.scale.x * k, start.scale.y) else Vec2(start.scale.x, start.scale.y * k)
                onReadout("${(ns.x * 100).toInt()}% × ${(ns.y * 100).toInt()}%")
                applyStarts(vm, listOf(start), recording) { Triple(null, ns, null) }
            }
            HandleKind.ANCHOR -> {
                val canvasPt = view.toCanvas(c.position)
                val inv = item.matrix.inverse()
                if (inv != null) {
                    val local = inv.map(canvasPt.x, canvasPt.y)
                    val newAnchor = Vec2((local.x / w).coerceIn(-1f, 2f), (local.y / h).coerceIn(-1f, 2f))
                    val own = FrameEvaluator.ownFrame(item.layer, item.localTimeUs)
                    val dA = Vec2((newAnchor.x - start.anchor.x) * w, (newAnchor.y - start.anchor.y) * h)
                    val shift = Vec2(own.a * dA.x + own.c * dA.y, own.b * dA.x + own.d * dA.y)
                    val ids2 = setOf(item.layer.id)
                    vm.editLayers("anchor", ids2) { l, lt ->
                        val tt = l.transform
                        val ltc = lt.coerceIn(0L, l.durationUs)
                        l.copy(transform = tt.copy(
                            anchor = tt.anchor.editedAt(ltc, newAnchor, vm.forceKey),
                            position = tt.position.editedAt(ltc, Vec2(start.pos.x + shift.x, start.pos.y + shift.y), vm.forceKey),
                        ))
                    }
                }
            }
        }
    }
    onReadout(null)
    if (!recording) vm.endEdit()
    haptics.perform(HapticKind.END)
    @Suppress("UNUSED_VARIABLE") val unused = ids
}

private suspend fun AwaitPointerEventScope.pathDotDrag(vm: EditorViewModel, haptics: Haptics, down: PointerInputChange, layerId: String, index: Int, view: ViewMap) {
    haptics.perform(HapticKind.START)
    vm.beginEdit("move_motion_path")
    while (true) {
        val e = awaitPointerEvent()
        val c = e.changes.firstOrNull { it.id == down.id } ?: break
        if (!c.pressed) break
        c.consume()
        val p = view.toCanvas(c.position)
        vm.editLayers("move_motion_path", setOf(layerId)) { l, _ ->
            val prop = l.transform.position
            val kf = prop.keyframes.getOrNull(index) ?: return@editLayers l
            l.copy(transform = l.transform.copy(position = prop.withKeyframe(kf.timeUs, Vec2(p.x, p.y))))
        }
    }
    vm.endEdit()
    haptics.perform(HapticKind.END)
}

private suspend fun AwaitPointerEventScope.twoFingerGesture(
    vm: EditorViewModel, first: PointerInputChange, transformLayer: Boolean, items: List<RenderItem>, ids: Set<String>,
    project: Project, view: ViewMap, t: TimeUs, recording: Boolean, snapping: Boolean, haptics: Haptics,
) {
    val movingItems = items.filter { it.layer.id in ids }
    val starts = movingItems.map { startOf(project, it) }
    var initial: Pair<Offset, Offset>? = null
    var viewStartZoom = view.zoom
    var viewStartPan = view.pan
    var began = false
    var lastSnapped = false
    while (true) {
        val e = awaitPointerEvent()
        val pressed = e.changes.filter { it.pressed }
        if (pressed.isEmpty()) break
        if (pressed.size < 2) continue
        val a = pressed[0].position
        val b = pressed[1].position
        if (initial == null) { initial = a to b }
        val (a0, b0) = initial
        val center0 = (a0 + b0) / 2f
        val center = (a + b) / 2f
        val dist0 = max(1f, (a0 - b0).getDistance())
        val dist = max(1f, (a - b).getDistance())
        val ang0 = atan2(b0.y - a0.y, b0.x - a0.x)
        val ang = atan2(b.y - a.y, b.x - a.x)
        if (transformLayer && starts.isNotEmpty()) {
            if (!began) { if (!recording) vm.beginEdit("transform"); began = true }
            val f = dist / dist0
            var dRot = Math.toDegrees((ang - ang0).toDouble()).toFloat()
            val dx = (center.x - center0.x) / view.scale
            val dy = (center.y - center0.y) / view.scale
            applyStarts(vm, starts, recording) { s ->
                var rot = s.rot + dRot
                if (snapping) {
                    val sn = Snapping.snapAngle(rot, 45f, 3f)
                    if (sn.snapped && !lastSnapped) haptics.perform(HapticKind.SNAP)
                    lastSnapped = sn.snapped
                    rot = sn.value
                }
                val d = linearInverseDelta(s.base, dx, dy)
                Triple(Vec2(s.pos.x + d.x, s.pos.y + d.y), Vec2(s.scale.x * f, s.scale.y * f), rot)
            }
            dRot += 0f
        } else {
            val z = (viewStartZoom * dist / dist0).coerceIn(0.4f, 8f)
            vm.setCanvasView(z, Vec2(viewStartPan.x + (center.x - center0.x), viewStartPan.y + (center.y - center0.y)))
        }
        e.changes.forEach { it.consume() }
    }
    if (began && !recording) vm.endEdit()
    @Suppress("UNUSED_VARIABLE") val unused = first
}

// ---------------------------------------------------------------------------------------------- motion path

private fun motionPathDots(layer: Layer, absStartUs: TimeUs, view: ViewMap): List<Pair<Int, Offset>> {
    if (layer.parentId != null) return emptyList()
    return layer.transform.position.keyframes.mapIndexed { i, k -> i to view.toView(Offset(k.value.x, k.value.y)) }
}

// ---------------------------------------------------------------------------------------------- drawing

private fun DrawScope.drawSelection(item: RenderItem, view: ViewMap, color: Color, handleR: Float, rotateGap: Float, withHandles: Boolean, snapping: Boolean, density: Float) {
    val c = corners(item).map { view.toView(it) }
    val path = Path().apply { moveTo(c[0].x, c[0].y); lineTo(c[1].x, c[1].y); lineTo(c[2].x, c[2].y); lineTo(c[3].x, c[3].y); close() }
    drawPath(path, color, style = Stroke(2f * density))
    if (!withHandles || item.layer.locked) return
    val hs = handlesOf(item, view, rotateGap)
    val topMid = (c[0] + c[1]) / 2f
    val rot = hs.first { it.kind == HandleKind.ROTATE }.pos
    drawLine(color, topMid, rot, 1.5f * density)
    for (h in hs) {
        when (h.kind) {
            HandleKind.ROTATE -> { drawCircle(Color.White, handleR * 1.2f, h.pos); drawCircle(color, handleR * 1.2f, h.pos, style = Stroke(2f * density)) }
            HandleKind.CORNER -> { drawCircle(Color.White, handleR, h.pos); drawCircle(color, handleR, h.pos, style = Stroke(2.5f * density)) }
            HandleKind.EDGE_X, HandleKind.EDGE_Y -> drawRoundRect(Color.White, h.pos - Offset(handleR * 0.7f, handleR * 0.7f), Size(handleR * 1.4f, handleR * 1.4f), androidx.compose.ui.geometry.CornerRadius(handleR * 0.4f))
            HandleKind.ANCHOR -> {
                drawCircle(color, handleR * 0.55f, h.pos)
                drawLine(color, h.pos - Offset(handleR * 1.3f, 0f), h.pos + Offset(handleR * 1.3f, 0f), 1.5f * density)
                drawLine(color, h.pos - Offset(0f, handleR * 1.3f), h.pos + Offset(0f, handleR * 1.3f), 1.5f * density)
            }
        }
    }
}

private fun DrawScope.drawGrid(view: ViewMap, color: Color) {
    var step = 100f
    while (step * view.scale < 28f) step *= 2f
    var x = 0f
    while (x <= view.cw) { val p = view.toView(Offset(x, 0f)); drawLine(color, p, view.toView(Offset(x, view.ch)).copy(x = p.x), 1f); x += step }
    var y = 0f
    while (y <= view.ch) { val p = view.toView(Offset(0f, y)); drawLine(color, p, view.toView(Offset(view.cw, y)).copy(y = p.y), 1f); y += step }
}

private fun DrawScope.drawSafeArea(view: ViewMap, color: Color) {
    for (inset in listOf(0.05f, 0.1f)) {
        val a = view.toView(Offset(view.cw * inset, view.ch * inset))
        val b = view.toView(Offset(view.cw * (1 - inset), view.ch * (1 - inset)))
        drawRect(color, a, Size(b.x - a.x, b.y - a.y), style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
    }
}

private fun DrawScope.drawRulers(view: ViewMap, ink: Color, bg: Color, density: Float) {
    val rect = view.canvasRectInView()
    val band = 16f * density
    drawRect(bg, Offset(rect.left, rect.top - band), Size(rect.width, band))
    drawRect(bg, Offset(rect.left - band, rect.top), Size(band, rect.height))
    var step = 50f
    while (step * view.scale < 40f) step *= 2f
    val paint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply { textSize = 9f * density; color = ink.toArgb() }
    var v = 0f
    while (v <= view.cw) {
        val p = view.toView(Offset(v, 0f))
        drawLine(ink, Offset(p.x, rect.top - band * 0.45f), Offset(p.x, rect.top), 1f)
        drawIntoCanvas { it.nativeCanvas.drawText(v.toInt().toString(), p.x + 2f, rect.top - band * 0.5f, paint) }
        v += step
    }
    v = 0f
    while (v <= view.ch) {
        val p = view.toView(Offset(0f, v))
        drawLine(ink, Offset(rect.left - band * 0.45f, p.y), Offset(rect.left, p.y), 1f)
        drawIntoCanvas { it.nativeCanvas.drawText(v.toInt().toString(), rect.left - band, p.y - 2f, paint) }
        v += step
    }
}

private fun DrawScope.drawMotionPath(layer: Layer, absStartUs: TimeUs, now: TimeUs, view: ViewMap, color: Color, density: Float) {
    val prop = layer.transform.position
    if (!prop.isAnimated || layer.parentId != null) return
    val path = Path()
    val steps = 60
    for (i in 0..steps) {
        val lt = layer.durationUs * i / steps
        val v = prop.valueAt(lt, Vec2Space)
        val p = view.toView(Offset(v.x, v.y))
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    drawPath(path, color, style = Stroke(2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
    for (k in prop.keyframes) {
        val p = view.toView(Offset(k.value.x, k.value.y))
        val d = Path().apply { moveTo(p.x, p.y - 9f * density); lineTo(p.x + 9f * density, p.y); lineTo(p.x, p.y + 9f * density); lineTo(p.x - 9f * density, p.y); close() }
        drawPath(d, color)
        drawPath(d, Color.White, style = Stroke(1.5f * density))
    }
}

private fun DrawScope.drawOnion(project: Project, ids: Set<String>, t: TimeUs, view: ViewMap, base: Color) {
    val step = 200_000L
    for (k in listOf(-3, -2, -1, 1, 2, 3)) {
        val tt = t + k * step
        if (tt < 0 || tt >= project.durationUs) continue
        val items = FrameEvaluator.evaluate(project, tt).items.filter { it.layer.id in ids }
        val color = if (k < 0) Color(0xFF42A5F5) else Color(0xFFFFA726)
        val alpha = 0.55f / abs(k)
        for (item in items) {
            val c = corners(item).map { view.toView(it) }
            val path = Path().apply { moveTo(c[0].x, c[0].y); lineTo(c[1].x, c[1].y); lineTo(c[2].x, c[2].y); lineTo(c[3].x, c[3].y); close() }
            drawPath(path, color.copy(alpha = alpha), style = Stroke(2f))
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = base
}
