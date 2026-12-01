package app.dinduy.frame.model

/** Identifies an animatable property in the timeline's motion tracks. */
enum class PropKey { POSITION, ANCHOR, SCALE, ROTATION, SKEW, OPACITY, CROP, FILL, STROKE_WIDTH, FONT_SIZE, LETTER_SPACING, LINE_HEIGHT, CORNER_RADIUS, INNER_RATIO, VOLUME, EFFECT }

data class KeyframeInfo(val id: String, val timeUs: TimeUs, val easing: Easing)

/** One row of Motion points in the timeline. [effectId] is set for EFFECT tracks. */
data class PropertyTrack(val key: PropKey, val effectId: String?, val keyframes: List<KeyframeInfo>)

/** Keyframes copied from a layer, relative to the earliest one. Paste them on any layer of a compatible kind. */
class KeyframeClip(val entries: List<Entry>, val spanUs: TimeUs) {
    class Entry(val propIndex: Int, val relTimeUs: TimeUs, val value: Any?, val easing: Easing)
    val isEmpty: Boolean get() = entries.isEmpty()
}

/** Keyframe level editing of a single layer (not its group children). */
object LayerProperties {
    /** Lists properties with Motion points. With [onlyAnimated] false, every animatable property is listed. */
    fun tracks(layer: Layer, onlyAnimated: Boolean = true): List<PropertyTrack> {
        val out = ArrayList<PropertyTrack>()
        fun <T> add(key: PropKey, p: AnimatedProperty<T>, effectId: String? = null) {
            if (!onlyAnimated || p.isAnimated) out += PropertyTrack(key, effectId, p.keyframes.map { KeyframeInfo(it.id, it.timeUs, it.easing) })
        }
        fun addFill(f: FillSpec) {
            when (f) {
                is FillSpec.Solid -> add(PropKey.FILL, f.color)
                is FillSpec.Gradient -> add(PropKey.FILL, f.gradient)
                FillSpec.None -> Unit
            }
        }
        val t = layer.transform
        add(PropKey.POSITION, t.position); add(PropKey.ANCHOR, t.anchor); add(PropKey.SCALE, t.scale)
        add(PropKey.ROTATION, t.rotation); add(PropKey.SKEW, t.skew); add(PropKey.OPACITY, t.opacity); add(PropKey.CROP, t.crop)
        when (val c = layer.content) {
            is LayerContent.Text -> {
                add(PropKey.FONT_SIZE, c.spec.fontSize); add(PropKey.LETTER_SPACING, c.spec.letterSpacing)
                add(PropKey.LINE_HEIGHT, c.spec.lineHeight); addFill(c.spec.fill)
            }
            is LayerContent.Shape -> {
                add(PropKey.CORNER_RADIUS, c.spec.cornerRadius); add(PropKey.INNER_RATIO, c.spec.innerRatio)
                addFill(c.spec.fill); c.spec.stroke?.let { add(PropKey.STROKE_WIDTH, it.width) }
            }
            is LayerContent.Video -> add(PropKey.VOLUME, c.audio.volume)
            is LayerContent.Audio -> add(PropKey.VOLUME, c.audio.volume)
            else -> Unit
        }
        layer.effects.forEach { add(PropKey.EFFECT, it.amount, it.id) }
        return out
    }

    private fun <T> AnimatedProperty<T>.keyedAt(time: TimeUs, space: ValueSpace<T>): AnimatedProperty<T> =
        if (keyframeNear(time) != null) this else withKeyframe(time, valueAt(time, space))

    private fun FillSpec.keyedAt(time: TimeUs): FillSpec = when (this) {
        is FillSpec.Solid -> FillSpec.Solid(color.keyedAt(time, ColorSpace))
        is FillSpec.Gradient -> FillSpec.Gradient(gradient.keyedAt(time, GradientSpace))
        FillSpec.None -> this
    }

    /** Adds a Motion point for [key] at layer-local [time] holding the current value. */
    fun addKeyframe(layer: Layer, key: PropKey, time: TimeUs, effectId: String? = null): Layer {
        val t = layer.transform
        return when (key) {
            PropKey.POSITION -> layer.copy(transform = t.copy(position = t.position.keyedAt(time, Vec2Space)))
            PropKey.ANCHOR -> layer.copy(transform = t.copy(anchor = t.anchor.keyedAt(time, Vec2Space)))
            PropKey.SCALE -> layer.copy(transform = t.copy(scale = t.scale.keyedAt(time, Vec2Space)))
            PropKey.ROTATION -> layer.copy(transform = t.copy(rotation = t.rotation.keyedAt(time, FloatSpace)))
            PropKey.SKEW -> layer.copy(transform = t.copy(skew = t.skew.keyedAt(time, Vec2Space)))
            PropKey.OPACITY -> layer.copy(transform = t.copy(opacity = t.opacity.keyedAt(time, FloatSpace)))
            PropKey.CROP -> layer.copy(transform = t.copy(crop = t.crop.keyedAt(time, InsetsSpace)))
            PropKey.EFFECT -> layer.copy(effects = layer.effects.map { if (it.id == effectId) it.copy(amount = it.amount.keyedAt(time, FloatSpace)) else it })
            else -> when (val c = layer.content) {
                is LayerContent.Text -> layer.copy(content = LayerContent.Text(when (key) {
                    PropKey.FONT_SIZE -> c.spec.copy(fontSize = c.spec.fontSize.keyedAt(time, FloatSpace))
                    PropKey.LETTER_SPACING -> c.spec.copy(letterSpacing = c.spec.letterSpacing.keyedAt(time, FloatSpace))
                    PropKey.LINE_HEIGHT -> c.spec.copy(lineHeight = c.spec.lineHeight.keyedAt(time, FloatSpace))
                    PropKey.FILL -> c.spec.copy(fill = c.spec.fill.keyedAt(time))
                    else -> c.spec
                }))
                is LayerContent.Shape -> layer.copy(content = LayerContent.Shape(when (key) {
                    PropKey.CORNER_RADIUS -> c.spec.copy(cornerRadius = c.spec.cornerRadius.keyedAt(time, FloatSpace))
                    PropKey.INNER_RATIO -> c.spec.copy(innerRatio = c.spec.innerRatio.keyedAt(time, FloatSpace))
                    PropKey.FILL -> c.spec.copy(fill = c.spec.fill.keyedAt(time))
                    PropKey.STROKE_WIDTH -> c.spec.copy(stroke = c.spec.stroke?.let { it.copy(width = it.width.keyedAt(time, FloatSpace)) })
                    else -> c.spec
                }))
                is LayerContent.Video -> if (key == PropKey.VOLUME) layer.copy(content = c.copy(audio = c.audio.copy(volume = c.audio.volume.keyedAt(time, FloatSpace)))) else layer
                is LayerContent.Audio -> if (key == PropKey.VOLUME) layer.copy(content = c.copy(audio = c.audio.copy(volume = c.audio.volume.keyedAt(time, FloatSpace)))) else layer
                else -> layer
            }
        }
    }

    /** State of one property's Motion points relative to a layer-local time. */
    enum class KeyStatus { NONE, ANIMATED, HERE }

    /** Properties captured by the single "+" button: transform and, for media with sound, volume. Text/shape extras stay per property. */
    fun standardKeys(layer: Layer): List<PropKey> {
        val out = ArrayList<PropKey>()
        when (val c = layer.content) {
            is LayerContent.Audio -> out += PropKey.VOLUME
            is LayerContent.Video -> { out += listOf(PropKey.POSITION, PropKey.SCALE, PropKey.ROTATION, PropKey.OPACITY); if (c.hasAudio) out += PropKey.VOLUME }
            is LayerContent.Adjustment -> out += PropKey.OPACITY
            else -> out += listOf(PropKey.POSITION, PropKey.SCALE, PropKey.ROTATION, PropKey.OPACITY)
        }
        return out
    }

    fun statusOf(layer: Layer, key: PropKey, time: TimeUs, effectId: String? = null): KeyStatus {
        val track = tracks(layer, onlyAnimated = false).firstOrNull { it.key == key && it.effectId == effectId } ?: return KeyStatus.NONE
        return when {
            track.keyframes.any { kotlin.math.abs(it.timeUs - time) <= KEY_TOLERANCE_US } -> KeyStatus.HERE
            track.keyframes.isNotEmpty() -> KeyStatus.ANIMATED
            else -> KeyStatus.NONE
        }
    }

    /** True when any standard property has a point exactly at [time]. */
    fun hasStandardKeyAt(layer: Layer, time: TimeUs): Boolean = standardKeys(layer).any { statusOf(layer, it, time) == KeyStatus.HERE }

    /** The "+" button: adds a point at [time] to every standard property, or removes them when they are already there. */
    fun toggleStandardKeyframes(layer: Layer, time: TimeUs): Layer {
        val keys = standardKeys(layer)
        if (keys.any { statusOf(layer, it, time) == KeyStatus.HERE }) return removeKeyframesAt(layer, time, keys)
        return keys.fold(layer) { l, k -> addKeyframe(l, k, time) }
    }

    /** Per-property "+" diamond: add a point here, or remove the one that is here. */
    fun toggleKeyframe(layer: Layer, key: PropKey, time: TimeUs, effectId: String? = null): Layer {
        if (statusOf(layer, key, time, effectId) != KeyStatus.HERE) return addKeyframe(layer, key, time, effectId)
        return removeKeyframesAt(layer, time, listOf(key), effectId)
    }

    fun removeKeyframesAt(layer: Layer, time: TimeUs, keys: List<PropKey>, effectId: String? = null): Layer {
        val ids = tracks(layer).filter { it.key in keys && (effectId == null || it.effectId == effectId) }
            .flatMap { t -> t.keyframes.filter { kotlin.math.abs(it.timeUs - time) <= KEY_TOLERANCE_US }.map { it.id } }.toSet()
        return if (ids.isEmpty()) layer else deleteKeyframes(layer, ids)
    }

    /** Adds a Motion point at [time] to every property that already has animation (keeps them in step). */
    fun addKeyframeToAnimated(layer: Layer, time: TimeUs): Layer = layer.mapProperties(object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> =
            if (property.isAnimated) property.keyedAt(time, space) else property
    })

    fun deleteKeyframes(layer: Layer, ids: Set<String>): Layer = layer.mapProperties(object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>) = property.withoutKeyframes(ids)
    })

    /** Moves the selected Motion points by [deltaUs]; a moved point replaces any point it lands on. Never before time 0. */
    fun moveKeyframes(layer: Layer, ids: Set<String>, deltaUs: TimeUs): Layer = layer.mapProperties(object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> {
            if (property.keyframes.none { it.id in ids }) return property
            val moving = property.keyframes.filter { it.id in ids }.map { it.copy(timeUs = (it.timeUs + deltaUs).coerceAtLeast(0L)) }
            val times = moving.map { it.timeUs }.toSet()
            val rest = property.keyframes.filter { it.id !in ids && it.timeUs !in times }
            return property.copy(keyframes = (rest + moving).sortedBy { it.timeUs })
        }
    })

    fun setEasing(layer: Layer, ids: Set<String>, easing: Easing): Layer = layer.mapProperties(object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> =
            if (property.keyframes.none { it.id in ids }) property
            else property.copy(keyframes = property.keyframes.map { if (it.id in ids) it.copy(easing = easing) else it })
    })

    /** Removes all animation from the layer, baking the value at [atLocalUs] into each constant. */
    fun flattenAll(layer: Layer, atLocalUs: TimeUs): Layer = layer.mapProperties(object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> =
            if (property.isAnimated) AnimatedProperty(property.valueAt(atLocalUs, space)) else property
    })

    fun copyKeyframes(layer: Layer, ids: Set<String>): KeyframeClip? {
        val found = ArrayList<KeyframeClip.Entry>()
        var index = 0
        layer.mapProperties(object : PropertyTransform {
            override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> {
                val i = index++
                property.keyframes.filter { it.id in ids }.forEach { found += KeyframeClip.Entry(i, it.timeUs, it.value, it.easing) }
                return property
            }
        })
        if (found.isEmpty()) return null
        val first = found.minOf { it.relTimeUs }
        val last = found.maxOf { it.relTimeUs }
        return KeyframeClip(found.map { KeyframeClip.Entry(it.propIndex, it.relTimeUs - first, it.value, it.easing) }, last - first)
    }

    /** Pastes a clip so its first Motion point lands at [atLocalUs]. Properties of a different kind are skipped. */
    @Suppress("UNCHECKED_CAST")
    fun pasteKeyframes(layer: Layer, clip: KeyframeClip, atLocalUs: TimeUs): Layer {
        var index = 0
        return layer.mapProperties(object : PropertyTransform {
            override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> {
                val i = index++
                val mine = clip.entries.filter { it.propIndex == i }
                if (mine.isEmpty()) return property
                var p = property
                for (e in mine) {
                    val v = e.value ?: continue
                    if ((property.base as Any)::class != v::class) continue
                    p = p.withKeyframe(atLocalUs + e.relTimeUs, v as T, e.easing)
                }
                return p
            }
        })
    }
}
