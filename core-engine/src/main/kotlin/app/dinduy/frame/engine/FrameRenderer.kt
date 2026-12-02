package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build
import androidx.annotation.RequiresApi
import app.dinduy.frame.model.Affine
import app.dinduy.frame.model.FrameDescription
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.RenderItem
import app.dinduy.frame.model.ResolvedContent
import app.dinduy.frame.model.ResolvedFill
import app.dinduy.frame.model.ResolvedTransition
import app.dinduy.frame.model.ShapeKind
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import android.graphics.BlendMode as GfxBlend
import app.dinduy.frame.model.BlendMode as FrameBlend

/**
 * The ONE renderer used by preview, still export, PNG sequence, GIF and video export, so what you see is what you get.
 * It draws a [FrameDescription] (already evaluated by the model) with a software Canvas.
 * Use one instance per thread and call [release] when done.
 */
class FrameRenderer(
    context: Context,
    private val sources: MediaSources,
    private val pool: BitmapPool = BitmapPool(),
    resolver: UriResolver = UriResolver.Identity,
) {
    private val fonts = FontProvider(context, resolver)
    private val text = TextRenderer(fonts)
    private val effects = EffectProcessor(pool)

    /** Measures the height needed by a text layer at [width] (for auto-sizing). */
    fun textHeight(resolved: app.dinduy.frame.model.ResolvedText, width: Float): Float = text.measureHeight(resolved, width)

    /**
     * Renders [frame] into [target], which is cleared first. [scale] is target pixels per canvas pixel
     * (1 = full resolution). [mediaDetail] > 1 asks for sharper decoded media than strictly needed.
     */
    fun render(frame: FrameDescription, target: Bitmap, scale: Float, mediaDetail: Float = 1f) {
        val canvas = Canvas(target)
        canvas.drawColor(frame.canvas.background.argb, PorterDuff.Mode.SRC)
        for (item in frame.items) {
            try {
                drawItem(canvas, target, item, scale, mediaDetail)
            } catch (e: OutOfMemoryError) {
                FrameLog.e("render", "out of memory while drawing a layer")
                pool.clear()
                sources.trim(aggressive = false)
            } catch (e: Exception) {
                FrameLog.e("render", "layer draw failed", e)
            }
        }
    }

    private fun drawItem(canvas: Canvas, target: Bitmap, item: RenderItem, scale: Float, mediaDetail: Float) {
        val w = item.layer.size.x
        val h = item.layer.size.y
        val total = Matrix().apply { setScale(scale, scale); preConcat(item.matrix.toMatrix()) }
        val opacity = (item.opacity * effects.alphaFactor(item.effects)).coerceIn(0f, 1f)
        if (opacity <= 0.002f) return
        if (item.content is ResolvedContent.Adjustment) {
            drawAdjustment(canvas, target, item, total, w, h, opacity, scale)
            return
        }
        item.transition?.let { tr ->
            drawWithTransition(canvas, target, item, tr, scale, mediaDetail)
            return
        }
        val v = FloatArray(9)
        total.getValues(v)
        val sx = hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
        val sy = hypot(v[Matrix.MSKEW_X], v[Matrix.MSCALE_Y])
        val maxSide = (max(w * sx, h * sy) * mediaDetail).toInt().coerceIn(64, 4096)

        val visualEffects = effects.hasVisualEffects(item.effects)
        // Efek yang hanya matriks warna (filter, kecerahan, dst) digambar lewat satu saveLayer berfilter: jauh lebih murah
        // daripada menyalin layer ke bitmap lalu memprosesnya lagi.
        val colorOnly = visualEffects && effects.isColorOnly(item.effects)
        val direct = opacity >= 0.998f && item.blendMode == FrameBlend.NORMAL && (!visualEffects || colorOnly)
        if (direct) {
            canvas.save()
            canvas.concat(total)
            clipCrop(canvas, item, w, h)
            val cf = if (colorOnly) effects.colorFilterOf(item.effects) else null
            if (cf != null) {
                val layerPaint = Paint().apply { colorFilter = cf }
                canvas.saveLayer(RectF(0f, 0f, w, h), layerPaint)
                drawContent(canvas, item, w, h, maxSide)
                canvas.restore()
            } else {
                drawContent(canvas, item, w, h, maxSide)
            }
            canvas.restore()
            return
        }

        val dev = RectF(0f, 0f, w, h)
        total.mapRect(dev)
        val blurPad = item.effects.filter { it.kind == app.dinduy.frame.model.EffectKind.BLUR }.sumOf { it.amount.toDouble() }.toFloat() * scale * 2f
        dev.inset(-blurPad - 1f, -blurPad - 1f)
        if (!dev.intersect(0f, 0f, target.width.toFloat(), target.height.toFloat())) return
        val left = floor(dev.left).toInt()
        val top = floor(dev.top).toInt()
        val lw = ceil(dev.right).toInt() - left
        val lh = ceil(dev.bottom).toInt() - top
        if (lw <= 0 || lh <= 0) return
        var layer = pool.obtain(lw, lh)
        val lc = Canvas(layer)
        lc.translate(-left.toFloat(), -top.toFloat())
        lc.concat(total)
        clipCrop(lc, item, w, h)
        drawContent(lc, item, w, h, maxSide)
        if (visualEffects) layer = effects.apply(layer, item.effects, scale)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (opacity * 255f).toInt().coerceIn(0, 255)
            applyBlend(this, item.blendMode)
        }
        canvas.drawBitmap(layer, left.toFloat(), top.toFloat(), paint)
        pool.release(layer)
    }

    private var gl: GlTransitions? = null

    /**
     * Transisi masuk/keluar: gambar di bawah layer ("before") dan hasil setelah layer digambar normal dicampur di GPU
     * lewat shader GL Transitions. Kalau GL tidak tersedia, jatuh ke crossfade biasa.
     */
    private fun drawWithTransition(canvas: Canvas, target: Bitmap, item: RenderItem, tr: ResolvedTransition, scale: Float, mediaDetail: Float) {
        val before = pool.obtain(target.width, target.height)
        Canvas(before).drawBitmap(target, 0f, 0f, null)
        drawItem(canvas, target, item.copy(transition = null), scale, mediaDetail)
        val from = if (tr.outgoing) target else before
        val to = if (tr.outgoing) before else target
        val g = gl ?: GlTransitions().also { gl = it }
        if (!g.run(from, to, target, tr.kind, tr.progress)) {
            val a = if (tr.outgoing) tr.progress else 1f - tr.progress
            val p = Paint().apply { alpha = (a * 255f).toInt().coerceIn(0, 255) }
            canvas.drawBitmap(before, 0f, 0f, p)
        }
        pool.release(before)
    }

    private fun drawAdjustment(canvas: Canvas, target: Bitmap, item: RenderItem, total: Matrix, w: Float, h: Float, opacity: Float, scale: Float) {
        if (!effects.hasVisualEffects(item.effects)) return
        val copy = pool.obtain(target.width, target.height)
        Canvas(copy).drawBitmap(target, 0f, 0f, null)
        val filtered = effects.apply(copy, item.effects, scale)
        val region = Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) }
        region.transform(total)
        canvas.save()
        canvas.clipPath(region)
        val paint = Paint().apply { alpha = (opacity * 255f).toInt().coerceIn(0, 255); applyBlend(this, item.blendMode) }
        canvas.drawBitmap(filtered, 0f, 0f, paint)
        canvas.restore()
        pool.release(filtered)
    }

    private fun clipCrop(canvas: Canvas, item: RenderItem, w: Float, h: Float) {
        val c = item.crop
        if (c.isEmpty) return
        canvas.clipRect(c.left * w, c.top * h, w - c.right * w, h - c.bottom * h)
    }

    private fun drawContent(canvas: Canvas, item: RenderItem, w: Float, h: Float, maxSide: Int) {
        when (val c = item.content) {
            is ResolvedContent.Text -> text.draw(canvas, c.text, w, h)
            is ResolvedContent.Shape -> drawShape(canvas, c.shape, w, h)
            is ResolvedContent.Media -> drawMedia(canvas, item, c.content, w, h, maxSide)
            ResolvedContent.Adjustment -> Unit
        }
    }

    private fun drawShape(canvas: Canvas, s: app.dinduy.frame.model.ResolvedShape, w: Float, h: Float) {
        val path = ShapePaths.build(s, w, h)
        if (ShapePaths.isOpen(s.spec.shape)) {
            val stroke = PaintFactory.stroke(s.stroke, w, h) ?: PaintFactory.fill(s.fill, w, h)?.apply {
                style = Paint.Style.STROKE
                strokeWidth = 8f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            if (stroke != null) canvas.drawPath(path, stroke)
            return
        }
        if (s.fill != ResolvedFill.None) PaintFactory.fill(s.fill, w, h)?.let { canvas.drawPath(path, it) }
        PaintFactory.stroke(s.stroke, w, h)?.let { canvas.drawPath(path, it) }
    }

    private fun drawMedia(canvas: Canvas, item: RenderItem, content: LayerContent, w: Float, h: Float, maxSide: Int) {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        when (content) {
            is LayerContent.Video -> {
                val frame = sources.videoFrameRotated(content, item.sourceTimeUs, maxSide, item.layer.id)
                if (frame == null) { if (!sources.liveMiss) placeholder(canvas, w, h) } else drawFit(canvas, frame.bitmap, frame.rotationDeg, w, h, paint)
            }
            is LayerContent.Image -> {
                val bmp = sources.image(content.uri, maxSide)
                if (bmp == null) placeholder(canvas, w, h) else drawFit(canvas, bmp, 0, w, h, paint)
            }
            is LayerContent.AnimatedImage -> {
                val m = sources.movie(content.uri)
                if (m == null || m.width() <= 0 || m.height() <= 0) placeholder(canvas, w, h) else {
                    val dur = max(1, m.duration())
                    m.setTime(((item.sourceTimeUs / 1000L) % dur).toInt())
                    canvas.save()
                    canvas.scale(w / m.width(), h / m.height())
                    m.draw(canvas, 0f, 0f)
                    canvas.restore()
                }
            }
            else -> Unit
        }
    }

    private fun placeholder(canvas: Canvas, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = 0xFF2B2B2B.toInt() })
    }

    private fun drawFit(canvas: Canvas, bmp: Bitmap, rotationDeg: Int, w: Float, h: Float, paint: Paint) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val quarter = (rotationDeg / 90) % 2 != 0
        val rw = if (quarter) bh else bw
        val rh = if (quarter) bw else bh
        val m = Matrix()
        m.postTranslate(-bw / 2f, -bh / 2f)
        m.postRotate(rotationDeg.toFloat())
        m.postScale(w / rw, h / rh)
        m.postTranslate(w / 2f, h / 2f)
        canvas.drawBitmap(bmp, m, paint)
    }

    private fun applyBlend(paint: Paint, mode: FrameBlend) {
        if (mode == FrameBlend.NORMAL) return
        if (Build.VERSION.SDK_INT >= 29) paint.blendMode = gfxBlend(mode)
        else porterDuff(mode)?.let { paint.xfermode = PorterDuffXfermode(it) }
    }

    @RequiresApi(29)
    private fun gfxBlend(mode: FrameBlend): GfxBlend = when (mode) {
        FrameBlend.NORMAL -> GfxBlend.SRC_OVER
        FrameBlend.DARKEN -> GfxBlend.DARKEN
        FrameBlend.MULTIPLY -> GfxBlend.MULTIPLY
        FrameBlend.COLOR_BURN -> GfxBlend.COLOR_BURN
        FrameBlend.LIGHTEN -> GfxBlend.LIGHTEN
        FrameBlend.SCREEN -> GfxBlend.SCREEN
        FrameBlend.COLOR_DODGE -> GfxBlend.COLOR_DODGE
        FrameBlend.ADD -> GfxBlend.PLUS
        FrameBlend.OVERLAY -> GfxBlend.OVERLAY
        FrameBlend.SOFT_LIGHT -> GfxBlend.SOFT_LIGHT
        FrameBlend.HARD_LIGHT -> GfxBlend.HARD_LIGHT
        FrameBlend.DIFFERENCE -> GfxBlend.DIFFERENCE
        FrameBlend.EXCLUSION -> GfxBlend.EXCLUSION
        FrameBlend.HUE -> GfxBlend.HUE
        FrameBlend.SATURATION -> GfxBlend.SATURATION
        FrameBlend.COLOR -> GfxBlend.COLOR
        FrameBlend.LUMINOSITY -> GfxBlend.LUMINOSITY
    }

    /** Android 8 and 9 only expose a subset of blend modes; the others fall back to normal. */
    private fun porterDuff(mode: FrameBlend): PorterDuff.Mode? = when (mode) {
        FrameBlend.ADD -> PorterDuff.Mode.ADD
        FrameBlend.DARKEN -> PorterDuff.Mode.DARKEN
        FrameBlend.LIGHTEN -> PorterDuff.Mode.LIGHTEN
        FrameBlend.MULTIPLY -> PorterDuff.Mode.MULTIPLY
        FrameBlend.SCREEN -> PorterDuff.Mode.SCREEN
        FrameBlend.OVERLAY -> PorterDuff.Mode.OVERLAY
        else -> null
    }

    /** Releases pooled bitmaps. */
    fun release() {
        gl?.close()
        gl = null
        pool.clear()
    }

    /** Trims memory in response to the system asking for it. */
    fun trimMemory(aggressive: Boolean) {
        pool.clear()
        sources.trim(aggressive)
    }

    private fun Affine.toMatrix(): Matrix = Matrix().apply { setValues(floatArrayOf(a, c, tx, b, d, ty, 0f, 0f, 1f)) }

    private companion object {
        @Suppress("unused") val OPEN_SHAPES = setOf(ShapeKind.LINE, ShapeKind.ARROW)
    }
}

/** Sisi terpanjang (piksel) yang dibutuhkan media sebuah layer pada skala render tertentu; sama persis dengan yang dipakai renderer. */
internal fun mediaSideFor(item: RenderItem, scale: Float, mediaDetail: Float): Int {
    val m = item.matrix
    val own = Matrix().apply { setValues(floatArrayOf(m.a, m.c, m.tx, m.b, m.d, m.ty, 0f, 0f, 1f)) }
    val total = Matrix().apply { setScale(scale, scale); preConcat(own) }
    val v = FloatArray(9)
    total.getValues(v)
    val sx = hypot(v[Matrix.MSCALE_X], v[Matrix.MSKEW_Y])
    val sy = hypot(v[Matrix.MSKEW_X], v[Matrix.MSCALE_Y])
    return (max(item.layer.size.x * sx, item.layer.size.y * sy) * mediaDetail).toInt().coerceIn(64, 4096)
}
