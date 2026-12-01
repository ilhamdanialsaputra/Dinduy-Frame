package app.dinduy.frame.engine

import android.graphics.Bitmap
import android.media.Image

/** Converts decoder output (YUV_420_888) to ARGB bitmaps with optional nearest-neighbor downscale. */
object YuvConverter {
    private class Scratch { var y = ByteArray(0); var u = ByteArray(0); var v = ByteArray(0); var px = IntArray(0) }
    private val scratch = ThreadLocal.withInitial { Scratch() }

    /**
     * Writes [image] into [out] (any size; nearest sampling). Uses BT.709 limited range for HD content
     * and BT.601 for SD, which matches how players interpret untagged video.
     */
    fun toBitmap(image: Image, out: Bitmap) {
        // Decoders pad frames to multiples of 16: only the crop rectangle is picture.
        val crop = image.cropRect
        val cl = crop.left.coerceAtLeast(0)
        val ct = crop.top.coerceAtLeast(0)
        val w = (if (crop.width() > 0) crop.width() else image.width).coerceAtLeast(2)
        val h = (if (crop.height() > 0) crop.height() else image.height).coerceAtLeast(2)
        val outW = out.width
        val outH = out.height
        val planes = image.planes
        val y = planes[0]
        val u = planes[1]
        val v = planes[2]
        val sc = scratch.get()!!
        val yBuf = fill(y.buffer, sc.y).also { sc.y = it }
        val uBuf = fill(u.buffer, sc.u).also { sc.u = it }
        val vBuf = fill(v.buffer, sc.v).also { sc.v = it }
        val yRow = y.rowStride
        val yPix = y.pixelStride
        val uRow = u.rowStride
        val uPix = u.pixelStride
        val vRow = v.rowStride
        val vPix = v.pixelStride
        val hd = h >= 720
        // Refuse to read outside the buffers (a damaged or unexpected layout must fail cleanly, not crash).
        fun need(row: Int, pix: Int, rows: Int, cols: Int, top: Int, left: Int) = (top + rows - 1) * row + (left + cols - 1) * pix
        require(need(yRow, yPix, h, w, ct, cl) < y.buffer.remaining() && need(uRow, uPix, (h + 1) / 2, (w + 1) / 2, ct / 2, cl / 2) < u.buffer.remaining() &&
            need(vRow, vPix, (h + 1) / 2, (w + 1) / 2, ct / 2, cl / 2) < v.buffer.remaining()) { "unexpected YUV layout" }
        if (sc.px.size < outW * outH) sc.px = IntArray(outW * outH)
        val pixels = sc.px
        var idx = 0
        for (oy in 0 until outH) {
            val sy = ct + (oy.toLong() * h / outH).toInt().coerceIn(0, h - 1)
            val cy = sy shr 1
            for (ox in 0 until outW) {
                val sx = cl + (ox.toLong() * w / outW).toInt().coerceIn(0, w - 1)
                val cx = sx shr 1
                val yy = (yBuf[sy * yRow + sx * yPix].toInt() and 0xFF) - 16
                val uu = (uBuf[cy * uRow + cx * uPix].toInt() and 0xFF) - 128
                val vv = (vBuf[cy * vRow + cx * vPix].toInt() and 0xFF) - 128
                val c = 298 * yy
                val r: Int
                val g: Int
                val b: Int
                if (hd) {
                    r = (c + 459 * vv + 128) shr 8
                    g = (c - 55 * uu - 136 * vv + 128) shr 8
                    b = (c + 541 * uu + 128) shr 8
                } else {
                    r = (c + 409 * vv + 128) shr 8
                    g = (c - 100 * uu - 208 * vv + 128) shr 8
                    b = (c + 516 * uu + 128) shr 8
                }
                pixels[idx++] = (0xFF shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
            }
        }
        out.setPixels(pixels, 0, outW, 0, 0, outW, outH)
    }

    private fun fill(src: java.nio.ByteBuffer, reuse: ByteArray): ByteArray {
        val n = src.remaining()
        val arr = if (reuse.size >= n) reuse else ByteArray(n)
        src.duplicate().get(arr, 0, n)
        return arr
    }

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v
}
