package app.dinduy.frame.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class GifParserTest {
    private fun frame(delayCs: Int): ByteArray = byteArrayOf(
        0x21, 0xF9.toByte(), 0x04, 0x00, (delayCs and 0xFF).toByte(), (delayCs shr 8).toByte(), 0x00, 0x00,
        0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0,
        0x02, 0x02, 0x44, 0x01, 0x00,
    )

    private fun gif(vararg delays: Int): ByteArray {
        val head = "GIF89a".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(1, 0, 1, 0, 0x80.toByte(), 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        return head + delays.fold(ByteArray(0)) { acc, d -> acc + frame(d) } + byteArrayOf(0x3B)
    }

    @Test fun countsFramesAndDuration() {
        val meta = GifParser.parse(ByteArrayInputStream(gif(10, 20)))!!
        assertEquals(2, meta.frameCount)
        assertEquals(300_000L, meta.durationUs)
        assertEquals(1, meta.width)
    }

    @Test fun zeroDelayUsesBrowserDefault() {
        val meta = GifParser.parse(ByteArrayInputStream(gif(0)))!!
        assertEquals(100_000L, meta.durationUs)
    }

    @Test fun rejectsNonGifAndTruncated() {
        assertNull(GifParser.parse(ByteArrayInputStream("PNG...".toByteArray())))
        assertNull(GifParser.parse(ByteArrayInputStream(gif(10).copyOf(20))))
    }
}
