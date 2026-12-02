package app.dinduy.frame.model

/** One evaluated effect. */
data class ResolvedEffect(val kind: EffectKind, val amount: Float)

/** Content of a [RenderItem] with every animated value resolved. */
sealed interface ResolvedContent {
    /** Video, image or animated image; pixels come from the source at [RenderItem.sourceTimeUs]. */
    data class Media(val content: LayerContent) : ResolvedContent
    data class Text(val text: ResolvedText) : ResolvedContent
    data class Shape(val shape: ResolvedShape) : ResolvedContent

    /** Applies [RenderItem.effects] to everything drawn before it. */
    data object Adjustment : ResolvedContent
}

/**
 * One drawable thing at one instant. [matrix] maps layer box pixels (0..size) to canvas pixels and already
 * includes parenting and group transforms. Preview and export both draw from this.
 */
data class RenderItem(
    val layer: Layer,
    val localTimeUs: TimeUs,
    val sourceTimeUs: TimeUs,
    val matrix: Affine,
    val opacity: Float,
    val crop: Insets,
    val blendMode: BlendMode,
    val effects: List<ResolvedEffect>,
    val content: ResolvedContent,
    /** Transisi masuk/keluar yang sedang berjalan untuk layer ini (null = tidak ada). */
    val transition: ResolvedTransition? = null,
)

/** All items for one frame, ordered bottom to top. */
data class FrameDescription(val timeUs: TimeUs, val canvas: CanvasSpec, val items: List<RenderItem>)

/**
 * Turns a [Project] into drawable [RenderItem]s for a time. Pure and deterministic.
 * Group blend mode and effects are pushed down to children (no offscreen isolation).
 */
object FrameEvaluator {
    private const val MAX_PARENT_DEPTH = 16

    fun evaluate(project: Project, timeUs: TimeUs): FrameDescription {
        val soloActive = project.allLayers().any { it.solo }
        val out = ArrayList<RenderItem>()
        collect(
            list = project.layers,
            containerTimeUs = timeUs,
            containerFrame = Affine.IDENTITY,
            containerOpacity = 1f,
            containerBlend = BlendMode.NORMAL,
            containerEffects = emptyList(),
            soloActive = soloActive,
            soloInherited = false,
            out = out,
        )
        return FrameDescription(timeUs, project.canvas, out)
    }

    /** Layers of one container ordered bottom to top. */
    fun drawOrder(list: List<Layer>): List<Layer> =
        list.withIndex().sortedWith(compareBy({ it.value.track }, { it.index })).map { it.value }

    private fun collect(
        list: List<Layer>,
        containerTimeUs: TimeUs,
        containerFrame: Affine,
        containerOpacity: Float,
        containerBlend: BlendMode,
        containerEffects: List<ResolvedEffect>,
        soloActive: Boolean,
        soloInherited: Boolean,
        out: MutableList<RenderItem>,
    ) {
        val byId = list.associateBy { it.id }
        val frameCache = HashMap<String, Affine>()
        for (layer in drawOrder(list)) {
            if (layer.hidden) continue
            if (!layer.isActiveAt(containerTimeUs)) continue
            val solo = soloInherited || layer.solo
            val isGroup = layer.content is LayerContent.Group
            if (soloActive && !solo && !(isGroup && groupContainsSolo(layer))) continue
            val local = layer.localTime(containerTimeUs)
            val frame = frameFor(layer, byId, containerTimeUs, containerFrame, frameCache, 0)
            val opacity = (containerOpacity * layer.transform.opacity.at(local).coerceIn(0f, 1f))
            val blend = if (layer.blendMode == BlendMode.NORMAL) containerBlend else layer.blendMode
            val effects = layer.effects.filter { it.enabled }
                .map { ResolvedEffect(it.kind, it.amount.at(local)) } + containerEffects
            when (val c = layer.content) {
                is LayerContent.Group -> {
                    val groupFrame = parentSpace(layer, local, frame)
                    collect(
                        list = c.children,
                        containerTimeUs = local,
                        containerFrame = groupFrame,
                        containerOpacity = opacity,
                        containerBlend = blend,
                        containerEffects = effects,
                        soloActive = soloActive,
                        soloInherited = solo,
                        out = out,
                    )
                }
                is LayerContent.Audio -> Unit
                else -> out += buildItem(layer, local, frame, opacity, blend, effects, c)
            }
        }
    }

    private fun groupContainsSolo(group: Layer): Boolean =
        (group.content as? LayerContent.Group)?.children?.any {
            it.solo || (it.content is LayerContent.Group && groupContainsSolo(it))
        } ?: false

    private fun buildItem(
        layer: Layer,
        local: TimeUs,
        frame: Affine,
        opacity: Float,
        blend: BlendMode,
        effects: List<ResolvedEffect>,
        content: LayerContent,
    ): RenderItem {
        val anchor = layer.transform.anchor.at(local)
        val matrix = frame * Affine.translate(-anchor.x * layer.size.x, -anchor.y * layer.size.y)
        val resolved: ResolvedContent = when (content) {
            is LayerContent.Text -> ResolvedContent.Text(content.spec.resolve(local))
            is LayerContent.Shape -> ResolvedContent.Shape(content.spec.resolve(local))
            LayerContent.Adjustment -> ResolvedContent.Adjustment
            else -> ResolvedContent.Media(content)
        }
        val source = if (content.isMedia) layer.sourceTimeAt(local) else 0L
        return RenderItem(
            layer = layer,
            localTimeUs = local,
            sourceTimeUs = source,
            matrix = matrix,
            opacity = opacity,
            crop = layer.transform.crop.at(local).sanitized(),
            blendMode = blend,
            effects = effects,
            content = resolved,
            transition = resolveTransition(layer, local),
        )
    }

    /** The transform of a layer about its anchor (without the anchor shift), including its parent chain. */
    private fun frameFor(
        layer: Layer,
        siblings: Map<String, Layer>,
        containerTimeUs: TimeUs,
        containerFrame: Affine,
        cache: HashMap<String, Affine>,
        depth: Int,
    ): Affine {
        cache[layer.id]?.let { return it }
        val parent = layer.parentId?.let { siblings[it] }
        val base = if (parent != null && parent.id != layer.id && depth < MAX_PARENT_DEPTH) {
            val parentFrame = frameFor(parent, siblings, containerTimeUs, containerFrame, cache, depth + 1)
            parentSpace(parent, parent.localTime(containerTimeUs), parentFrame)
        } else containerFrame
        val local = layer.localTime(containerTimeUs)
        val frame = base * ownFrame(layer, local)
        cache[layer.id] = frame
        return frame
    }

    /** Space in which children (parented layers or group members) are positioned: origin at the layer's anchor. */
    private fun parentSpace(layer: Layer, local: TimeUs, frame: Affine): Affine = frame

    /** position * rotation * skew * scale(with flips) of a layer at layer-local time [local]. */
    fun ownFrame(layer: Layer, local: TimeUs): Affine {
        val t = layer.transform
        val p = t.position.at(local)
        val s = t.scale.at(local)
        val r = t.rotation.at(local)
        val k = t.skew.at(local)
        val sx = s.x * (if (t.flipH) -1f else 1f)
        val sy = s.y * (if (t.flipV) -1f else 1f)
        return Affine.translate(p.x, p.y) * Affine.rotate(r) * Affine.skew(k.x, k.y) * Affine.scale(sx, sy)
    }
}
