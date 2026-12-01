package app.dinduy.frame.model

/** One-tap animation presets. They only write normal Motion points, so results stay fully editable. */
enum class QuickAnimation(val id: String, val isIn: Boolean, val isOut: Boolean, val isLoop: Boolean) {
    FADE_IN("fade_in", true, false, false),
    FADE_OUT("fade_out", false, true, false),
    SLIDE_IN_LEFT("slide_in_left", true, false, false),
    SLIDE_IN_RIGHT("slide_in_right", true, false, false),
    SLIDE_IN_UP("slide_in_up", true, false, false),
    SLIDE_IN_DOWN("slide_in_down", true, false, false),
    SLIDE_OUT_LEFT("slide_out_left", false, true, false),
    SLIDE_OUT_RIGHT("slide_out_right", false, true, false),
    POP_IN("pop_in", true, false, false),
    POP_OUT("pop_out", false, true, false),
    BOUNCE_IN("bounce_in", true, false, false),
    SPIN_IN("spin_in", true, false, false),
    SPIN_OUT("spin_out", false, true, false),
    ZOOM_IN("zoom_in", true, false, false),
    PULSE("pulse", false, false, true),
    WIGGLE("wiggle", false, false, true),
    SPIN_LOOP("spin_loop", false, false, true),
    FLOAT("float", false, false, true);

    companion object {
        fun fromId(id: String): QuickAnimation? = entries.firstOrNull { it.id == id }
    }
}

object QuickAnimate {
    const val DEFAULT_DURATION_US: TimeUs = 600_000L

    /**
     * Returns [layer] with [animation] written into its transform as normal keyframes, starting from the
     * layer's current resting values. Existing keyframes of the touched properties are replaced.
     */
    fun apply(layer: Layer, animation: QuickAnimation, canvas: CanvasSpec, durationUs: TimeUs = DEFAULT_DURATION_US): Layer {
        val d = durationUs.coerceIn(Layer.MIN_LAYER_US, maxOf(Layer.MIN_LAYER_US, layer.durationUs / 2))
        val end = layer.durationUs
        val t = layer.transform
        val restPos = t.position.at(if (animation.isOut) end else 0L)
        val restScale = t.scale.at(if (animation.isOut) end else 0L)
        val restRot = t.rotation.at(if (animation.isOut) end else 0L)
        val restOpacity = t.opacity.at(if (animation.isOut) end else 0L)
        val smooth = MotionStyle.SNAPPY.easing
        val overshoot = MotionStyle.OVERSHOOT.easing
        val bounce = MotionStyle.BOUNCY.easing
        val outEase = MotionStyle.EASE_IN.easing
        val offX = canvas.width.toFloat()
        val offY = canvas.height.toFloat()

        fun <V> inKeys(from: V, to: V, easing: Easing = smooth) = listOf(
            Keyframe(0L, from, easing), Keyframe(d, to, Easing.Linear),
        )
        fun <V> outKeys(from: V, to: V, easing: Easing = outEase) = listOf(
            Keyframe(end - d, from, easing), Keyframe(end, to, Easing.Linear),
        )
        fun <V> loopKeys(values: List<V>, easing: Easing = MotionStyle.EASE_IN_OUT.easing): List<Keyframe<V>> {
            val cycle = 1_000_000L
            val out = ArrayList<Keyframe<V>>()
            var time = 0L
            while (time <= end) {
                values.forEachIndexed { i, v ->
                    val kt = time + cycle * i / values.size
                    if (kt <= end) out += Keyframe(kt, v, easing)
                }
                time += cycle
            }
            return out
        }

        var tr = t
        when (animation) {
            QuickAnimation.FADE_IN -> tr = tr.copy(opacity = AnimatedProperty(restOpacity, inKeys(0f, restOpacity, Easing.Linear)))
            QuickAnimation.FADE_OUT -> tr = tr.copy(opacity = AnimatedProperty(restOpacity, outKeys(restOpacity, 0f, Easing.Linear)))
            QuickAnimation.SLIDE_IN_LEFT -> tr = tr.copy(position = AnimatedProperty(restPos, inKeys(Vec2(restPos.x - offX, restPos.y), restPos)))
            QuickAnimation.SLIDE_IN_RIGHT -> tr = tr.copy(position = AnimatedProperty(restPos, inKeys(Vec2(restPos.x + offX, restPos.y), restPos)))
            QuickAnimation.SLIDE_IN_UP -> tr = tr.copy(position = AnimatedProperty(restPos, inKeys(Vec2(restPos.x, restPos.y - offY), restPos)))
            QuickAnimation.SLIDE_IN_DOWN -> tr = tr.copy(position = AnimatedProperty(restPos, inKeys(Vec2(restPos.x, restPos.y + offY), restPos)))
            QuickAnimation.SLIDE_OUT_LEFT -> tr = tr.copy(position = AnimatedProperty(restPos, outKeys(restPos, Vec2(restPos.x - offX, restPos.y))))
            QuickAnimation.SLIDE_OUT_RIGHT -> tr = tr.copy(position = AnimatedProperty(restPos, outKeys(restPos, Vec2(restPos.x + offX, restPos.y))))
            QuickAnimation.POP_IN -> tr = tr.copy(
                scale = AnimatedProperty(restScale, inKeys(Vec2.ZERO, restScale, overshoot)),
                opacity = AnimatedProperty(restOpacity, inKeys(0f, restOpacity, Easing.Linear).let { listOf(it[0], Keyframe(d / 3, restOpacity, Easing.Linear)) }),
            )
            QuickAnimation.POP_OUT -> tr = tr.copy(scale = AnimatedProperty(restScale, outKeys(restScale, Vec2.ZERO, MotionStyle.ANTICIPATE.easing)))
            QuickAnimation.BOUNCE_IN -> tr = tr.copy(
                scale = AnimatedProperty(restScale, inKeys(Vec2(restScale.x * 0.2f, restScale.y * 0.2f), restScale, bounce)),
                opacity = AnimatedProperty(restOpacity, listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(d / 4, restOpacity, Easing.Linear))),
            )
            QuickAnimation.SPIN_IN -> tr = tr.copy(
                rotation = AnimatedProperty(restRot, inKeys(restRot - 360f, restRot)),
                scale = AnimatedProperty(restScale, inKeys(Vec2.ZERO, restScale)),
            )
            QuickAnimation.SPIN_OUT -> tr = tr.copy(
                rotation = AnimatedProperty(restRot, outKeys(restRot, restRot + 360f)),
                scale = AnimatedProperty(restScale, outKeys(restScale, Vec2.ZERO)),
            )
            QuickAnimation.ZOOM_IN -> tr = tr.copy(scale = AnimatedProperty(restScale, inKeys(Vec2(restScale.x * 1.4f, restScale.y * 1.4f), restScale)))
            QuickAnimation.PULSE -> tr = tr.copy(
                scale = AnimatedProperty(restScale, loopKeys(listOf(restScale, Vec2(restScale.x * 1.1f, restScale.y * 1.1f)))),
            )
            QuickAnimation.WIGGLE -> tr = tr.copy(
                rotation = AnimatedProperty(restRot, loopKeys(listOf(restRot - 4f, restRot + 4f))),
            )
            QuickAnimation.SPIN_LOOP -> tr = tr.copy(
                rotation = AnimatedProperty(restRot, buildList {
                    var time = 0L
                    var angle = restRot
                    while (time <= end) { add(Keyframe(time, angle, Easing.Linear)); time += 1_000_000L; angle += 360f }
                    add(Keyframe(end, restRot + 360f * end / 1_000_000f, Easing.Linear))
                }.distinctBy { it.timeUs }),
            )
            QuickAnimation.FLOAT -> tr = tr.copy(
                position = AnimatedProperty(restPos, loopKeys(listOf(restPos, Vec2(restPos.x, restPos.y - 24f)))),
            )
        }
        return layer.copy(transform = tr)
    }
}
