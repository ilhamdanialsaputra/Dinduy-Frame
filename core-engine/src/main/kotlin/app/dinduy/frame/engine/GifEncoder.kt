package app.dinduy.frame.engine

import java.io.OutputStream

/** Builds a 256 color palette (0xRRGGBB ints) with the median cut algorithm. Pure Kotlin. */
object MedianCut {
    fun palette(rgbPixels: IntArray, maxColors: Int = 256): IntArray {
        if (rgbPixels.isEmpty()) return IntArray(maxColors)
        val boxes = ArrayList<IntArray>()
        boxes += rgbPixels.copyOf()
        while (boxes.size < maxColors) {
            var bestIdx = -1
            var bestRange = 0
            var bestChannel = 0
            for ((i, b) in boxes.withIndex()) {
                if (b.size < 2) continue
                for (ch in 0..2) {
                    val shift = 16 - ch * 8
                    var lo = 255
                    var hi = 0
                    for (p in b) { val v = (p shr shift) and 255; if (v < lo) lo = v; if (v > hi) hi = v }
                    val range = hi - lo
                    if (range > bestRange) { bestRange = range; bestIdx = i; bestChannel = ch }
                }
            }
            if (bestIdx < 0) break
            val box = boxes.removeAt(bestIdx)
            val shift = 16 - bestChannel * 8
            val sorted = box.sortedBy { (it shr shift) and 255 }
            val mid = sorted.size / 2
            boxes += sorted.subList(0, mid).toIntArray()
            boxes += sorted.subList(mid, sorted.size).toIntArray()
        }
        val out = IntArray(maxColors)
        for ((i, b) in boxes.withIndex()) {
            var r = 0L; var g = 0L; var bl = 0L
            for (p in b) { r += (p shr 16) and 255; g += (p shr 8) and 255; bl += p and 255 }
            val n = b.size.coerceAtLeast(1)
            out[i] = ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (bl / n).toInt()
        }
        return out
    }
}

/** Maps RGB pixels to palette indices with a 15-bit lookup cache. */
class PaletteMapper(private val palette: IntArray) {
    private val cache = IntArray(32768) { -1 }

    fun indexOf(rgb: Int): Int {
        val key = ((rgb shr 19) and 31 shl 10) or ((rgb shr 11) and 31 shl 5) or ((rgb shr 3) and 31)
        val c = cache[key]
        if (c >= 0) return c
        val r = (rgb shr 16) and 255
        val g = (rgb shr 8) and 255
        val b = rgb and 255
        var best = 0
        var bestD = Int.MAX_VALUE
        for (i in palette.indices) {
            val p = palette[i]
            val dr = r - ((p shr 16) and 255)
            val dg = g - ((p shr 8) and 255)
            val db = b - (p and 255)
            val d = dr * dr * 3 + dg * dg * 4 + db * db * 2
            if (d < bestD) { bestD = d; best = i }
        }
        cache[key] = best
        return best
    }
}

/**
 * Animated GIF writer with a global 256 color palette and LZW compression.
 * Usage: [writeHeader], any number of [writeFrame], then [finish].
 */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int, private val palette: IntArray, private val loopCount: Int = 0) {
    private val tableGen = IntArray(1 shl 20)
    private val tableVal = IntArray(1 shl 20)
    private var gen = 1

    // Bit packer state.
    private var cur = 0
    private var curBits = 0
    private val packet = ByteArray(255)
    private var packetLen = 0

    fun writeHeader() {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        le16(width); le16(height)
        out.write(0xF7)
        out.write(0)
        out.write(0)
        for (i in 0 until 256) {
            val c = palette.getOrElse(i) { 0 }
            out.write((c shr 16) and 255); out.write((c shr 8) and 255); out.write(c and 255)
        }
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x03, 0x01))
        le16(loopCount)
        out.write(0)
    }

    /** [indices] has width*height palette indices, row by row. [delayCs] is the frame time in hundredths of a second. */
    fun writeFrame(indices: ByteArray, delayCs: Int) {
        require(indices.size == width * height)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x04))
        le16(delayCs.coerceIn(2, 65535))
        out.write(0)
        out.write(0)
        out.write(0x2C)
        le16(0); le16(0); le16(width); le16(height)
        out.write(0)
        out.write(8)
        lzw(indices)
        out.write(0)
    }

    fun finish() {
        out.write(0x3B)
        out.flush()
    }

    private fun le16(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }

    private fun lzw(data: ByteArray) {
        val clear = 256
        val eoi = 257
        var nBits = 9
        var maxCode = (1 shl nBits) - 1
        var next = 258
        cur = 0; curBits = 0; packetLen = 0
        gen++
        fun emit(code: Int) {
            cur = cur or (code shl curBits)
            curBits += nBits
            while (curBits >= 8) {
                packet[packetLen++] = (cur and 255).toByte()
                cur = cur ushr 8
                curBits -= 8
                if (packetLen == 255) flushPacket()
            }
            if (next > maxCode && nBits < 12) { nBits++; maxCode = (1 shl nBits) - 1 }
        }
        emit(clear)
        var ent = data[0].toInt() and 255
        for (i in 1 until data.size) {
            val c = data[i].toInt() and 255
            val key = (ent shl 8) or c
            if (tableGen[key] == gen) { ent = tableVal[key]; continue }
            emit(ent)
            ent = c
            if (next < 4096) {
                tableGen[key] = gen
                tableVal[key] = next++
            } else {
                // Dictionary full: emit clear with the current width, then reset.
                val savedNext = next
                cur = cur or (clear shl curBits)
                curBits += nBits
                while (curBits >= 8) {
                    packet[packetLen++] = (cur and 255).toByte()
                    cur = cur ushr 8
                    curBits -= 8
                    if (packetLen == 255) flushPacket()
                }
                gen++
                next = 258
                nBits = 9
                maxCode = (1 shl nBits) - 1
                if (savedNext < 0) return
            }
        }
        emit(ent)
        emit(eoi)
        if (curBits > 0) { packet[packetLen++] = (cur and 255).toByte(); cur = 0; curBits = 0 }
        if (packetLen > 0) flushPacket()
    }

    private fun flushPacket() {
        if (packetLen == 0) return
        out.write(packetLen)
        out.write(packet, 0, packetLen)
        packetLen = 0
    }
}
