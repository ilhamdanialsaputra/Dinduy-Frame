package app.dinduy.frame.editor

import androidx.annotation.StringRes
import app.dinduy.frame.engine.LoadFailure
import app.dinduy.frame.engine.ExportProgress
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Vec2

/** Which bottom panel is open. Only one at a time, always in the thumb zone. */
enum class Panel { NONE, ADD, LAYERS, TRANSFORM, STYLE, TEXT, AUDIO, SPEED, MOTION, KEYFRAME, CURVE, EFFECTS, FILTERS, TRANSITIONS, PROJECT, EXPORT, COLOR }

/** What the color picker edits. */
enum class ColorTarget { FILL, STROKE, TEXT_FILL, TEXT_OUTLINE, TEXT_SHADOW, TEXT_BACKGROUND, BACKGROUND }

/** One-tap follow-up shown right after an action ("Smart Suggestions"). */
enum class SuggestionKind { FIT_TO_CANVAS, ADD_FADE, ANIMATE_IN, ADD_MUSIC_FADE, SPLIT_AGAIN }

data class Suggestion(val kind: SuggestionKind, val layerIds: Set<String>, val id: Long)

/** A transient message with an optional action button (Retry, Undo...). */
data class UiMessage(
    @StringRes val textRes: Int,
    val args: List<Any> = emptyList(),
    @StringRes val actionRes: Int? = null,
    val action: (() -> Unit)? = null,
    val id: Long = System.nanoTime(),
)

data class ImportProgress(val index: Int, val total: Int, val fraction: Float)

/** Live state of the "Record Motion" feature. */
data class RecordMotionState(val active: Boolean = false, val layerId: String? = null, val startedAtUs: TimeUs = 0L)

enum class DialChannel { TIME, OPACITY, ROTATION, SCALE, X, Y }

data class DialState(val open: Boolean = false, val channel: DialChannel = DialChannel.TIME)

/** Which view of the editor is showing. */
enum class EditorPhase { LOADING, READY, FAILED }

data class EditorUiState(
    val phase: EditorPhase = EditorPhase.LOADING,
    val failure: LoadFailure? = null,
    val selection: Set<String> = emptySet(),
    val keyframeSelection: Set<String> = emptySet(),
    val multiSelect: Boolean = false,
    val panel: Panel = Panel.NONE,
    val colorTarget: ColorTarget = ColorTarget.FILL,
    val gradientStop: Int = -1,
    val eyedropper: Boolean = false,
    val expandedGroups: Set<String> = emptySet(),
    val expandedMotion: Set<String> = emptySet(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val suggestion: Suggestion? = null,
    val message: UiMessage? = null,
    val importing: ImportProgress? = null,
    val recordMotion: RecordMotionState = RecordMotionState(),
    val voiceRecording: Boolean = false,
    val voiceLevel: Float = 0f,
    val dial: DialState = DialState(),
    val peekTimeline: Boolean = false,
    val showOnion: Boolean = false,
    val repairedCount: Int = 0,
    val recoveredFrom: String? = null,
    val export: ExportUiState = ExportUiState(),
    val canvasZoom: Float = 1f,
    val canvasPan: Vec2 = Vec2.ZERO,
)

data class ExportUiState(
    val running: Boolean = false,
    val progress: ExportProgress? = null,
    val resultName: String? = null,
    val resultUri: String? = null,
    val resultMime: String? = null,
    @StringRes val errorRes: Int? = null,
)

/** Short helper: kind of layer for choosing which toolbar to show. */
enum class LayerKind { VIDEO, IMAGE, ANIMATED, AUDIO, TEXT, SHAPE, GROUP, ADJUSTMENT, MIXED, NONE }

fun kindOf(layers: List<Layer>): LayerKind {
    if (layers.isEmpty()) return LayerKind.NONE
    val kinds = layers.map {
        when (it.content) {
            is LayerContent.Video -> LayerKind.VIDEO
            is LayerContent.Image -> LayerKind.IMAGE
            is LayerContent.AnimatedImage -> LayerKind.ANIMATED
            is LayerContent.Audio -> LayerKind.AUDIO
            is LayerContent.Text -> LayerKind.TEXT
            is LayerContent.Shape -> LayerKind.SHAPE
            is LayerContent.Group -> LayerKind.GROUP
            LayerContent.Adjustment -> LayerKind.ADJUSTMENT
        }
    }.distinct()
    return if (kinds.size == 1) kinds[0] else LayerKind.MIXED
}
