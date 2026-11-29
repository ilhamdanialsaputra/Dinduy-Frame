package app.dinduy.frame.editor

import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.ColorSpace
import app.dinduy.frame.model.FillSpec
import app.dinduy.frame.model.GradientSpace
import app.dinduy.frame.model.GradientStop
import app.dinduy.frame.model.GradientValue
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.StrokeSpec
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.constant

/** Reads and writes the fill behind a [ColorTarget] so one color picker serves every kind of layer. */
internal object FillAccess {
    fun fillOf(layer: Layer, target: ColorTarget): FillSpec? = when (target) {
        ColorTarget.FILL -> (layer.content as? LayerContent.Shape)?.spec?.fill
        ColorTarget.STROKE -> (layer.content as? LayerContent.Shape)?.spec?.stroke?.fill
        ColorTarget.TEXT_FILL -> (layer.content as? LayerContent.Text)?.spec?.fill
        ColorTarget.TEXT_OUTLINE -> (layer.content as? LayerContent.Text)?.spec?.outline?.fill
        else -> null
    }

    fun withFill(layer: Layer, target: ColorTarget, fill: FillSpec): Layer {
        val c = layer.content
        return when (target) {
            ColorTarget.FILL -> if (c is LayerContent.Shape) layer.copy(content = LayerContent.Shape(c.spec.copy(fill = fill))) else layer
            ColorTarget.STROKE -> if (c is LayerContent.Shape) layer.copy(content = LayerContent.Shape(c.spec.copy(stroke = (c.spec.stroke ?: StrokeSpec()).copy(fill = fill)))) else layer
            ColorTarget.TEXT_FILL -> if (c is LayerContent.Text) layer.copy(content = LayerContent.Text(c.spec.copy(fill = fill))) else layer
            ColorTarget.TEXT_OUTLINE -> if (c is LayerContent.Text) layer.copy(content = LayerContent.Text(c.spec.copy(outline = (c.spec.outline ?: StrokeSpec()).copy(fill = fill)))) else layer
            else -> layer
        }
    }

    /** Current flat color of a fill at [local] (first stop for gradients). */
    fun colorOf(fill: FillSpec?, local: TimeUs): ArgbColor? = when (fill) {
        is FillSpec.Solid -> fill.color.valueAt(local, ColorSpace)
        is FillSpec.Gradient -> fill.gradient.valueAt(local, GradientSpace).stops.firstOrNull()?.color
        else -> null
    }

    /** Returns [fill] with [color] applied (to the solid color, or to gradient stop [stop]). */
    fun withColor(fill: FillSpec?, color: ArgbColor, stop: Int, local: TimeUs, forceKey: Boolean): FillSpec = when (fill) {
        is FillSpec.Solid -> FillSpec.Solid(fill.color.editedAt(local, color, forceKey))
        is FillSpec.Gradient -> {
            val g = fill.gradient.valueAt(local, GradientSpace)
            val i = if (stop in g.stops.indices) stop else 0
            val stops = g.stops.mapIndexed { idx, s -> if (idx == i) s.copy(color = color) else s }
            FillSpec.Gradient(fill.gradient.editedAt(local, g.copy(stops = stops), forceKey))
        }
        else -> FillSpec.solid(color)
    }

    /** Converts to another fill kind keeping a sensible color. */
    fun converted(fill: FillSpec?, to: String, local: TimeUs): FillSpec {
        val base = colorOf(fill, local) ?: ArgbColor.WHITE
        return when (to) {
            "none" -> FillSpec.None
            "solid" -> FillSpec.solid(base)
            else -> {
                val kind = when (to) { "radial" -> app.dinduy.frame.model.GradientKind.RADIAL; "sweep" -> app.dinduy.frame.model.GradientKind.SWEEP; else -> app.dinduy.frame.model.GradientKind.LINEAR }
                val existing = (fill as? FillSpec.Gradient)?.gradient?.valueAt(local, GradientSpace)
                val g = existing?.copy(kind = kind) ?: GradientValue(kind, listOf(GradientStop(0f, base), GradientStop(1f, ArgbColor.of(255, 255 - base.red, 255 - base.green, 255 - base.blue))))
                FillSpec.Gradient(constant(g))
            }
        }
    }
}
