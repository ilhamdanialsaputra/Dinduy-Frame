package app.dinduy.frame.model

/**
 * Pure editing operations on an immutable [Project]. Commands wrap these for undo/redo.
 * All operations keep the model invariants (minimum duration, no overlap on a lane, valid parents).
 */
object ProjectOps {

    // ---------------------------------------------------------------- tree helpers

    private fun List<Layer>.updateDeep(id: String, f: (Layer) -> Layer): List<Layer> = map { l ->
        when {
            l.id == id -> f(l)
            l.content is LayerContent.Group -> {
                val kids = l.content.children.updateDeep(id, f)
                if (kids === l.content.children) l else l.copy(content = LayerContent.Group(kids))
            }
            else -> l
        }
    }

    private fun List<Layer>.removeDeep(ids: Set<String>): List<Layer> = mapNotNull { l ->
        when {
            l.id in ids -> null
            l.content is LayerContent.Group -> l.copy(content = LayerContent.Group(l.content.children.removeDeep(ids)))
            else -> l
        }
    }

    /** Clears parent references that no longer point at a sibling. */
    private fun List<Layer>.fixParents(): List<Layer> {
        val ids = map { it.id }.toSet()
        return map { l ->
            val fixedParent = if (l.parentId != null && (l.parentId !in ids || l.parentId == l.id)) null else l.parentId
            val withKids = if (l.content is LayerContent.Group) l.copy(content = LayerContent.Group(l.content.children.fixParents())) else l
            if (fixedParent == l.parentId) withKids else withKids.copy(parentId = fixedParent)
        }
    }

    /** Renumbers lanes to 0..n-1 keeping their relative order (and therefore z-order). */
    private fun List<Layer>.compacted(): List<Layer> {
        val order = map { it.track }.distinct().sorted()
        val index = order.withIndex().associate { it.value to it.index }
        return map { l ->
            val kids = if (l.content is LayerContent.Group) LayerContent.Group(l.content.children.compacted()) else l.content
            l.copy(track = index.getValue(l.track), content = kids)
        }
    }

    /** Puts [layer] on [track]; if that lane is busy at that time, a new lane is inserted there. */
    private fun List<Layer>.placed(layer: Layer, track: Int): List<Layer> {
        val others = filter { it.id != layer.id }
        val conflict = others.any { it.track == track && it.overlaps(layer) }
        return if (!conflict) others + layer.copy(track = track)
        else others.map { if (it.track >= track) it.copy(track = it.track + 1) else it } + layer.copy(track = track)
    }

    private fun Project.withLayers(l: List<Layer>) = copy(layers = l)

    /** Group id that directly contains [id], or null for top level. Returns Pair(found, groupId). */
    fun containerOf(project: Project, id: String): Pair<Boolean, String?> {
        fun walk(list: List<Layer>, groupId: String?): Pair<Boolean, String?> {
            for (l in list) {
                if (l.id == id) return true to groupId
                (l.content as? LayerContent.Group)?.let {
                    val r = walk(it.children, l.id)
                    if (r.first) return r
                }
            }
            return false to null
        }
        return walk(project.layers, null)
    }

    private fun siblingsOf(project: Project, groupId: String?): List<Layer> =
        if (groupId == null) project.layers else (project.findLayer(groupId)?.content as? LayerContent.Group)?.children ?: emptyList()

    private fun Project.replaceSiblings(groupId: String?, newList: List<Layer>): Project =
        if (groupId == null) copy(layers = newList.compacted())
        else copy(layers = layers.updateDeep(groupId) { it.copy(content = LayerContent.Group(newList.compacted())) })

    // ---------------------------------------------------------------- basic edits

    fun updateLayer(project: Project, id: String, f: (Layer) -> Layer): Project =
        project.copy(layers = project.layers.updateDeep(id, f))

    fun updateLayers(project: Project, ids: Set<String>, f: (Layer) -> Layer): Project {
        var p = project
        for (id in ids) p = updateLayer(p, id, f)
        return p
    }

    /** Adds a layer on top of its container (or on [track] when given). */
    fun addLayer(project: Project, layer: Layer, intoGroupId: String? = null, track: Int? = null): Project {
        val siblings = siblingsOf(project, intoGroupId)
        val target = track ?: ((siblings.maxOfOrNull { it.track } ?: -1) + 1)
        return project.replaceSiblings(intoGroupId, siblings.placed(layer, target))
    }

    fun removeLayers(project: Project, ids: Set<String>): Project {
        if (ids.isEmpty()) return project
        val kept = project.layers.removeDeep(ids).fixParents().compacted()
        return project.copy(layers = kept)
    }

    /** Deletes layers and closes the gap left on the same lane (ripple delete). */
    fun rippleDelete(project: Project, ids: Set<String>): Project {
        var p = project
        for (id in ids) {
            val (found, groupId) = containerOf(p, id)
            if (!found) continue
            val siblings = siblingsOf(p, groupId)
            val victim = siblings.first { it.id == id }
            val shifted = siblings.filter { it.id != id }.map {
                if (it.track == victim.track && it.startUs >= victim.endUs && it.id !in ids) it.copy(startUs = it.startUs - victim.durationUs) else it
            }
            p = p.replaceSiblings(groupId, shifted).let { it.copy(layers = it.layers.fixParents()) }
        }
        return p
    }

    fun moveLayer(project: Project, id: String, newStartUs: TimeUs, newTrack: Int?): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val layer = siblings.first { it.id == id }
        val moved = layer.copy(startUs = newStartUs.coerceAtLeast(0L))
        return project.replaceSiblings(groupId, siblings.placed(moved, newTrack ?: layer.track))
    }

    /** Moves several layers by the same offset, keeping their lanes relative to each other. */
    fun moveLayers(project: Project, ids: Set<String>, deltaUs: TimeUs, trackDelta: Int): Project {
        if (ids.isEmpty()) return project
        val minStart = ids.mapNotNull { project.findLayer(it)?.startUs }.minOrNull() ?: return project
        val delta = maxOf(deltaUs, -minStart)
        var p = project
        // Move highest lanes first when going up and lowest first when going down so lanes never collide with each other.
        val ordered = ids.mapNotNull { project.findLayer(it) }
            .sortedBy { if (trackDelta > 0) -it.track else it.track }
        for (l in ordered) {
            val current = p.findLayer(l.id) ?: continue
            p = moveLayer(p, l.id, current.startUs + delta, current.track + trackDelta)
        }
        return p
    }

    /** Moves a layer one z-step up (delta > 0) or down (delta < 0). */
    fun reorderLayer(project: Project, id: String, delta: Int): Project {
        if (delta == 0) return project
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val layer = siblings.first { it.id == id }
        val lanes = siblings.map { it.track }.distinct().sorted()
        val idx = lanes.indexOf(layer.track)
        val targetIdx = (idx + delta.coerceIn(-1, 1)).coerceIn(0, lanes.size - 1)
        val others = siblings.filter { it.id != id }
        val sharesLane = others.any { it.track == layer.track }
        val up = delta > 0
        val result = when {
            targetIdx != idx -> {
                val targetLane = lanes[targetIdx]
                if (up) others.map { if (it.track > targetLane) it.copy(track = it.track + 1) else it } + layer.copy(track = targetLane + 1)
                else others.map { if (it.track >= targetLane) it.copy(track = it.track + 1) else it } + layer.copy(track = targetLane)
            }
            sharesLane && up -> others.map { if (it.track > layer.track) it.copy(track = it.track + 1) else it } + layer.copy(track = layer.track + 1)
            sharesLane && !up -> others.map { if (it.track >= layer.track) it.copy(track = it.track + 1) else it } + layer.copy(track = layer.track)
            else -> return project
        }
        return project.replaceSiblings(groupId, result)
    }

    fun bringToFront(project: Project, id: String): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val layer = siblings.first { it.id == id }
        val top = siblings.maxOf { it.track }
        if (layer.track == top && siblings.count { it.track == top } == 1) return project
        return project.replaceSiblings(groupId, siblings.filter { it.id != id } + layer.copy(track = top + 1))
    }

    fun sendToBack(project: Project, id: String): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val layer = siblings.first { it.id == id }
        val bottom = siblings.minOf { it.track }
        if (layer.track == bottom && siblings.count { it.track == bottom } == 1) return project
        return project.replaceSiblings(groupId, siblings.filter { it.id != id } + layer.copy(track = bottom - 1))
    }

    // ---------------------------------------------------------------- duplicate

    private val rekey = object : PropertyTransform {
        override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> =
            property.copy(keyframes = property.keyframes.map { it.copy(id = newId()) })
    }

    /** Deep copy with fresh ids for layers, effects and keyframes (children and parent links remapped). */
    fun cloneWithNewIds(layer: Layer): Layer {
        val idMap = HashMap<String, String>()
        fun fresh(l: Layer): Layer {
            val nid = newId()
            idMap[l.id] = nid
            val content = if (l.content is LayerContent.Group) LayerContent.Group(l.content.children.map { fresh(it) }) else l.content
            return l.mapProperties(rekey).copy(id = nid, content = content, effects = l.mapProperties(rekey).effects.map { it.copy(id = newId()) })
        }
        fun remap(l: Layer): Layer {
            val content = if (l.content is LayerContent.Group) LayerContent.Group(l.content.children.map { remap(it) }) else l.content
            val parent = l.parentId?.let { idMap[it] ?: it }
            return l.copy(parentId = parent, content = content)
        }
        return remap(fresh(layer))
    }

    /** Duplicates layers directly above the originals. Returns the new project and the new ids. */
    fun duplicateLayers(project: Project, ids: Set<String>): Pair<Project, List<String>> {
        var p = project
        val created = ArrayList<String>()
        for (id in ids) {
            val (found, groupId) = containerOf(p, id)
            if (!found) continue
            val original = p.findLayer(id) ?: continue
            val copy = cloneWithNewIds(original).copy(parentId = original.parentId)
            p = addLayer(p, copy, groupId, original.track + 1)
            created += copy.id
        }
        return p to created
    }

    // ---------------------------------------------------------------- split / trim

    /** Splits the layer at absolute (container-relative) time [atUs]. Returns the project and the id of the right half, or null. */
    fun splitLayer(project: Project, id: String, atUs: TimeUs): Pair<Project, String?> {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project to null
        val siblings = siblingsOf(project, groupId)
        val layer = siblings.first { it.id == id }
        val local = atUs - layer.startUs
        if (local < Layer.MIN_LAYER_US || layer.durationUs - local < Layer.MIN_LAYER_US) return project to null
        val (left, right) = splitLayerPair(layer, local)
        val list = siblings.map { if (it.id == id) left else it } + right
        return project.replaceSiblings(groupId, list) to right.id
    }

    internal fun splitLayerPair(layer: Layer, local: TimeUs): Pair<Layer, Layer> {
        fun half(pickLeft: Boolean) = layer.mapProperties(object : PropertyTransform {
            override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>): AnimatedProperty<T> {
                val (l, r) = property.splitAt(local, space)
                return if (pickLeft) l else r
            }
        })
        // Transisi masuk tetap di potongan kiri, transisi keluar pindah ke potongan kanan (titik potong tidak bertransisi).
        var left = half(true).copy(durationUs = local, transitionOut = null)
        val rightBase = half(false)
        var right = rightBase.copy(
            id = newId(),
            startUs = layer.startUs + local,
            durationUs = layer.durationUs - local,
            effects = rightBase.effects.map { it.copy(id = newId()) },
            transitionIn = null,
        )

        val speed = layer.timeRemap.speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED).toDouble()
        val consumed = (local * speed).toLong()
        val src = layer.source
        if (layer.content.isMedia) {
            when {
                layer.timeRemap.freezeAtUs != null -> Unit
                layer.timeRemap.loop -> {
                    val window = src.lengthUs.coerceAtLeast(1L)
                    right = right.copy(timeRemap = layer.timeRemap.copy(phaseUs = (layer.timeRemap.phaseUs + consumed) % window))
                }
                !layer.timeRemap.reverse -> {
                    val cut = (src.inUs + consumed).coerceIn(src.inUs + 1, maxOf(src.inUs + 1, src.outUs - 1))
                    left = left.copy(source = SourceRange(src.inUs, cut))
                    right = right.copy(source = SourceRange(cut, src.outUs))
                }
                else -> {
                    val cut = (src.outUs - consumed).coerceIn(src.inUs + 1, maxOf(src.inUs + 1, src.outUs - 1))
                    left = left.copy(source = SourceRange(cut, src.outUs))
                    right = right.copy(source = SourceRange(src.inUs, cut))
                }
            }
        } else {
            left = left.copy(source = SourceRange(0L, left.durationUs))
            right = right.copy(source = SourceRange(0L, right.durationUs))
        }
        // The cut is hard, so only the outer audio fades survive.
        left = left.withAudio { it.copy(fadeOutUs = 0L) }
        right = right.withAudio { it.copy(fadeInUs = 0L) }
        // Group children: the right half gets fresh copies re-based to its start (children may start before the
        // group start afterwards; the group clips them). The left half keeps children that start before the cut.
        val lc = layer.content
        if (lc is LayerContent.Group) {
            val surviving = lc.children.filter { it.endUs > local }
            val clones = surviving.map { cloneWithNewIds(it).copy(startUs = it.startUs - local) }
            val idMap = surviving.indices.associate { surviving[it].id to clones[it].id }
            val relinked = clones.mapIndexed { i, c -> c.copy(parentId = surviving[i].parentId?.let { idMap[it] }) }
            right = right.copy(content = LayerContent.Group(relinked))
            val leftKids = lc.children.filter { it.startUs < local }
            left = left.copy(content = LayerContent.Group(listOf(leftKids).first().let { k ->
                val ids = k.map { it.id }.toSet()
                k.map { c -> if (c.parentId != null && c.parentId !in ids) c.copy(parentId = null) else c }
            }))
        }
        return left to right
    }

    private fun Layer.withAudio(f: (AudioSettings) -> AudioSettings): Layer = when (val c = content) {
        is LayerContent.Video -> copy(content = c.copy(audio = f(c.audio)))
        is LayerContent.Audio -> copy(content = c.copy(audio = f(c.audio)))
        else -> this
    }

    /** Longest duration the media of [layer] can fill without looping, or null if unbounded. */
    private fun maxMediaDuration(layer: Layer): TimeUs? {
        val sourceDur = layer.content.sourceDurationUs() ?: return null
        if (layer.timeRemap.loop || layer.timeRemap.freezeAtUs != null) return null
        val speed = layer.timeRemap.speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED).toDouble()
        return if (!layer.timeRemap.reverse) ((sourceDur - layer.source.inUs) / speed).toLong()
        else (layer.source.outUs / speed).toLong()
    }

    /** Layer-level start trim: returns the layer with its start edge moved to [newStartUs] (never below 0). */
    fun trimStartLayer(layer: Layer, newStartUs: TimeUs): Layer {
        var delta = (newStartUs - layer.startUs).coerceIn(-layer.startUs, layer.durationUs - Layer.MIN_LAYER_US)
        val speed = layer.timeRemap.speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED).toDouble()
        var src = layer.source
        var remap = layer.timeRemap
        if (layer.content.isMedia) {
            val consumed = (delta * speed).toLong()
            when {
                remap.freezeAtUs != null -> Unit
                remap.loop -> {
                    val window = src.lengthUs.coerceAtLeast(1L)
                    remap = remap.copy(phaseUs = Math.floorMod(remap.phaseUs + consumed, window))
                }
                !remap.reverse -> {
                    val newIn = (src.inUs + consumed).coerceIn(0L, maxOf(0L, src.outUs - 1))
                    if (newIn != src.inUs + consumed) delta = ((newIn - src.inUs) / speed).toLong()
                    src = SourceRange(newIn, src.outUs)
                }
                else -> {
                    val limit = layer.content.sourceDurationUs() ?: Long.MAX_VALUE
                    val newOut = (src.outUs - consumed).coerceIn(src.inUs + 1, limit)
                    if (newOut != src.outUs - consumed) delta = ((src.outUs - newOut) / speed).toLong()
                    src = SourceRange(src.inUs, newOut)
                }
            }
        }
        val newDuration = layer.durationUs - delta
        return layer.shiftedBy(delta).copy(
            durationUs = newDuration,
            source = if (layer.content.isMedia) src else SourceRange(0L, newDuration),
            timeRemap = remap,
        )
    }

    /** Layer-level end trim: returns the layer with its end edge at [newEndUs] (limited by the source for plain media). */
    fun trimEndLayer(layer: Layer, newEndUs: TimeUs): Layer {
        var duration = (newEndUs - layer.startUs).coerceAtLeast(Layer.MIN_LAYER_US)
        maxMediaDuration(layer)?.let { duration = minOf(duration, maxOf(it, Layer.MIN_LAYER_US)) }
        val speed = layer.timeRemap.speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED).toDouble()
        val src = layer.source
        val newSource = when {
            !layer.content.isMedia -> SourceRange(0L, duration)
            layer.timeRemap.freezeAtUs != null || layer.timeRemap.loop -> src
            !layer.timeRemap.reverse ->
                SourceRange(src.inUs, (src.inUs + (duration * speed).toLong()).coerceAtMost(layer.content.sourceDurationUs() ?: Long.MAX_VALUE))
            else -> SourceRange((src.outUs - (duration * speed).toLong()).coerceAtLeast(0L), src.outUs)
        }
        return layer.copy(durationUs = duration, source = newSource)
    }

    /** Trims (or extends) the start edge to [newStartUs]. Keyframes stay glued to the content. */
    fun trimStart(project: Project, id: String, newStartUs: TimeUs): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val trimmed = trimStartLayer(siblings.first { it.id == id }, newStartUs)
        return project.replaceSiblings(groupId, siblings.placed(trimmed, trimmed.track))
    }

    /** Trims (or extends) the end edge to [newEndUs]. */
    fun trimEnd(project: Project, id: String, newEndUs: TimeUs): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val trimmed = trimEndLayer(siblings.first { it.id == id }, newEndUs)
        return project.replaceSiblings(groupId, siblings.placed(trimmed, trimmed.track))
    }

    /** Moves the layer's start by [delta] while keeping animation attached to the content. */
    private fun Layer.shiftedBy(delta: TimeUs): Layer {
        val shifted = mapProperties(object : PropertyTransform {
            override fun <T> apply(property: AnimatedProperty<T>, space: ValueSpace<T>) = property.shifted(-delta)
        })
        val kids = (shifted.content as? LayerContent.Group)?.let { g ->
            LayerContent.Group(g.children.map { it.copy(startUs = it.startUs - delta) })
        }
        return shifted.copy(startUs = startUs + delta, content = kids ?: shifted.content)
    }

    // ---------------------------------------------------------------- speed / time

    /** Changes constant speed, keeping the source window and adjusting timeline length. */
    fun setSpeed(project: Project, id: String, speed: Float): Project {
        val s = speed.coerceIn(Layer.MIN_SPEED, Layer.MAX_SPEED)
        return updateLayer(project, id) { l ->
            val remap = l.timeRemap.copy(speed = s)
            val updated = l.copy(timeRemap = remap)
            if (l.content.isMedia && !remap.loop && remap.freezeAtUs == null) updated.copy(durationUs = updated.naturalDurationUs()) else updated
        }
    }

    fun setReverse(project: Project, id: String, reverse: Boolean): Project =
        updateLayer(project, id) { it.copy(timeRemap = it.timeRemap.copy(reverse = reverse)) }

    fun setLoop(project: Project, id: String, loop: Boolean): Project =
        updateLayer(project, id) { it.copy(timeRemap = it.timeRemap.copy(loop = loop, phaseUs = 0L)) }

    /**
     * Freezes the frame at the playhead: splits the layer and inserts a freeze layer of [freezeDurationUs]
     * between the two halves, pushing the right half later on its lane.
     */
    fun freezeFrame(project: Project, id: String, atUs: TimeUs, freezeDurationUs: TimeUs): Project {
        val layer = project.findLayer(id) ?: return project
        if (layer.content !is LayerContent.Video && layer.content !is LayerContent.AnimatedImage) return project
        val local = atUs - layer.startUs
        val frame = layer.sourceTimeAt(local)
        val (split, rightId) = splitLayer(project, id, atUs)
        if (rightId == null) return project
        val freezeLen = freezeDurationUs.coerceAtLeast(Layer.MIN_LAYER_US)
        val p = updateLayer(split, rightId) { it.copy(startUs = it.startUs + freezeLen) }
        val frozen = cloneWithNewIds(layer).copy(
            startUs = atUs,
            durationUs = freezeLen,
            timeRemap = TimeRemap(freezeAtUs = frame),
        ).withAudio { it.copy(muted = true) }
        val (_, groupId) = containerOf(p, id)
        return addLayer(p, frozen, groupId, layer.track)
    }

    // ---------------------------------------------------------------- groups & parenting

    /** Groups sibling layers. All ids must live in the same container. Returns the project and the group id. */
    fun groupLayers(project: Project, ids: Set<String>, groupName: String): Pair<Project, String?> {
        if (ids.size < 1) return project to null
        val containers = ids.map { containerOf(project, it) }
        if (containers.any { !it.first }) return project to null
        val groupId = containers.first().second
        if (containers.any { it.second != groupId }) return project to null
        val siblings = siblingsOf(project, groupId)
        val members = siblings.filter { it.id in ids }
        if (members.isEmpty()) return project to null
        val start = members.minOf { it.startUs }
        val end = members.maxOf { it.endUs }
        val topTrack = members.maxOf { it.track }
        val center = project.canvas.center
        val kids = members.map { m ->
            val moved = m.copy(
                startUs = m.startUs - start,
                parentId = if (m.parentId != null && m.parentId in ids) m.parentId else null,
                transform = m.transform.copy(position = m.transform.position.mapValues { it - center }),
            )
            moved
        }
        val group = Layer(
            name = groupName,
            content = LayerContent.Group(kids),
            size = project.canvas.size,
            durationUs = end - start,
            startUs = start,
            track = topTrack,
            source = SourceRange(0L, end - start),
            transform = Transform(position = constant(center)),
        )
        val remaining = siblings.filter { it.id !in ids }.map { s ->
            if (s.parentId != null && s.parentId in ids) s.copy(parentId = null) else s
        }
        val list = remaining.map { if (it.track >= topTrack) it.copy(track = it.track + 1) else it } + group
        return project.replaceSiblings(groupId, list) to group.id
    }

    /**
     * Dissolves a group. Children inherit the group's position, scale and rotation (evaluated at the group's start),
     * so layout is preserved when the group was not animated. Children are clipped to the group's time window.
     */
    fun ungroup(project: Project, groupLayerId: String): Pair<Project, List<String>> {
        val (found, containerId) = containerOf(project, groupLayerId)
        if (!found) return project to emptyList()
        val siblings = siblingsOf(project, containerId)
        val group = siblings.first { it.id == groupLayerId }
        val content = group.content as? LayerContent.Group ?: return project to emptyList()
        val frame = FrameEvaluator.ownFrame(group, 0L)
        val rot = group.transform.rotation.at(0L)
        val scale = group.transform.scale.at(0L)
        val groupOpacity = group.transform.opacity.at(0L)
        val lanes = content.children.map { it.track }.distinct().sorted()
        val moved = content.children.mapNotNull { c ->
            // Window of the group in the child's own time base: [0, group.duration].
            if (c.endUs <= 0L || c.startUs >= group.durationUs) return@mapNotNull null
            var clipped = c
            if (clipped.startUs < 0L) clipped = trimStartLayer(clipped, 0L)
            clipped = trimEndLayer(clipped, minOf(clipped.endUs, group.durationUs))
            clipped.copy(
                startUs = clipped.startUs + group.startUs,
                track = group.track + lanes.indexOf(c.track),
                blendMode = if (c.blendMode == BlendMode.NORMAL) group.blendMode else c.blendMode,
                transform = c.transform.copy(
                    position = c.transform.position.mapValues { frame.map(it) },
                    scale = c.transform.scale.mapValues { Vec2(it.x * scale.x, it.y * scale.y) },
                    rotation = c.transform.rotation.mapValues { it + rot },
                    opacity = c.transform.opacity.mapValues { it * groupOpacity },
                ),
                effects = c.effects + group.effects,
                parentId = c.parentId ?: group.parentId,
            )
        }
        val shift = (lanes.size - 1).coerceAtLeast(0)
        val others = siblings.filter { it.id != groupLayerId }.map { if (it.track > group.track) it.copy(track = it.track + shift) else it }
        return project.replaceSiblings(containerId, others + moved) to moved.map { it.id }
    }

    /**
     * Sets a parent for [id] so it follows the parent's transform. The child's current position is converted
     * so its appearance does not jump (exact for static parents).
     */
    fun setParent(project: Project, id: String, parentId: String?, atUs: TimeUs): Project {
        val (found, groupId) = containerOf(project, id)
        if (!found) return project
        val siblings = siblingsOf(project, groupId)
        val child = siblings.firstOrNull { it.id == id } ?: return project
        if (parentId == child.id) return project
        if (parentId != null && siblings.none { it.id == parentId }) return project
        if (parentId != null && wouldCycle(siblings, id, parentId)) return project
        fun frameOf(l: Layer?, depth: Int = 0): Affine {
            if (l == null || depth > 16) return Affine.IDENTITY
            val up = l.parentId?.let { pid -> siblings.firstOrNull { it.id == pid } }
            return frameOf(up, depth + 1) * FrameEvaluator.ownFrame(l, atUs - l.startUs)
        }
        val oldParent = child.parentId?.let { pid -> siblings.firstOrNull { it.id == pid } }
        val newParent = parentId?.let { pid -> siblings.firstOrNull { it.id == pid } }
        val inverse = frameOf(newParent).inverse()
        val updated = if (inverse != null) {
            val delta = inverse * frameOf(oldParent)
            val sx = kotlin.math.hypot(delta.a, delta.b)
            val sy = kotlin.math.hypot(delta.c, delta.d)
            val rot = delta.rotationDeg
            child.copy(
                parentId = parentId,
                transform = child.transform.copy(
                    position = child.transform.position.mapValues { delta.map(it) },
                    scale = child.transform.scale.mapValues { Vec2(it.x * sx, it.y * sy) },
                    rotation = child.transform.rotation.mapValues { it + rot },
                ),
            )
        } else child.copy(parentId = parentId)
        return project.replaceSiblings(groupId, siblings.map { if (it.id == id) updated else it })
    }

    private fun wouldCycle(siblings: List<Layer>, id: String, newParentId: String): Boolean {
        var cursor: String? = newParentId
        var guard = 0
        while (cursor != null && guard++ < 64) {
            if (cursor == id) return true
            cursor = siblings.firstOrNull { it.id == cursor }?.parentId
        }
        return false
    }

    // ---------------------------------------------------------------- project level

    fun setCanvas(project: Project, canvas: CanvasSpec): Project = project.copy(canvas = canvas.evenSized())

    fun addMarker(project: Project, marker: Marker): Project =
        project.copy(markers = (project.markers.filter { it.id != marker.id } + marker).sortedBy { it.timeUs })

    fun removeMarker(project: Project, id: String): Project = project.copy(markers = project.markers.filter { it.id != id })

    fun moveMarker(project: Project, id: String, timeUs: TimeUs): Project =
        project.copy(markers = project.markers.map { if (it.id == id) it.copy(timeUs = timeUs.coerceAtLeast(0L)) else it }.sortedBy { it.timeUs })

    fun addSwatch(project: Project, color: ArgbColor): Project =
        if (color in project.swatches) project else project.copy(swatches = (listOf(color) + project.swatches).take(24))

    fun removeSwatch(project: Project, color: ArgbColor): Project = project.copy(swatches = project.swatches - color)
}

/** Source media length of media content, or null for generated content. */
fun LayerContent.sourceDurationUs(): TimeUs? = when (this) {
    is LayerContent.Video -> sourceDurationUs
    is LayerContent.Audio -> sourceDurationUs
    is LayerContent.AnimatedImage -> sourceDurationUs
    else -> null
}
