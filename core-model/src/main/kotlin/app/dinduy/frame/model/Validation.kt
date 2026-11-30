package app.dinduy.frame.model

/** A problem found (and fixed) while loading or checking a project. [code] is a stable key mapped to English text in the UI. */
data class RepairNote(val code: String, val layerId: String? = null)

data class RepairResult(val project: Project, val notes: List<RepairNote>) {
    val wasRepaired: Boolean get() = notes.isNotEmpty()
}

/**
 * Makes any decoded project safe for the engine: fixes impossible values instead of crashing.
 * Never throws and never drops user content except clearly corrupt pieces (e.g. a gradient with no stops cannot exist).
 */
object ProjectValidator {
    fun repair(project: Project): RepairResult {
        val notes = ArrayList<RepairNote>()
        val seen = HashSet<String>()
        val canvas = project.canvas.evenSized().also { if (it != project.canvas) notes += RepairNote("canvas_adjusted") }
        val layers = repairList(project.layers, seen, notes, topLevel = true)
        val markers = project.markers.filter { it.timeUs >= 0L }.sortedBy { it.timeUs }
        if (markers.size != project.markers.size) notes += RepairNote("markers_dropped")
        val name = project.name.ifBlank { "Untitled" }
        val fixed = project.copy(name = name, canvas = canvas, layers = layers, markers = markers)
        return RepairResult(fixed, notes)
    }

    private fun repairList(list: List<Layer>, seen: MutableSet<String>, notes: MutableList<RepairNote>, topLevel: Boolean): List<Layer> {
        val ids = list.map { it.id }.toSet()
        return list.map { raw ->
            var l = raw
            if (!seen.add(l.id)) {
                l = l.copy(id = newId())
                notes += RepairNote("duplicate_id", raw.id)
            }
            if (l.durationUs < Layer.MIN_LAYER_US) {
                l = l.copy(durationUs = Layer.MIN_LAYER_US)
                notes += RepairNote("duration_fixed", l.id)
            }
            if (topLevel && l.startUs < 0L) {
                l = l.copy(startUs = 0L)
                notes += RepairNote("start_fixed", l.id)
            }
            if (l.size.x <= 0f || l.size.y <= 0f || !l.size.x.isFinite() || !l.size.y.isFinite()) {
                l = l.copy(size = Vec2(maxOf(1f, l.size.x.takeIf { it.isFinite() && it > 0f } ?: 100f), maxOf(1f, l.size.y.takeIf { it.isFinite() && it > 0f } ?: 100f)))
                notes += RepairNote("size_fixed", l.id)
            }
            if (l.source.outUs < l.source.inUs || (l.content.isMedia && l.source.lengthUs == 0L)) {
                val srcLen = l.content.sourceDurationUs() ?: l.durationUs
                l = l.copy(source = SourceRange(0L, maxOf(srcLen, 1L)))
                notes += RepairNote("source_fixed", l.id)
            }
            val speed = l.timeRemap.speed
            if (!speed.isFinite() || speed < Layer.MIN_SPEED || speed > Layer.MAX_SPEED) {
                l = l.copy(timeRemap = l.timeRemap.copy(speed = speed.takeIf { it.isFinite() }?.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED) ?: 1f))
                notes += RepairNote("speed_fixed", l.id)
            }
            if (l.parentId != null && (l.parentId !in ids || l.parentId == l.id)) {
                l = l.copy(parentId = null)
                notes += RepairNote("parent_removed", l.id)
            }
            l = l.mapProperties(object : PropertyTransform {
                override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> = property.normalized()
            })
            val c = l.content
            if (c is LayerContent.Group) {
                l = l.copy(content = LayerContent.Group(repairList(c.children, seen, notes, topLevel = false)))
            }
            l
        }.let { fixed ->
            // Break parent cycles.
            val byId = fixed.associateBy { it.id }
            fixed.map { l ->
                var cursor = l.parentId
                var guard = 0
                var cyclic = false
                while (cursor != null && guard++ < 64) {
                    if (cursor == l.id) { cyclic = true; break }
                    cursor = byId[cursor]?.parentId
                }
                if (cyclic || guard >= 64) { notes += RepairNote("parent_cycle", l.id); l.copy(parentId = null) } else l
            }
        }
    }
}
