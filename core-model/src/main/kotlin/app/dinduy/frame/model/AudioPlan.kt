package app.dinduy.frame.model

/**
 * One audible clip on the absolute project timeline, flattened from nested groups.
 * Used identically by preview mixing and export mixing.
 */
data class AudioClip(
    val layerId: String,
    val uri: String,
    val startUs: TimeUs,
    val endUs: TimeUs,
    val sourceInUs: TimeUs,
    val sourceOutUs: TimeUs,
    val speed: Float,
    val reverse: Boolean,
    val loop: Boolean,
    val volume: AnimatedProperty<Float>,
    val fadeInUs: TimeUs,
    val fadeOutUs: TimeUs,
    val muted: Boolean,
) {
    /** Linear gain (0..4) at absolute project time [timeUs], including fades. */
    fun gainAt(timeUs: TimeUs): Float {
        if (muted || timeUs < startUs || timeUs >= endUs) return 0f
        var g = volume.at(timeUs - startUs).coerceIn(0f, 4f)
        val sinceStart = timeUs - startUs
        if (fadeInUs > 0L && sinceStart < fadeInUs) g *= sinceStart.toFloat() / fadeInUs
        val untilEnd = endUs - timeUs
        if (fadeOutUs > 0L && untilEnd < fadeOutUs) g *= untilEnd.toFloat() / fadeOutUs
        return g
    }
}

/** Builds the list of [AudioClip]s for a project. */
object AudioPlanner {
    fun plan(project: Project): List<AudioClip> {
        val soloActive = project.allLayers().any { it.solo }
        val out = ArrayList<AudioClip>()
        walk(project.layers, 0L, Long.MAX_VALUE, soloActive, false, out)
        return out.sortedBy { it.startUs }
    }

    private fun walk(
        list: List<Layer>,
        containerStartUs: TimeUs,
        containerEndUs: TimeUs,
        soloActive: Boolean,
        soloInherited: Boolean,
        out: MutableList<AudioClip>,
    ) {
        for (layer in list) {
            if (layer.hidden) continue
            val solo = soloInherited || layer.solo
            val absStart = containerStartUs + layer.startUs
            val absEnd = minOf(containerStartUs + layer.endUs, containerEndUs)
            if (absEnd <= absStart) continue
            when (val c = layer.content) {
                is LayerContent.Group -> {
                    if (soloActive && !solo && !c.children.any { containsSolo(it) }) continue
                    walk(c.children, absStart, absEnd, soloActive, solo, out)
                }
                is LayerContent.Audio -> {
                    if (soloActive && !solo) continue
                    out += clip(layer, c.uri, c.audio, absStart, absEnd)
                }
                is LayerContent.Video -> {
                    if (!c.hasAudio) continue
                    if (soloActive && !solo) continue
                    out += clip(layer, c.uri, c.audio, absStart, absEnd)
                }
                else -> Unit
            }
        }
    }

    private fun containsSolo(l: Layer): Boolean =
        l.solo || ((l.content as? LayerContent.Group)?.children?.any { containsSolo(it) } ?: false)

    private fun clip(layer: Layer, uri: String, audio: AudioSettings, start: TimeUs, end: TimeUs) = AudioClip(
        layerId = layer.id,
        uri = uri,
        startUs = start,
        endUs = end,
        sourceInUs = layer.source.inUs,
        sourceOutUs = layer.source.outUs,
        speed = layer.timeRemap.speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED),
        reverse = layer.timeRemap.reverse,
        loop = layer.timeRemap.loop,
        volume = audio.volume,
        fadeInUs = audio.fadeInUs,
        fadeOutUs = audio.fadeOutUs,
        muted = audio.muted || layer.timeRemap.freezeAtUs != null,
    )
}
