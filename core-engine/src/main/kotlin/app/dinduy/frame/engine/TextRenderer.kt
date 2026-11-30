package app.dinduy.frame.engine

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.dinduy.frame.model.ResolvedText
import app.dinduy.frame.model.StrokeJoinStyle
import app.dinduy.frame.model.TextAlignment
import kotlin.math.ceil

/** Draws and measures text layers. The same code runs for preview and export. */
class TextRenderer(private val fonts: FontProvider) {

    private fun layout(t: ResolvedText, width: Float, configure: (TextPaint) -> Unit): StaticLayout {
        val spec = t.spec
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.typeface(spec.font, spec.bold, spec.italic)
            textSize = t.fontSize
            letterSpacing = t.letterSpacing
            configure(this)
        }
        val text: CharSequence = if (spec.text.isEmpty()) " " else spec.text
        val w = ceil(width).toInt().coerceAtLeast(1)
        val builder = StaticLayout.Builder.obtain(text, 0, text.length, paint, w)
            .setAlignment(
                when (spec.alignment) {
                    TextAlignment.CENTER -> Layout.Alignment.ALIGN_CENTER
                    TextAlignment.END -> Layout.Alignment.ALIGN_OPPOSITE
                    else -> Layout.Alignment.ALIGN_NORMAL
                },
            )
            .setLineSpacing(0f, t.lineHeight)
            .setIncludePad(false)
        if (spec.alignment == TextAlignment.JUSTIFY) builder.setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
        return builder.build()
    }

    /** Height in pixels the text needs when wrapped at [width]. Used to size text layers. */
    fun measureHeight(t: ResolvedText, width: Float): Float = layout(t, width) {}.height.toFloat()

    /** Draws background, outline, then fill (with shadow) into a (0,0,w,h) box. */
    fun draw(canvas: Canvas, t: ResolvedText, w: Float, @Suppress("UNUSED_PARAMETER") h: Float) {
        val bg = t.background
        if (bg != null) {
            val height = measureHeight(t, w)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg.color.argb }
            canvas.drawRoundRect(RectF(-bg.padding, -bg.padding, w + bg.padding, height + bg.padding), bg.cornerRadius, bg.cornerRadius, p)
        }
        val outline = t.outline
        if (outline != null) {
            val sp = PaintFactory.stroke(outline, w, measureHeight(t, w))
            if (sp != null) {
                val l = layout(t, w) { tp ->
                    tp.style = Paint.Style.STROKE
                    tp.strokeWidth = sp.strokeWidth
                    tp.strokeJoin = if (outline.join == StrokeJoinStyle.MITER) Paint.Join.MITER else Paint.Join.ROUND
                    tp.strokeMiter = sp.strokeMiter
                    tp.shader = sp.shader
                    tp.color = sp.color
                }
                l.draw(canvas)
            }
        }
        val height = measureHeight(t, w)
        val fillPaint = PaintFactory.fill(t.fill, w, height)
        if (fillPaint != null) {
            val sh = t.shadow
            val l = layout(t, w) { tp ->
                tp.style = Paint.Style.FILL
                tp.shader = fillPaint.shader
                tp.color = fillPaint.color
                if (sh != null && sh.blur >= 0f) tp.setShadowLayer(maxOf(sh.blur, 0.01f), sh.offset.x, sh.offset.y, sh.color.argb)
            }
            l.draw(canvas)
        }
    }
}
