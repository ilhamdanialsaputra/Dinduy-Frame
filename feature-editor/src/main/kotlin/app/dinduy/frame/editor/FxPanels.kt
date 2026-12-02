package app.dinduy.frame.editor

import android.graphics.Bitmap
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.FilterPresets
import app.dinduy.frame.engine.FrameImage
import app.dinduy.frame.model.EffectInstance
import app.dinduy.frame.model.EffectKind
import app.dinduy.frame.model.FloatSpace
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.TransitionKind
import app.dinduy.frame.model.TransitionSpec
import app.dinduy.frame.model.constant
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.bounceClick
import app.dinduy.frame.ui.R as UiR
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------- filter

/** Filter: deretan tile yang menampilkan frame SAAT INI dengan filter tersebut (pilih dengan melihat, bukan membaca). */
@Composable
internal fun ColumnScope.FiltersContent(vm: EditorViewModel, layer: Layer, frame: State<FrameImage?>?) {
    val active = layer.effects.firstOrNull { it.kind.isFilter }
    val filters = remember { EffectKind.entries.filter { it.isFilter } }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item(key = "none") {
            FilterTile(null, active == null, frame, stringResource(UiR.string.filter_none)) {
                vm.editLayers("filter") { l, _ -> l.copy(effects = l.effects.filter { !it.kind.isFilter }) }
            }
        }
        items(filters, key = { it.name }) { k ->
            FilterTile(k, active?.kind == k, frame, stringResource(effectLabel(k))) {
                vm.editLayers("filter") { l, _ -> l.copy(effects = l.effects.filter { !it.kind.isFilter } + EffectInstance(k, constant(1f))) }
            }
        }
    }
    if (active != null) {
        val v = active.amount.valueAt(0L, FloatSpace)
        EditSlider(
            vm, "filter_amount", stringResource(UiR.string.filter_intensity), "${(v * 100).roundToInt()}%", v, 0f..1f,
            { nv ->
                vm.editLayers("filter_amount") { l, _ ->
                    l.copy(effects = l.effects.map { x -> if (x.id == active.id) x.copy(amount = constant(nv)) else x })
                }
            },
        )
    }
}

@Composable
private fun FilterTile(kind: EffectKind?, selected: Boolean, frame: State<FrameImage?>?, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val cf = remember(kind) { kind?.let { ColorFilter.colorMatrix(ColorMatrix(FilterPresets.matrix(it, 1f).array)) } }
    val radius by animateDpAsState(if (selected) 30.dp else 16.dp, FrameMotion.playful(), label = "tileRadius")
    val shape = RoundedCornerShape(radius)
    Column(Modifier.width(72.dp).bounceClick(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(72.dp).clip(shape).then(if (selected) Modifier.border(3.dp, cs.primary, shape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) { drawFilterPreview(frame?.value?.bitmap, cf) }
            if (kind == null) Icon(Icons.Rounded.Close, null, Modifier.size(22.dp), tint = Color.White)
        }
        // Nama hanya untuk yang terpilih.
        Text(
            label, Modifier.padding(top = 4.dp).graphicsLayer { alpha = if (selected) 1f else 0f },
            style = MaterialTheme.typography.labelSmall, maxLines = 1,
        )
    }
}

private fun DrawScope.drawFilterPreview(bmp: Bitmap?, cf: ColorFilter?) {
    if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
        val side = minOf(bmp.width, bmp.height)
        drawImage(
            bmp.asImageBitmap(),
            srcOffset = IntOffset((bmp.width - side) / 2, (bmp.height - side) / 2), srcSize = IntSize(side, side),
            dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)), colorFilter = cf,
        )
    } else {
        drawRect(Brush.linearGradient(listOf(Color(0xFFFFB86B), Color(0xFF6B8CFF))), colorFilter = cf)
    }
}

// ---------------------------------------------------------------------------------------------- transisi

/** Transisi masuk / keluar. Tiap tile memutar mini-animasi dari transisinya, jadi tidak perlu nama. */
@Composable
internal fun TransitionsPanel(vm: EditorViewModel, layer: Layer) {
    var outgoing by remember { mutableStateOf(false) }
    val current = if (outgoing) layer.transitionOut else layer.transitionIn
    fun set(spec: TransitionSpec?) {
        vm.editLayers("transition") { l, _ -> if (outgoing) l.copy(transitionOut = spec) else l.copy(transitionIn = spec) }
    }
    val inf = rememberInfiniteTransition(label = "trGlyph")
    val progress = inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p")
    PanelBody {
        ConnectedToggleGroup(
            listOf(stringResource(UiR.string.tr_in), stringResource(UiR.string.tr_out)),
            if (outgoing) 1 else 0, { outgoing = it == 1 }, Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.size(8.dp))
        val cells: List<TransitionKind?> = listOf<TransitionKind?>(null) + TransitionKind.entries
        for (row in cells.chunked(4)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in row) {
                    TransitionTile(
                        k, if (k == null) current == null else current?.kind == k, progress, Modifier.weight(1f),
                    ) { set(if (k == null) null else TransitionSpec(k, current?.durationUs ?: TransitionSpec.DEFAULT_US)) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (current != null) {
            val seconds = current.durationUs / 1_000_000f
            EditSlider(
                vm, "tr_duration", stringResource(UiR.string.tr_duration), "%.1f s".format(seconds), seconds, 0.1f..3f,
                { v -> set(current.copy(durationUs = (v * 1_000_000f).toLong().coerceIn(TransitionSpec.MIN_US, TransitionSpec.MAX_US))) },
            )
        }
    }
}

@Composable
private fun TransitionTile(kind: TransitionKind?, selected: Boolean, progress: State<Float>, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val radius by animateDpAsState(if (selected) 28.dp else 14.dp, FrameMotion.playful(), label = "trRadius")
    val shape = RoundedCornerShape(radius)
    val a = cs.primary
    val b = cs.tertiary
    Box(
        modifier.aspectRatio(1f).bounceClick(onClick = onClick).clip(shape).background(cs.surfaceContainerHighest)
            .then(if (selected) Modifier.border(3.dp, cs.primary, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (kind == null) {
            Icon(Icons.Rounded.Close, null, Modifier.size(22.dp), tint = cs.onSurfaceVariant)
        } else {
            Canvas(Modifier.fillMaxSize()) { drawTransitionGlyph(kind, progress.value, a, b) }
        }
    }
}

/** Gambaran kasar tiap transisi (bukan shader aslinya) untuk ikon tile. */
private fun DrawScope.drawTransitionGlyph(kind: TransitionKind, p: Float, a: Color, b: Color) {
    val w = size.width
    val h = size.height
    val baseIsB = kind == TransitionKind.CROSSWARP || kind == TransitionKind.SIMPLE_ZOOM || kind == TransitionKind.CROSS_ZOOM ||
        kind == TransitionKind.SLIDE_UP || kind == TransitionKind.SLIDE_DOWN || kind == TransitionKind.DREAMY
    drawRect(if (baseIsB) b else a)
    when (kind) {
        TransitionKind.FADE -> drawRect(b, alpha = p)
        TransitionKind.DIP_TO_BLACK -> {
            drawRect(if (p < 0.5f) a else b)
            drawRect(Color.Black, alpha = 1f - abs(2f * p - 1f))
        }
        TransitionKind.WIPE_LEFT -> clipRect(left = w * (1f - p), right = w) { drawRect(b) }
        TransitionKind.WIPE_RIGHT -> clipRect(left = 0f, right = w * p) { drawRect(b) }
        TransitionKind.SLIDE_UP -> translate(top = -h * p) { drawRect(a) }
        TransitionKind.SLIDE_DOWN -> translate(top = h * p) { drawRect(a) }
        TransitionKind.DIRECTIONAL_WIPE -> {
            val x0 = (p * 1.3f - 0.3f) * w
            val path = Path().apply { moveTo(0f, 0f); lineTo(x0 + 0.3f * w, 0f); lineTo(x0, h); lineTo(0f, h); close() }
            clipPath(path) { drawRect(b) }
        }
        TransitionKind.CROSSWARP -> scale(1f - 0.4f * p) { drawRect(a, alpha = 1f - p) }
        TransitionKind.CIRCLE_OPEN -> drawCircle(b, radius = p * 0.75f * w, center = Offset(w / 2f, h / 2f))
        TransitionKind.RADIAL -> drawArc(b, -90f, 360f * p, true, Offset(-w * 0.225f, -h * 0.225f), Size(w * 1.45f, h * 1.45f))
        TransitionKind.SIMPLE_ZOOM, TransitionKind.CROSS_ZOOM -> scale(1f + 1.2f * p) { drawRect(a, alpha = 1f - p) }
        TransitionKind.DREAMY -> for (i in 0 until 6) {
            clipRect(top = h * i / 6f, bottom = h * (i + 1) / 6f) {
                translate(left = sin(p * 6f + i) * 0.1f * w) { drawRect(a, alpha = 1f - p) }
            }
        }
        TransitionKind.RIPPLE -> {
            drawRect(b, alpha = p * p)
            for (i in 0..2) drawCircle(b, radius = (p + i * 0.18f) * 0.7f * w, center = Offset(w / 2f, h / 2f), alpha = 1f - p, style = Stroke(width = w * 0.06f))
        }
        TransitionKind.PIXELIZE -> for (cy in 0 until 4) for (cx in 0 until 4) {
            if (((cx * 7 + cy * 13) % 16) / 16f < p) drawRect(b, Offset(cx * w / 4f, cy * h / 4f), Size(w / 4f + 1f, h / 4f + 1f))
        }
        TransitionKind.POLKA_DOTS -> for (cy in 0 until 3) for (cx in 0 until 3) {
            drawCircle(b, radius = p * w / 6f * 1.35f, center = Offset((cx + 0.5f) * w / 3f, (cy + 0.5f) * h / 3f))
        }
        TransitionKind.LINEAR_BLUR -> for (i in 0 until 5) {
            drawRect(b, Offset(w * i / 5f, 0f), Size(w / 5f + 1f, h), alpha = (p * 1.6f - i * 0.12f).coerceIn(0f, 1f))
        }
        TransitionKind.GLITCH -> for (i in 0 until 5) {
            val show = ((i * 37) % 10) / 10f < p
            val shift = (if (i % 2 == 0) 1f else -1f) * 0.08f * w * (1f - abs(2f * p - 1f))
            clipRect(top = h * i / 5f, bottom = h * (i + 1) / 5f) { translate(left = shift) { drawRect(if (show) b else a) } }
        }
    }
}

// ---------------------------------------------------------------------------------------------- AI

/** Bagian "AI offline" di panel Efek: hapus latar belakang gambar dengan ONNX Runtime. */
@Composable
internal fun AiSection(vm: EditorViewModel, layer: Layer, onImportModel: () -> Unit) {
    SectionTitle("AI")
    EqualRow {
        PillButton(
            stringResource(UiR.string.ai_cutout),
            { if (layer.content is LayerContent.Image) vm.cutoutBackground(layer.id, onImportModel) else vm.toast(UiR.string.ai_image_only) },
            Modifier.weight(1f), Icons.Rounded.AutoFixHigh, PillTone.TONAL,
        )
    }
}
