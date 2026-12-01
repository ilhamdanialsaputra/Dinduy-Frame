package app.dinduy.frame.timeline

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import app.dinduy.frame.model.FrameEvaluator
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.LayerProperties
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.PropertyTrack
import app.dinduy.frame.model.TimeUs

enum class RowKind { LAYER, MOTION }

/**
 * One visible row. [containerStartUs] is the absolute project time at which the row's container starts
 * (0 for top level, the group's absolute start for children) so every row can draw in project time.
 */
data class TimelineRow(
    val kind: RowKind,
    val layer: Layer,
    val depth: Int,
    val containerStartUs: TimeUs,
    val track: PropertyTrack? = null,
) {
    val key: String get() = if (kind == RowKind.LAYER) layer.id else "${layer.id}#${track?.key}#${track?.effectId}"
    val absStartUs: TimeUs get() = containerStartUs + layer.startUs
    val absEndUs: TimeUs get() = containerStartUs + layer.endUs
}

/** Builds the visible rows: top layer first, optional group children, optional Motion point rows. */
object TimelineRows {
    fun build(project: Project, expandedGroups: Set<String>, expandedMotion: Set<String>): List<TimelineRow> {
        val out = ArrayList<TimelineRow>()
        fun walk(list: List<Layer>, depth: Int, containerStart: TimeUs) {
            for (layer in FrameEvaluator.drawOrder(list).asReversed()) {
                out += TimelineRow(RowKind.LAYER, layer, depth, containerStart)
                if (layer.id in expandedMotion) {
                    for (t in LayerProperties.tracks(layer)) out += TimelineRow(RowKind.MOTION, layer, depth, containerStart, t)
                }
                val c = layer.content
                if (c is LayerContent.Group && layer.id in expandedGroups) walk(c.children, depth + 1, containerStart + layer.startUs)
            }
        }
        walk(project.layers, 0, 0L)
        return out
    }
}

/** Scroll and zoom of the timeline. Reads inside draw scopes do not trigger recomposition. */
@Stable
class TimelineState(initialPxPerSecond: Float = 120f) {
    /** Project time at the left edge of the track area. */
    var scrollUs by mutableLongStateOf(0L)
    /** Rows scrolled off the top, in pixels. */
    var scrollY by mutableFloatStateOf(0f)
    var pxPerSecond by mutableFloatStateOf(initialPxPerSecond)

    val pxPerUs: Float get() = pxPerSecond / 1_000_000f

    fun timeToX(us: TimeUs): Float = (us - scrollUs) * pxPerUs
    fun xToTime(x: Float): TimeUs = scrollUs + (x / pxPerUs).toLong()

    /** Zooms around the pixel [focusX], keeping the time under the finger fixed. */
    fun zoomAround(focusX: Float, factor: Float, minPx: Float, maxPx: Float) {
        val focusTime = xToTime(focusX)
        pxPerSecond = (pxPerSecond * factor).coerceIn(minPx, maxPx)
        scrollUs = (focusTime - (focusX / pxPerUs).toLong()).coerceAtLeast(0L)
    }

    /** Scrolls so that [us] is visible with some margin, used while playing and by auto-scroll. */
    fun ensureVisible(us: TimeUs, viewportWidthPx: Float, marginPx: Float = 80f) {
        val x = timeToX(us)
        if (x < marginPx) scrollUs = (us - (marginPx / pxPerUs).toLong()).coerceAtLeast(0L)
        else if (x > viewportWidthPx - marginPx) scrollUs = us - ((viewportWidthPx - marginPx) / pxPerUs).toLong()
    }
}

/** What the timeline needs from its host. All gesture edits are bracketed by begin/end so each becomes one undo step. */
interface TimelineActions {
    fun onSeek(timeUs: TimeUs)
    fun onSelectLayer(id: String, additive: Boolean)
    fun onClearSelection()
    fun onBeginEdit(label: String)
    fun onEndEdit()
    /** Move all selected layers; values are relative to the start of the gesture. */
    fun onMoveLayers(ids: Set<String>, deltaUs: TimeUs, laneDelta: Int)
    fun onTrimStart(id: String, newStartUs: TimeUs)
    fun onTrimEnd(id: String, newEndUs: TimeUs)
    fun onSelectKeyframe(layerId: String, keyframeId: String, additive: Boolean)
    /** Move selected Motion points of a layer; [deltaUs] is relative to the gesture start. */
    fun onMoveKeyframes(layerId: String, ids: Set<String>, deltaUs: TimeUs)
    fun onMoveMarker(markerId: String, timeUs: TimeUs)
    fun onToggleMotionRows(layerId: String)
    fun onToggleGroup(layerId: String)
    fun onZoomChanged() {}
}

/** Supplies images for clips. Return null while loading; the host redraws when something arrives. */
interface TimelineMedia {
    fun thumbnail(layer: Layer, sourceTimeUs: TimeUs): ImageBitmap?
    fun waveform(layer: Layer): FloatArray?
    /** Increases whenever new media arrived, so the canvas knows to redraw. */
    val version: Int
}
