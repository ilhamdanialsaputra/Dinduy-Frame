package app.dinduy.frame.engine

import android.graphics.Bitmap
import android.media.Image

/**
 * Converts decoder output (YUV_420_888) to ARGB bitmaps with nearest-neighbor downscale.
 *
 * Versi cepat: koordinat sumber per kolom/baris dihitung SEKALI per frame (bukan pembagian Long per piksel),
 * dan konversi YUV -> RGB memakai tabel kecil (tanpa perkalian per kanal berulang). Hasilnya sama dengan versi lama,
 * hanya jauh lebih murah di CPU, yang paling terasa saat preview video 1080p/4K.
 *
 * Memakai BT.709 limited range untuk konten HD dan BT.601 untuk SD, seperti pemutar video untuk video tanpa tag.
 */
object YuvConverter {
    private class Scratch {
        var y = ByteArray(0)
        var u = ByteArray(0)
        var v = ByteArray(0)
        var px = IntArray(0)
        var colOffY = IntArray(0)
        var colOffC = IntArray(0)
    }

    private val scratch = ThreadLocal.withInitial { Scratch() }

    // Tabel konversi: indeks = nilai byte (0..255). Dibuat sekali.
    private val hdVR = IntArray(256) { 459 * (it - 128) }
    private val hdUG = IntArray(256) { -55 * (it - 128) }
    private val hdVG = IntArray(256) { -136 * (it - 128) }
    private val hdUB = IntArray(256) { 541 * (it - 128) }
    private val sdVR = IntArray(256) { 409 * (it - 128) }
    private val sdUG = IntArray(256) { -100 * (it - 128) }
    private val sdVG = IntArray(256) { -208 * (it - 128) }
    private val sdUB = IntArray(256) { 516 * (it - 128) }
    private val yTable = IntArray(256) { 298 * (it - 16) }

    /** Writes [image] into [out] (any size; nearest sampling). */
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
        require(
            need(yRow, yPix, h, w, ct, cl) < y.buffer.remaining() &&
                need(uRow, uPix, (h + 1) / 2, (w + 1) / 2, ct / 2, cl / 2) < u.buffer.remaining() &&
                need(vRow, vPix, (h + 1) / 2, (w + 1) / 2, ct / 2, cl / 2) < v.buffer.remaining(),
        ) { "unexpected YUV layout" }

        if (sc.px.size < outW * outH) sc.px = IntArray(outW * outH)
        if (sc.colOffY.size < outW) {
            sc.colOffY = IntArray(outW)
            sc.colOffC = IntArray(outW)
        }
        val pixels = sc.px
        val colY = sc.colOffY
        val colC = sc.colOffC
        // Offset horizontal per kolom keluaran, dihitung sekali.
        for (ox in 0 until outW) {
            val sx = cl + (ox.toLong() * w / outW).toInt().coerceIn(0, w - 1)
            colY[ox] = sx * yPix
            colC[ox] = sx shr 1
        }

        val vr = if (hd) hdVR else sdVR
        val ug = if (hd) hdUG else sdUG
        val vg = if (hd) hdVG else sdVG
        val ub = if (hd) hdUB else sdUB
        val yt = yTable

        var idx = 0
        for (oy in 0 until outH) {
            val sy = ct + (oy.toLong() * h / outH).toInt().coerceIn(0, h - 1)
            val yBase = sy * yRow
            val cBase = sy shr 1
            val uBase = cBase * uRow
            val vBase = cBase * vRow
            for (ox in 0 until outW) {
                val yv = yBuf[yBase + colY[ox]].toInt() and 0xFF
                val cx = colC[ox]
                val uv = uBuf[uBase + cx * uPix].toInt() and 0xFF
                val vv = vBuf[vBase + cx * vPix].toInt() and 0xFF
                val c = yt[yv] + 128
                var r = (c + vr[vv]) shr 8
                var g = (c + ug[uv] + vg[vv]) shr 8
                var b = (c + ub[uv]) shr 8
                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255
                pixels[idx++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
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
}
