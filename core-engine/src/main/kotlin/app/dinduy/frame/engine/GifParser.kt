package app.dinduy.frame.engine

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/** Basic facts about a GIF file. */
data class GifMeta(val width: Int, val height: Int, val frameCount: Int, val durationUs: Long)

/**
 * Minimal GIF block walker that reads size, frame count and total duration without decoding pixels.
 * Pure Kotlin so it is unit tested on the JVM.
 */
object GifParser {
    private const val DEFAULT_DELAY_CS = 10 // browsers use 100 ms when the delay is 0 or 1 (centiseconds)

    fun parse(input: InputStream): GifMeta? {
        val d = DataInputStream(BufferedInputStream(input))
        try {
            val sig = ByteArray(6)
            d.readFully(sig)
            if (String(sig, Charsets.US_ASCII).take(3) != "GIF") return null
            val width = le16(d)
            val height = le16(d)
            val packed = d.readUnsignedByte()
            d.readUnsignedByte()
            d.readUnsignedByte()
            if (packed and 0x80 != 0) skipFully(d, 3L * (1 shl ((packed and 7) + 1)))
            var frames = 0
            var totalCs = 0L
            var pendingDelay = DEFAULT_DELAY_CS
            loop@ while (true) {
                when (d.read()) {
                    0x21 -> {
                        val label = d.readUnsignedByte()
                        if (label == 0xF9) {
                            d.readUnsignedByte() // block size (4)
                            d.readUnsignedByte() // flags
                            pendingDelay = le16(d)
                            d.readUnsignedByte() // transparent index
                        }
                        skipSubBlocks(d)
                    }
                    0x2C -> {
                        skipFully(d, 8)
                        val imagePacked = d.readUnsignedByte()
                        if (imagePacked and 0x80 != 0) skipFully(d, 3L * (1 shl ((imagePacked and 7) + 1)))
                        d.readUnsignedByte() // LZW minimum code size
                        skipSubBlocks(d)
                        frames++
                        totalCs += if (pendingDelay <= 1) DEFAULT_DELAY_CS else pendingDelay
                        pendingDelay = DEFAULT_DELAY_CS
                    }
                    0x3B, -1 -> break@loop
                    else -> break@loop
                }
            }
            if (frames == 0) return null
            return GifMeta(width, height, frames, totalCs * 10_000L)
        } catch (e: EOFException) {
            return null
        } catch (e: java.io.IOException) {
            return null
        }
    }

    private fun le16(d: DataInputStream): Int {
        val lo = d.readUnsignedByte()
        val hi = d.readUnsignedByte()
        return lo or (hi shl 8)
    }

    private fun skipSubBlocks(d: DataInputStream) {
        while (true) {
            val size = d.readUnsignedByte()
            if (size == 0) return
            skipFully(d, size.toLong())
        }
    }

    private fun skipFully(d: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val skipped = d.skip(left)
            if (skipped <= 0) {
                if (d.read() < 0) throw EOFException()
                left--
            } else left -= skipped
        }
    }
}
