package app.dinduy.frame.timeline

import android.graphics.Paint as NativePaint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.Marker
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.Snapping
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.Haptics
import app.dinduy.frame.ui.KeyframeYellow
import app.dinduy.frame.ui.rememberHaptics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Formats a time as m:ss, or m:ss:ff (frames) when zoomed in far enough. */
fun formatTimecode(us: TimeUs, fps: Int, withFrames: Boolean): String {
    val total = max(0L, us)
    val sec = total / 1_000_000L
    val m = sec / 60
    val s = sec % 60
    return if (withFrames) {
        val f = ((total % 1_000_000L) * fps / 1_000_000L).toInt()
        String.format(java.util.Locale.US, "%d:%02d:%02d", m, s, f)
    } else String.format(java.util.Locale.US, "%d:%02d", m, s)
}

private sealed interface Hit {
    data object Ruler : Hit
    data class Clip(val row: TimelineRow) : Hit
    data class TrimStart(val row: TimelineRow) : Hit
    data class TrimEnd(val row: TimelineRow) : Hit
    data class Keyframe(val row: TimelineRow, val id: String, val timeUs: TimeUs) : Hit
    data class MarkerHit(val id: String) : Hit
    data object Empty : Hit
}

/**
 * The timeline: ruler with timecode, playhead, clips with thumbnails and waveforms, Motion point rows,
 * markers, snapping with haptics, pinch zoom down to single frames, and drag gestures that never fight each other:
 * ruler = scrub, handle = trim, selected clip = move, Motion point = move in time, anything else = pan.
 */
@Composable
fun TimelineView(
    project: Project,
    rows: List<TimelineRow>,
    selection: Set<String>,
    keyframeSelection: Set<String>,
    multiSelect: Boolean,
    playheadUs: () -> TimeUs,
    state: TimelineState,
    media: TimelineMedia,
    actions: TimelineActions,
    followPlayhead: Boolean,
    modifier: Modifier = Modifier,
    /** CapCut style: the playhead stays in the middle and the tracks slide under it. Dragging pans by seeking. */
    centerPlayhead: Boolean = false,
    describe: String = "",
) {
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val lockPainter = rememberVectorPainter(Icons.Rounded.Lock)
    val rowsState by rememberUpdatedState(rows)
    val selectionState by rememberUpdatedState(selection)
    val kfSelectionState by rememberUpdatedState(keyframeSelection)
    val multiState by rememberUpdatedState(multiSelect)
    val projectState by rememberUpdatedState(project)
    val actionsState by rememberUpdatedState(actions)
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var snapGuideUs by remember { mutableStateOf<TimeUs?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }

    val rulerH = with(density) { 32.dp.toPx() }
    val rowH = with(density) { 56.dp.toPx() }
    val motionH = with(density) { 34.dp.toPx() }
    val handleW = with(density) { 24.dp.toPx() }
    val snapPx = with(density) { 10.dp.toPx() }
    val kfHit = with(density) { 20.dp.toPx() }
    val pad = with(density) { 3.dp.toPx() }
    val fps = project.canvas.fps
    val minPx = remember(viewport, project.durationUs) {
        if (viewport.width == 0) 20f else (viewport.width * 0.9f / (max(project.durationUs, 1_000_000L) / 1_000_000f)).coerceIn(8f, 400f)
    }
    val maxPx = fps * with(density) { 44.dp.toPx() }

    val rowTops = remember(rows, rowH, motionH) {
        val a = FloatArray(rows.size + 1)
        var y = 0f
        for ((i, r) in rows.withIndex()) { a[i] = y; y += if (r.kind == RowKind.LAYER) rowH else motionH }
        a[rows.size] = y
        a
    }
    val rowTopsNow by rememberUpdatedState(rowTops)
    val minPxNow by rememberUpdatedState(minPx)
    val maxPxNow by rememberUpdatedState(maxPx)

    fun clampScroll() {
        if (!centerPlayhead) state.scrollUs = state.scrollUs.coerceAtLeast(0L)
        val maxY = max(0f, rowTopsNow.last() - (viewport.height - rulerH) + rowH / 2)
        state.scrollY = state.scrollY.coerceIn(0f, maxY)
    }

    if (centerPlayhead) {
        LaunchedEffect(state, viewport) {
            snapshotFlow { Triple(playheadUs(), state.pxPerSecond, viewport.width) }.collect { (t, _, vw) ->
                if (vw > 0) state.scrollUs = t - ((vw / 2f) / state.pxPerUs).toLong()
            }
        }
    }
    if (followPlayhead && !centerPlayhead) {
        LaunchedEffect(state, viewport) {
            snapshotFlow { playheadUs() }.collect { t ->
                if (viewport.width > 0) state.ensureVisible(t, viewport.width.toFloat(), 120f)
            }
        }
    }

    fun hitTest(pos: Offset): Hit {
        if (pos.y < rulerH) {
            for (m in projectState.markers) if (abs(state.timeToX(m.timeUs) - pos.x) < kfHit * 0.7f) return Hit.MarkerHit(m.id)
            return Hit.Ruler
        }
        val y = pos.y - rulerH + state.scrollY
        val tops = rowTopsNow
        if (rowsState.isEmpty() || y < 0f || y >= tops.last()) return Hit.Empty
        var idx = tops.binarySearch(y).let { if (it >= 0) it else -it - 2 }
        idx = idx.coerceIn(0, rowsState.size - 1)
        val row = rowsState.getOrNull(idx) ?: return Hit.Empty
        if (row.kind == RowKind.MOTION) {
            val centerY = tops[idx] + motionH / 2
            if (abs(y - centerY) <= motionH / 2 + 4f) {
                row.track?.keyframes?.forEach { k ->
                    if (abs(state.timeToX(row.absStartUs + k.timeUs) - pos.x) <= kfHit) return Hit.Keyframe(row, k.id, row.absStartUs + k.timeUs)
                }
            }
            return Hit.Empty
        }
        val x0 = state.timeToX(row.absStartUs)
        val x1 = state.timeToX(row.absEndUs)
        if (pos.x < x0 || pos.x > x1) return Hit.Empty
        val selected = row.layer.id in selectionState
        if (selected && !row.layer.locked) {
            val hw = min(handleW, (x1 - x0) / 3f)
            if (pos.x <= x0 + hw) return Hit.TrimStart(row)
            if (pos.x >= x1 - hw) return Hit.TrimEnd(row)
        }
        return Hit.Clip(row)
    }

    fun snapCandidates(exclude: Set<String>, extra: Collection<TimeUs> = emptyList()): List<TimeUs> {
        val c = ArrayList<TimeUs>()
        c += 0L
        c += playheadUs()
        for (r in rowsState) if (r.kind == RowKind.LAYER && r.layer.id !in exclude) { c += r.absStartUs; c += r.absEndUs }
        for (m in projectState.markers) c += m.timeUs
        c += extra
        return c
    }

    fun announceSnap(h: Haptics, t: TimeUs?) {
        if (t != null && t != snapGuideUs) h.perform(HapticKind.SNAP)
        snapGuideUs = t
    }

    val thresholdUs = { (snapPx / state.pxPerUs).toLong() }

    /** Reads pointer events until all pointers are up, calling [onMove] with the total offset from the touch-down position. */
    suspend fun AwaitPointerEventScope.drag(down: PointerInputChange, onMove: (Offset, Offset) -> Unit): Boolean {
        var last = down.position
        while (true) {
            val e = awaitPointerEvent()
            val c = e.changes.firstOrNull { it.id == down.id } ?: return false
            if (!c.pressed) return true
            val delta = c.position - last
            last = c.position
            c.consume()
            onMove(c.position - down.position, delta)
        }
    }

    Canvas(
        modifier
            .fillMaxSize()
            .semantics { if (describe.isNotEmpty()) contentDescription = describe }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    flingJob?.cancel()
                    val h = hitTest(down.position)
                    val slop = viewConfiguration.touchSlop
                    val longMs = viewConfiguration.longPressTimeoutMillis

                    // Ruler: scrub immediately.
                    if (h is Hit.Ruler && !centerPlayhead) {
                        actionsState.onSeek(state.xToTime(down.position.x))
                        drag(down) { total, _ -> actionsState.onSeek(state.xToTime(down.position.x + total.x)) }
                        return@awaitEachGesture
                    }
                    if (h is Hit.MarkerHit) {
                        actionsState.onBeginEdit("move_marker")
                        val m0 = projectState.markers.firstOrNull { it.id == h.id }?.timeUs ?: 0L
                        drag(down) { total, _ ->
                            val raw = m0 + (total.x / state.pxPerUs).toLong()
                            val snapped = Snapping.snapTime(raw, snapCandidates(emptySet()) , thresholdUs()) ?: raw
                            announceSnap(haptics, if (snapped != raw) snapped else null)
                            actionsState.onMoveMarker(h.id, snapped)
                        }
                        snapGuideUs = null
                        actionsState.onEndEdit()
                        return@awaitEachGesture
                    }

                    // Trim handles: edit at once.
                    if (h is Hit.TrimStart || h is Hit.TrimEnd) {
                        val row = if (h is Hit.TrimStart) h.row else (h as Hit.TrimEnd).row
                        val isStart = h is Hit.TrimStart
                        haptics.perform(HapticKind.START)
                        actionsState.onBeginEdit("trim")
                        val startEdge = if (isStart) row.absStartUs else row.absEndUs
                        drag(down) { total, _ ->
                            val raw = startEdge + (total.x / state.pxPerUs).toLong()
                            val cands = snapCandidates(setOf(row.layer.id))
                            val snapped = Snapping.snapTime(raw, cands, thresholdUs())
                            announceSnap(haptics, snapped)
                            val target = (snapped ?: raw) - row.containerStartUs
                            if (isStart) actionsState.onTrimStart(row.layer.id, target) else actionsState.onTrimEnd(row.layer.id, target)
                        }
                        snapGuideUs = null
                        haptics.perform(HapticKind.END)
                        actionsState.onEndEdit()
                        return@awaitEachGesture
                    }

                    // Motion point: tap selects, long press multi-selects, drag moves in time.
                    if (h is Hit.Keyframe) {
                        val row = h.row
                        val ids = kfSelectionState
                        var moving = false
                        val result = withTimeoutOrNull(longMs) {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "lost"
                                if (!c.pressed) return@withTimeoutOrNull "tap"
                                if ((c.position - down.position).getDistance() > slop) return@withTimeoutOrNull "move"
                            }
                        }
                        when (result) {
                            "tap" -> actionsState.onSelectKeyframe(row.layer.id, h.id, multiState)
                            null -> { haptics.perform(HapticKind.START); actionsState.onSelectKeyframe(row.layer.id, h.id, true); drag(down) { _, _ -> } }
                            "move" -> {
                                if (h.id !in ids) actionsState.onSelectKeyframe(row.layer.id, h.id, false)
                                moving = true
                            }
                        }
                        if (moving) {
                            actionsState.onBeginEdit("move_keyframes")
                            val moveIds = if (h.id in ids) ids else setOf(h.id)
                            drag(down) { total, _ ->
                                var delta = (total.x / state.pxPerUs).toLong()
                                val target = h.timeUs + delta
                                val cands = listOf(playheadUs()) + (row.track?.keyframes?.filter { it.id !in moveIds }?.map { row.absStartUs + it.timeUs } ?: emptyList()) + listOf(row.absStartUs)
                                val snapped = Snapping.snapTime(target, cands, thresholdUs())
                                announceSnap(haptics, snapped)
                                if (snapped != null) delta = snapped - h.timeUs
                                actionsState.onMoveKeyframes(row.layer.id, moveIds, delta)
                            }
                            snapGuideUs = null
                            actionsState.onEndEdit()
                        }
                        return@awaitEachGesture
                    }

                    // Clip or empty space.
                    val clipRow = (h as? Hit.Clip)?.row
                    val alreadySelected = clipRow != null && clipRow.layer.id in selectionState
                    // Wait for tap, long press, move or a second finger.
                    var phase = "pending"
                    val panOnly = centerPlayhead && h is Hit.Ruler
                    val waited = if (panOnly) "move" else withTimeoutOrNull(longMs) {
                        while (true) {
                            val e = awaitPointerEvent()
                            if (e.changes.count { it.pressed } >= 2) return@withTimeoutOrNull "pinch"
                            val c = e.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull "lost"
                            if (!c.pressed) return@withTimeoutOrNull "tap"
                            if ((c.position - down.position).getDistance() > slop) return@withTimeoutOrNull "move"
                        }
                    }
                    phase = (waited as? String) ?: "long"
                    when (phase) {
                        "tap" -> {
                            if (clipRow != null) actionsState.onSelectLayer(clipRow.layer.id, multiState)
                            else actionsState.onClearSelection()
                            return@awaitEachGesture
                        }
                        "lost" -> return@awaitEachGesture
                        "pinch" -> { pinchLoop(down, state, minPxNow, maxPxNow, actionsState, if (centerPlayhead) viewport.width / 2f else null); return@awaitEachGesture }
                    }
                    val startsMove = clipRow != null && !clipRow.layer.locked && (phase == "long" || (phase == "move" && alreadySelected))
                    if (startsMove) {
                        val row = clipRow!!
                        if (phase == "long") { haptics.perform(HapticKind.START); if (!alreadySelected) actionsState.onSelectLayer(row.layer.id, multiState) }
                        val moveIds: Set<String> = if (alreadySelected || multiState) (selectionState + row.layer.id) else setOf(row.layer.id)
                        val movingRows = rowsState.filter { it.kind == RowKind.LAYER && it.layer.id in moveIds }
                        val minStart = movingRows.minOfOrNull { it.absStartUs } ?: row.absStartUs
                        val maxEnd = movingRows.maxOfOrNull { it.absEndUs } ?: row.absEndUs
                        actionsState.onBeginEdit("move")
                        val topLevel = row.depth == 0
                        drag(down) { total, _ ->
                            var delta = (total.x / state.pxPerUs).toLong()
                            if (minStart + delta < 0) delta = -minStart
                            val cands = snapCandidates(moveIds)
                            val snap = Snapping.snapSpan(minStart + delta, maxEnd - minStart, cands, thresholdUs())
                            val guide = snap?.let { sn -> val s0 = minStart + delta + sn; if (cands.contains(s0)) s0 else maxEnd + delta + sn }
                            announceSnap(haptics, guide)
                            if (snap != null) delta += snap
                            val laneDelta = if (!topLevel) 0 else laneDeltaFor(row, down.position.y + total.y, rowsState, rowTopsNow, rulerH, state.scrollY)
                            actionsState.onMoveLayers(moveIds, delta, laneDelta)
                            // Auto-scroll near the edges.
                            val x = down.position.x + total.x
                            val edge = with(density) { 48.dp.toPx() }
                            if (!centerPlayhead) {
                                if (x < edge) state.scrollUs = (state.scrollUs - (14f / state.pxPerUs).toLong()).coerceAtLeast(0L)
                                else if (x > size.width - edge) state.scrollUs += (14f / state.pxPerUs).toLong()
                            }
                        }
                        snapGuideUs = null
                        haptics.perform(HapticKind.END)
                        actionsState.onEndEdit()
                        return@awaitEachGesture
                    }
                    // Pan with inertia.
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var lastPos = down.position
                    var pinched = false
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) { pinched = true; break }
                        val c = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        tracker.addPosition(c.uptimeMillis, c.position)
                        val d = c.position - lastPos
                        lastPos = c.position
                        c.consume()
                        if (centerPlayhead) {
                            actionsState.onSeek((playheadUs() - (d.x / state.pxPerUs).toLong()).coerceIn(0L, projectState.durationUs))
                        } else {
                            state.scrollUs = (state.scrollUs - (d.x / state.pxPerUs).toLong()).coerceAtLeast(0L)
                        }
                        if (!panOnly) state.scrollY -= d.y
                        clampScroll()
                    }
                    if (pinched) { pinchLoop(down, state, minPxNow, maxPxNow, actionsState, if (centerPlayhead) viewport.width / 2f else null); return@awaitEachGesture }
                    val v = tracker.calculateVelocity()
                    if (abs(v.x) > 300f) {
                        flingJob = scope.launch {
                            val startUs = if (centerPlayhead) playheadUs() else state.scrollUs
                            Animatable(0f).animateDecay(-v.x, exponentialDecay()) {
                                val target = startUs + (value / state.pxPerUs).toLong()
                                if (centerPlayhead) actionsState.onSeek(target.coerceIn(0L, projectState.durationUs))
                                else state.scrollUs = target.coerceAtLeast(0L)
                            }
                        }
                    }
                }
            },
    ) {
        if (viewport.width != size.width.toInt() || viewport.height != size.height.toInt()) {
            viewport = IntSize(size.width.toInt(), size.height.toInt())
        }
        @Suppress("UNUSED_VARIABLE") val mv = media.version
        drawTimeline(
            project = project, rows = rows, rowTops = rowTops, selection = selection, keyframeSelection = keyframeSelection,
            state = state, media = media, playheadUs = playheadUs(), snapGuideUs = snapGuideUs,
            rulerH = rulerH, rowH = rowH, motionH = motionH, pad = pad, handleW = handleW, density = density.density,
            cs = TimelineColors(
                background = cs.surfaceContainerLow, ruler = cs.surfaceContainer, rulerText = cs.onSurfaceVariant, tick = cs.outlineVariant,
                video = cs.primaryContainer, onVideo = cs.onPrimaryContainer, image = cs.secondaryContainer, onImage = cs.onSecondaryContainer,
                audio = cs.tertiaryContainer, onAudio = cs.onTertiaryContainer, generated = cs.surfaceContainerHighest, onGenerated = cs.onSurface,
                selected = cs.primary, playhead = if (centerPlayhead) cs.onSurface else cs.error, motionRow = cs.surfaceContainer, keyframe = KeyframeYellow, keyframeSelected = cs.primary,
                marker = cs.tertiary, snap = cs.primary,
            ),
            lockPainter = lockPainter,
        )
    }
}

/** Colors used by the timeline canvas. */
private class TimelineColors(
    val background: Color, val ruler: Color, val rulerText: Color, val tick: Color,
    val video: Color, val onVideo: Color, val image: Color, val onImage: Color, val audio: Color, val onAudio: Color,
    val generated: Color, val onGenerated: Color, val selected: Color, val playhead: Color,
    val motionRow: Color, val keyframe: Color, val keyframeSelected: Color, val marker: Color, val snap: Color,
)

private fun laneDeltaFor(row: TimelineRow, y: Float, rows: List<TimelineRow>, rowTops: FloatArray, rulerH: Float, scrollY: Float): Int {
    val cy = y - rulerH + scrollY
    val layerRows = rows.withIndex().filter { it.value.kind == RowKind.LAYER && it.value.depth == row.depth }
    if (layerRows.isEmpty()) return 0
    val first = layerRows.first()
    val last = layerRows.last()
    if (cy < rowTops[first.index]) return (first.value.layer.track - row.layer.track) + 1
    if (cy > rowTops[last.index + 1]) return (last.value.layer.track - row.layer.track) - 1
    val target = layerRows.firstOrNull { cy >= rowTops[it.index] && cy < rowTops[it.index + 1] } ?: return 0
    return target.value.layer.track - row.layer.track
}

private suspend fun AwaitPointerEventScope.pinchLoop(
    first: PointerInputChange,
    state: TimelineState,
    minPx: Float,
    maxPx: Float,
    actions: TimelineActions,
    focusX: Float? = null,
) {
    var lastDist = 0f
    while (true) {
        val e = awaitPointerEvent()
        val pressed = e.changes.filter { it.pressed }
        if (pressed.isEmpty()) return
        if (pressed.size >= 2) {
            val a = pressed[0].position
            val b = pressed[1].position
            val dist = (a - b).getDistance()
            if (lastDist > 0f && dist > 0f) {
                state.zoomAround(focusX ?: ((a.x + b.x) / 2f), dist / lastDist, minPx, maxPx)
                actions.onZoomChanged()
            }
            lastDist = dist
            e.changes.forEach { it.consume() }
        } else lastDist = 0f
    }
}

private fun DrawScope.drawTimeline(
    project: Project,
    rows: List<TimelineRow>,
    rowTops: FloatArray,
    selection: Set<String>,
    keyframeSelection: Set<String>,
    state: TimelineState,
    media: TimelineMedia,
    playheadUs: TimeUs,
    snapGuideUs: TimeUs?,
    rulerH: Float,
    rowH: Float,
    motionH: Float,
    pad: Float,
    handleW: Float,
    density: Float,
    cs: TimelineColors,
    lockPainter: androidx.compose.ui.graphics.painter.Painter,
) {
    val w = size.width
    val h = size.height
    drawRect(cs.background)
    val text = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply { textSize = 11f * density }
    val corner = 10f * density

    // Rows
    clipRect(0f, rulerH, w, h) {
        val firstVisibleY = state.scrollY
        val lastVisibleY = state.scrollY + (h - rulerH)
        for ((i, row) in rows.withIndex()) {
            val top = rowTops[i] - state.scrollY + rulerH
            val rh = if (row.kind == RowKind.LAYER) rowH else motionH
            if (rowTops[i] > lastVisibleY || rowTops[i] + rh < firstVisibleY) continue
            val x0 = state.timeToX(row.absStartUs)
            val x1 = state.timeToX(row.absEndUs)
            if (x1 < 0f || x0 > w) {
                if (row.kind == RowKind.LAYER) continue
            }
            when (row.kind) {
                RowKind.LAYER -> drawClip(row, x0, x1, top, rh, pad, corner, row.layer.id in selection, state, media, cs, text, density, lockPainter, handleW)
                RowKind.MOTION -> drawMotionRow(row, top, rh, state, keyframeSelection, cs, w)
            }
        }
    }

    // Ruler
    drawRect(cs.ruler, Offset.Zero, Size(w, rulerH))
    drawRuler(project.canvas.fps, state, w, rulerH, cs, text, density)
    for (m in project.markers) drawMarker(m, state, rulerH, cs)

    if (snapGuideUs != null) {
        val x = state.timeToX(snapGuideUs)
        drawLine(cs.snap, Offset(x, 0f), Offset(x, h), strokeWidth = 1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
    }

    // Playhead
    val px = state.timeToX(playheadUs)
    if (px >= -20f && px <= w + 20f) {
        drawLine(cs.playhead, Offset(px, 0f), Offset(px, h), strokeWidth = 2f * density)
        drawCircle(cs.playhead, 7f * density, Offset(px, rulerH / 2))
    }
}

private fun DrawScope.drawRuler(fps: Int, state: TimelineState, w: Float, rulerH: Float, cs: TimelineColors, text: NativePaint, density: Float) {
    val framePx = state.pxPerSecond / fps
    val withFrames = framePx >= 14f * density
    // Choose a tick step so labels are at least ~64dp apart.
    val steps = listOf(1.0 / fps, 2.0 / fps, 5.0 / fps, 10.0 / fps, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)
    val minLabelPx = 64f * density
    val stepSec = steps.firstOrNull { it * state.pxPerSecond >= minLabelPx } ?: 600.0
    val stepUs = (stepSec * 1_000_000.0).toLong().coerceAtLeast(1L)
    val startTick = (max(0L, state.scrollUs) / stepUs) * stepUs
    var t = startTick
    text.color = cs.rulerText.toArgb()
    val endUs = state.xToTime(w) + stepUs
    while (t <= endUs) {
        val x = state.timeToX(t)
        drawLine(cs.tick, Offset(x, rulerH * 0.55f), Offset(x, rulerH), strokeWidth = 1.5f)
        drawIntoCanvas { it.nativeCanvas.drawText(formatTimecode(t, fps, withFrames), x + 4f * density, rulerH * 0.5f, text) }
        // Minor ticks
        for (k in 1..3) {
            val mx = state.timeToX(t + stepUs * k / 4)
            drawLine(cs.tick, Offset(mx, rulerH * 0.8f), Offset(mx, rulerH), strokeWidth = 1f)
        }
        t += stepUs
    }
}

private fun DrawScope.drawMarker(m: Marker, state: TimelineState, rulerH: Float, cs: TimelineColors) {
    val x = state.timeToX(m.timeUs)
    val p = Path().apply { moveTo(x, rulerH); lineTo(x - 8f, rulerH - 12f); lineTo(x + 8f, rulerH - 12f); close() }
    drawPath(p, Color(m.colorArgb))
}

private fun DrawScope.drawMotionRow(row: TimelineRow, top: Float, rh: Float, state: TimelineState, selected: Set<String>, cs: TimelineColors, w: Float) {
    val cy = top + rh / 2
    val x0 = state.timeToX(row.absStartUs)
    val x1 = state.timeToX(row.absEndUs)
    drawRoundRect(cs.motionRow, Offset(x0, top + 4f), Size(max(0f, x1 - x0), rh - 8f), CornerRadius(12f))
    val kfs = row.track?.keyframes ?: return
    // The gap between two points is the curve segment: draw it so it reads as one thing, like CapCut.
    for (i in 0 until kfs.size - 1) {
        val a = state.timeToX(row.absStartUs + kfs[i].timeUs)
        val b = state.timeToX(row.absStartUs + kfs[i + 1].timeUs)
        if (b < -20f || a > w + 20f) continue
        drawLine(cs.keyframe.copy(alpha = 0.6f), Offset(a, cy), Offset(b, cy), strokeWidth = 5f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
    for (k in kfs) {
        val x = state.timeToX(row.absStartUs + k.timeUs)
        if (x < -20f || x > w + 20f) continue
        val sel = k.id in selected
        val r = if (sel) 15f else 12f
        val d = Path().apply { moveTo(x, cy - r); lineTo(x + r, cy); lineTo(x, cy + r); lineTo(x - r, cy); close() }
        drawPath(d, Color.Black.copy(alpha = 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(5f))
        drawPath(d, if (sel) cs.keyframeSelected else cs.keyframe)
    }
}

private fun DrawScope.drawClip(
    row: TimelineRow, x0: Float, x1: Float, top: Float, rh: Float, pad: Float, corner: Float, selected: Boolean,
    state: TimelineState, media: TimelineMedia, cs: TimelineColors, text: NativePaint, density: Float,
    lockPainter: androidx.compose.ui.graphics.painter.Painter, handleW: Float,
) {
    val layer = row.layer
    val indent = row.depth * 12f * density
    val left = x0 + indent * 0f
    val width = max(6f, x1 - left)
    val y = top + pad
    val hgt = rh - pad * 2
    val (bg, fg) = when (layer.content) {
        is LayerContent.Video -> cs.video to cs.onVideo
        is LayerContent.Image, is LayerContent.AnimatedImage -> cs.image to cs.onImage
        is LayerContent.Audio -> cs.audio to cs.onAudio
        else -> cs.generated to cs.onGenerated
    }
    val alpha = if (layer.hidden) 0.4f else 1f
    val clipPath = Path().apply { addRoundRect(RoundRect(left, y, left + width, y + hgt, CornerRadius(corner))) }
    drawPath(clipPath, bg.copy(alpha = alpha))
    clipPath(clipPath) {
        when (val c = layer.content) {
            is LayerContent.Video, is LayerContent.Image, is LayerContent.AnimatedImage -> {
                val tileW = hgt * 1.6f
                var tx = left
                val visibleStart = max(left, 0f)
                tx = left + floorDiv(visibleStart - left, tileW) * tileW
                while (tx < min(left + width, size.width)) {
                    val frac = ((tx - left) / width).coerceIn(0f, 1f)
                    val local = (layer.durationUs * frac).toLong()
                    val src = if (c is LayerContent.Video) layer.sourceTimeAt(local) else 0L
                    val img = media.thumbnail(layer, src)
                    if (img != null) {
                        drawImage(
                            img, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(img.width, img.height),
                            dstOffset = androidx.compose.ui.unit.IntOffset(tx.toInt(), y.toInt()), dstSize = androidx.compose.ui.unit.IntSize(tileW.toInt() + 1, hgt.toInt()),
                            alpha = 0.85f * alpha,
                        )
                    }
                    tx += tileW
                }
                drawRect(Color.Black.copy(alpha = 0.18f), Offset(left, y + hgt * 0.62f), Size(width, hgt * 0.38f))
            }
            is LayerContent.Audio -> drawWaveform(layer, left, width, y, hgt, state, media, fg.copy(alpha = 0.8f * alpha))
            else -> Unit
        }
        // Collapsed Motion point marks on the bottom edge.
        if (layer.hasKeyframes()) {
            val times = layer.keyframeTimes().sorted()
            val ky = y + hgt - 14f * density
            val kr = 8f * density
            if (times.size < 150) {
                for (i in 0 until times.size - 1) {
                    val a = max(state.timeToX(row.absStartUs + times[i]), left)
                    val b = min(state.timeToX(row.absStartUs + times[i + 1]), left + width)
                    if (b > a) drawLine(cs.keyframe.copy(alpha = 0.65f), Offset(a, ky), Offset(b, ky), strokeWidth = 3f * density, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                }
                for (t in times) {
                    val kx = state.timeToX(row.absStartUs + t)
                    if (kx < left || kx > left + width) continue
                    val d = Path().apply { moveTo(kx, ky - kr); lineTo(kx + kr, ky); lineTo(kx, ky + kr); lineTo(kx - kr, ky); close() }
                    drawPath(d, Color.Black.copy(alpha = 0.55f), style = androidx.compose.ui.graphics.drawscope.Stroke(2.2f * density))
                    drawPath(d, cs.keyframe)
                }
            }
        }
    }
    // Label
    text.color = fg.copy(alpha = alpha).toArgb()
    clipRect(left, y, left + width, y + hgt) {
        drawIntoCanvas { it.nativeCanvas.drawText(layer.name, max(left, 0f) + 10f * density + indent, y + 17f * density, text) }
    }
    if (layer.locked) {
        translate(left + width - 22f * density, y + 4f * density) {
            with(lockPainter) { draw(Size(14f * density, 14f * density), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(fg)) }
        }
    }
    if (selected) {
        drawPath(clipPath, cs.selected, style = Stroke(2.5f * density))
        if (!layer.locked) {
            val hw = min(handleW, width / 3f) * 0.35f
            val hh = hgt * 0.5f
            drawRoundRect(cs.selected, Offset(left + 3f * density, y + (hgt - hh) / 2), Size(hw, hh), CornerRadius(hw / 2))
            drawRoundRect(cs.selected, Offset(left + width - 3f * density - hw, y + (hgt - hh) / 2), Size(hw, hh), CornerRadius(hw / 2))
        }
    }
}

private fun floorDiv(a: Float, b: Float): Float = kotlin.math.floor(a / b)

private fun DrawScope.drawWaveform(layer: Layer, left: Float, width: Float, y: Float, hgt: Float, state: TimelineState, media: TimelineMedia, color: Color) {
    val peaks = media.waveform(layer) ?: return
    if (peaks.isEmpty()) return
    val mid = y + hgt / 2
    val bar = 3f
    var x = max(left, 0f)
    val end = min(left + width, size.width)
    while (x < end) {
        val local = ((x - left) / state.pxPerUs).toLong()
        val src = layer.sourceTimeAt(local)
        val idx = (src / 20_000L).toInt().coerceIn(0, peaks.size - 1)
        val a = peaks[idx] * hgt * 0.42f
        drawLine(color, Offset(x, mid - a), Offset(x, mid + a), strokeWidth = 2f)
        x += bar
    }
}
