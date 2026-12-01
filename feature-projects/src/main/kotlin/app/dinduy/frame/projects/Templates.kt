package app.dinduy.frame.projects

import app.dinduy.frame.model.AnimatedProperty
import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.model.CanvasSpec
import app.dinduy.frame.model.Easing
import app.dinduy.frame.model.FillSpec
import app.dinduy.frame.model.GradientKind
import app.dinduy.frame.model.GradientStop
import app.dinduy.frame.model.GradientValue
import app.dinduy.frame.model.Keyframe
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.MotionStyle
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.QuickAnimate
import app.dinduy.frame.model.QuickAnimation
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.model.ShapeSpec
import app.dinduy.frame.model.TextSpec
import app.dinduy.frame.model.Transform
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.constant

/** Starter projects built only from shapes and text, so they work with zero imported media. */
enum class TemplateId { HELLO_MOTION, COUNTDOWN, COLOR_LOOP }

object Templates {
    private const val SEC = 1_000_000L

    fun create(id: TemplateId, name: String, texts: Map<String, String>): Project = when (id) {
        TemplateId.HELLO_MOTION -> hello(name, texts)
        TemplateId.COUNTDOWN -> countdown(name, texts)
        TemplateId.COLOR_LOOP -> colorLoop(name)
    }

    private fun background(canvas: CanvasSpec, a: ArgbColor, b: ArgbColor, durationUs: Long) = Layer(
        name = "Background",
        content = LayerContent.Shape(ShapeSpec(shape = ShapeKind.RECTANGLE, fill = FillSpec.Gradient(constant(GradientValue(GradientKind.LINEAR, listOf(GradientStop(0f, a), GradientStop(1f, b)), angleDeg = 70f))))),
        size = canvas.size, durationUs = durationUs, track = 0,
        transform = Transform(position = constant(canvas.center)),
    )

    private fun text(canvas: CanvasSpec, value: String, y: Float, size: Float, track: Int, start: Long, duration: Long, color: ArgbColor = ArgbColor.WHITE) = Layer(
        name = value.take(20),
        content = LayerContent.Text(TextSpec(text = value, fontSize = constant(size), bold = true, fill = FillSpec.solid(color))),
        size = Vec2(canvas.width * 0.84f, size * 1.4f), durationUs = duration, startUs = start, track = track,
        transform = Transform(position = constant(Vec2(canvas.width / 2f, y))),
    )

    private fun hello(name: String, t: Map<String, String>): Project {
        val canvas = CanvasPreset.PORTRAIT_9_16.toCanvas(30, ArgbColor(0xFF1B1530.toInt()))
        val dur = 5 * SEC
        val bg = background(canvas, ArgbColor(0xFF6750A4.toInt()), ArgbColor(0xFF1B1530.toInt()), dur)
        val star = Layer(
            name = "Star", content = LayerContent.Shape(ShapeSpec(shape = ShapeKind.STAR, points = 5, fill = FillSpec.solid(ArgbColor(0xFFFFC83D.toInt())))),
            size = Vec2(360f, 360f), durationUs = dur, track = 1,
            transform = Transform(position = constant(Vec2(canvas.width / 2f, canvas.height * 0.34f))),
        ).let { QuickAnimate.apply(it, QuickAnimation.SPIN_IN, canvas, 900_000L) }
        val title = QuickAnimate.apply(text(canvas, t["hello_title"] ?: "Hello, motion!", canvas.height * 0.58f, 120f, 2, 300_000L, dur - 300_000L), QuickAnimation.POP_IN, canvas, 700_000L)
        val sub = QuickAnimate.apply(text(canvas, t["hello_sub"] ?: "Made with Dinduy Frame", canvas.height * 0.68f, 56f, 3, 900_000L, dur - 900_000L, ArgbColor(0xFFEADDFF.toInt())), QuickAnimation.SLIDE_IN_UP, canvas, 700_000L)
        return Project(name = name, canvas = canvas, layers = listOf(bg, star, title, sub))
    }

    private fun countdown(name: String, t: Map<String, String>): Project {
        val canvas = CanvasPreset.SQUARE_1_1.toCanvas(30, ArgbColor.BLACK)
        val dur = 4 * SEC
        val bg = background(canvas, ArgbColor(0xFFFF6B57.toInt()), ArgbColor(0xFF7B1FA2.toInt()), dur)
        val layers = ArrayList<Layer>()
        layers += bg
        listOf("3", "2", "1", t["countdown_go"] ?: "Go!").forEachIndexed { i, label ->
            val l = text(canvas, label, canvas.height / 2f, if (i == 3) 300f else 420f, 1 + i, i * SEC, SEC)
            layers += QuickAnimate.apply(l, if (i == 3) QuickAnimation.BOUNCE_IN else QuickAnimation.POP_IN, canvas, 500_000L)
        }
        return Project(name = name, canvas = canvas, layers = layers)
    }

    private fun colorLoop(name: String): Project {
        val canvas = CanvasPreset.SQUARE_1_1.toCanvas(30, ArgbColor(0xFF101820.toInt()))
        val dur = 4 * SEC
        val layers = ArrayList<Layer>()
        layers += background(canvas, ArgbColor(0xFF101820.toInt()), ArgbColor(0xFF243B55.toInt()), dur)
        val colors = listOf(0xFFFF6B57, 0xFFFFC83D, 0xFF4CD9A6, 0xFF4C8DFF, 0xFFB26BFF)
        val kinds = listOf(ShapeKind.CIRCLE, ShapeKind.TRIANGLE, ShapeKind.ROUNDED_RECTANGLE, ShapeKind.STAR, ShapeKind.POLYGON)
        for (i in colors.indices) {
            val x = canvas.width * (0.14f + 0.18f * i)
            val shape = Layer(
                name = "Shape ${i + 1}", content = LayerContent.Shape(ShapeSpec(shape = kinds[i], fill = FillSpec.solid(ArgbColor(colors[i].toInt())))),
                size = Vec2(150f, 150f), durationUs = dur, track = 1 + i,
                transform = Transform(position = constant(Vec2(x, canvas.height / 2f))),
            )
            val bob = AnimatedProperty(
                Vec2(x, canvas.height / 2f),
                listOf(
                    Keyframe(0L, Vec2(x, canvas.height / 2f + 90f), MotionStyle.EASE_IN_OUT.easing),
                    Keyframe(2 * SEC, Vec2(x, canvas.height / 2f - 90f), MotionStyle.EASE_IN_OUT.easing),
                    Keyframe(4 * SEC, Vec2(x, canvas.height / 2f + 90f), Easing.Linear),
                ),
            )
            val spin = AnimatedProperty(
                0f,
                listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(4 * SEC, if (i % 2 == 0) 360f else -360f, Easing.Linear)),
            )
            layers += shape.copy(transform = shape.transform.copy(position = bob, rotation = spin))
        }
        return Project(name = name, canvas = canvas, layers = layers)
    }
}
