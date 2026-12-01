package app.dinduy.frame.engine

import app.dinduy.frame.model.AudioRole
import app.dinduy.frame.model.AudioSettings
import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.CanvasSpec
import app.dinduy.frame.model.FillSpec
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.model.ShapeSpec
import app.dinduy.frame.model.SourceRange
import app.dinduy.frame.model.StrokeSpec
import app.dinduy.frame.model.TextSpec
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Transform
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.constant
import app.dinduy.frame.model.resolve
import kotlin.math.min

/** Creates new layers with sensible defaults: centered, fitted to the canvas, 3 to 5 seconds long. */
object LayerFactory {
    const val DEFAULT_STILL_US: TimeUs = 5_000_000L
    const val DEFAULT_SHAPE_US: TimeUs = 3_000_000L

    private fun centered(canvas: CanvasSpec, scale: Float = 1f) =
        Transform(position = constant(canvas.center), scale = constant(Vec2(scale, scale)))

    private fun fitScale(canvas: CanvasSpec, w: Float, h: Float): Float =
        min(canvas.width / w, canvas.height / h).coerceAtMost(4f)

    /** Layer for an imported file ([uri] is the `pm://` reference). */
    fun fromMedia(canvas: CanvasSpec, uri: String, info: MediaInfo, startUs: TimeUs = 0L, track: Int = 0): Layer {
        val name = info.displayName.substringBeforeLast('.').ifBlank { "Media" }
        return when (info.kind) {
            MediaKind.VIDEO -> Layer(
                name = name,
                content = LayerContent.Video(uri, info.durationUs, info.width, info.height, info.frameRate, info.rotationDeg, info.hasAudio),
                size = Vec2(info.width.toFloat(), info.height.toFloat()),
                durationUs = info.durationUs,
                startUs = startUs,
                track = track,
                source = SourceRange(0L, info.durationUs),
                transform = centered(canvas, fitScale(canvas, info.width.toFloat(), info.height.toFloat())),
            )
            MediaKind.IMAGE -> Layer(
                name = name,
                content = LayerContent.Image(uri, info.width, info.height),
                size = Vec2(info.width.toFloat(), info.height.toFloat()),
                durationUs = DEFAULT_STILL_US,
                startUs = startUs,
                track = track,
                transform = centered(canvas, fitScale(canvas, info.width.toFloat(), info.height.toFloat())),
            )
            MediaKind.ANIMATED_IMAGE -> Layer(
                name = name,
                content = LayerContent.AnimatedImage(uri, info.durationUs, info.width, info.height),
                size = Vec2(info.width.toFloat(), info.height.toFloat()),
                durationUs = info.durationUs,
                startUs = startUs,
                track = track,
                source = SourceRange(0L, info.durationUs),
                transform = centered(canvas, fitScale(canvas, info.width.toFloat(), info.height.toFloat())),
            )
            MediaKind.AUDIO -> audio(uri, info.durationUs, name, AudioRole.MUSIC, startUs, track)
        }
    }

    fun audio(uri: String, durationUs: TimeUs, name: String, role: AudioRole, startUs: TimeUs = 0L, track: Int = 0) = Layer(
        name = name,
        content = LayerContent.Audio(uri, durationUs, role, AudioSettings()),
        size = Vec2(1f, 1f),
        durationUs = durationUs,
        startUs = startUs,
        track = track,
        source = SourceRange(0L, durationUs),
    )

    /** Audio-only layer made from a video's soundtrack (the video keeps its own sound unless muted). */
    fun extractedAudio(video: Layer, content: LayerContent.Video): Layer = audio(
        content.uri, content.sourceDurationUs, video.name, AudioRole.EXTRACTED, video.startUs, video.track,
    ).copy(source = video.source, durationUs = video.durationUs, timeRemap = video.timeRemap)

    fun shape(canvas: CanvasSpec, kind: ShapeKind, startUs: TimeUs = 0L, color: ArgbColor = ArgbColor.WHITE, track: Int = 0): Layer {
        val base = minOf(canvas.width, canvas.height) * 0.4f
        val size = when (kind) {
            ShapeKind.LINE -> Vec2(base, 12f)
            ShapeKind.ARROW -> Vec2(base, base * 0.35f)
            else -> Vec2(base, base)
        }
        val open = ShapePaths.isOpen(kind)
        val spec = ShapeSpec(
            shape = kind,
            fill = if (open) FillSpec.None else FillSpec.solid(color),
            stroke = if (open) StrokeSpec(fill = FillSpec.solid(color), width = constant(12f)) else null,
        )
        return Layer(
            name = kind.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
            content = LayerContent.Shape(spec),
            size = size,
            durationUs = DEFAULT_SHAPE_US,
            startUs = startUs,
            track = track,
            transform = centered(canvas),
        )
    }

    fun adjustment(canvas: CanvasSpec, startUs: TimeUs = 0L, durationUs: TimeUs, track: Int = 0) = Layer(
        name = "Adjustment",
        content = LayerContent.Adjustment,
        size = canvas.size,
        durationUs = durationUs,
        startUs = startUs,
        track = track,
        transform = centered(canvas),
    )

    /** New text layer; [renderer] measures the real text height so the selection box fits. */
    fun text(canvas: CanvasSpec, renderer: FrameRenderer?, text: String, startUs: TimeUs = 0L, track: Int = 0): Layer {
        val spec = TextSpec(text = text)
        val width = canvas.width * 0.8f
        val height = renderer?.textHeight(spec.resolve(0L), width) ?: (spec.fontSize.base * 1.3f)
        return Layer(
            name = text.take(24).ifBlank { "Text" },
            content = LayerContent.Text(spec),
            size = Vec2(width, height),
            durationUs = DEFAULT_SHAPE_US,
            startUs = startUs,
            track = track,
            transform = centered(canvas),
        )
    }

    /** Returns [layer] with its height matched to the current text and width (call after any text edit). */
    fun refitText(layer: Layer, renderer: FrameRenderer, atLocalUs: TimeUs = 0L): Layer {
        val c = layer.content as? LayerContent.Text ?: return layer
        val h = renderer.textHeight(c.spec.resolve(atLocalUs), layer.size.x)
        return if (h == layer.size.y) layer else layer.copy(size = Vec2(layer.size.x, h))
    }
}
