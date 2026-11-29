package app.dinduy.frame.model

import kotlinx.serialization.Serializable

/** Output canvas. Width and height are always even (video encoders require it). */
@Serializable
data class CanvasSpec(
    val width: Int = 1080,
    val height: Int = 1920,
    val fps: Int = 30,
    val background: ArgbColor = ArgbColor.BLACK,
) {
    val aspect: Float get() = width.toFloat() / height.toFloat()
    val center: Vec2 get() = Vec2(width / 2f, height / 2f)
    val size: Vec2 get() = Vec2(width.toFloat(), height.toFloat())

    fun evenSized(): CanvasSpec = copy(
        width = (width.coerceIn(MIN_SIDE, MAX_SIDE) / 2) * 2,
        height = (height.coerceIn(MIN_SIDE, MAX_SIDE) / 2) * 2,
        fps = fps.coerceIn(1, 120),
    )

    companion object {
        const val MIN_SIDE = 16
        const val MAX_SIDE = 4096
    }
}

/** Canvas presets. [id] is stable and mapped to display strings in the UI layer. */
enum class CanvasPreset(val id: String, val width: Int, val height: Int) {
    PORTRAIT_9_16("9_16", 1080, 1920),
    SQUARE_1_1("1_1", 1080, 1080),
    LANDSCAPE_16_9("16_9", 1920, 1080),
    PORTRAIT_4_5("4_5", 1080, 1350),
    LANDSCAPE_4_3("4_3", 1440, 1080),
    PORTRAIT_3_4("3_4", 1080, 1440),
    CINEMA_21_9("21_9", 2520, 1080);

    fun toCanvas(fps: Int = 30, background: ArgbColor = ArgbColor.BLACK) = CanvasSpec(width, height, fps, background)
}

@Serializable
data class Marker(
    val timeUs: TimeUs,
    val label: String = "",
    val colorArgb: Int = 0xFFFFB300.toInt(),
    val id: String = newId(),
)

/**
 * The whole editable document. Immutable: every edit produces a new [Project] (see [ProjectHistory]).
 * Preview and export both render from this exact model.
 */
@Serializable
data class Project(
    val name: String,
    val canvas: CanvasSpec = CanvasSpec(),
    val layers: List<Layer> = emptyList(),
    val markers: List<Marker> = emptyList(),
    val swatches: List<ArgbColor> = emptyList(),
    val id: String = newId(),
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val createdAtMs: Long = 0L,
    val modifiedAtMs: Long = 0L,
) {
    /** End of the last layer, never below [MIN_DURATION_US] so a project is never zero-length. */
    val durationUs: TimeUs
        get() = maxOf(MIN_DURATION_US, layers.maxOfOrNull { it.endUs } ?: 0L)

    /** Every layer including nested group children, depth first. */
    fun allLayers(): List<Layer> {
        val out = ArrayList<Layer>()
        fun walk(list: List<Layer>) {
            for (l in list) {
                out += l
                (l.content as? LayerContent.Group)?.let { walk(it.children) }
            }
        }
        walk(layers)
        return out
    }

    fun findLayer(id: String): Layer? = allLayers().firstOrNull { it.id == id }

    /** Highest track number used at the top level, or -1 if empty. */
    val topTrack: Int get() = layers.maxOfOrNull { it.track } ?: -1

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val MIN_DURATION_US: TimeUs = 1_000_000L
    }
}
