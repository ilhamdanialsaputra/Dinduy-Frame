package app.dinduy.frame.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class GifEncoderTest {
    @Test fun roundTripsPixelsThroughALegacyDecoder() {
        val w = 64
        val h = 48
        val palette = IntArray(256)
        palette[0] = 0xFF0000
        palette[1] = 0x00FF00
        palette[2] = 0x0000FF
        palette[3] = 0xFFFFFF
        val indices = ByteArray(w * h) { ((it % w) / 16).toByte() }
        val bos = ByteArrayOutputStream()
        val enc = GifEncoder(bos, w, h, palette)
        enc.writeHeader()
        enc.writeFrame(indices, 10)
        enc.finish()
        val img = ImageIO.read(ByteArrayInputStream(bos.toByteArray()))
        assertEquals(w, img.width)
        assertEquals(h, img.height)
        assertEquals(0xFF0000, img.getRGB(5, 5) and 0xFFFFFF)
        assertEquals(0x00FF00, img.getRGB(20, 5) and 0xFFFFFF)
        assertEquals(0x0000FF, img.getRGB(40, 30) and 0xFFFFFF)
        assertEquals(0xFFFFFF, img.getRGB(60, 40) and 0xFFFFFF)
    }

    @Test fun largeNoisyFrameExercisesDictionaryReset() {
        val w = 200
        val h = 200
        val palette = IntArray(256) { (it shl 16) or (it shl 8) or it }
        val rnd = java.util.Random(7)
        val indices = ByteArray(w * h) { rnd.nextInt(256).toByte() }
        val bos = ByteArrayOutputStream()
        val enc = GifEncoder(bos, w, h, palette)
        enc.writeHeader()
        enc.writeFrame(indices, 5)
        enc.finish()
        val img = ImageIO.read(ByteArrayInputStream(bos.toByteArray()))
        for (probe in listOf(0, 1234, 20_000, 39_999)) {
            val x = probe % w
            val y = probe / w
            val expected = indices[probe].toInt() and 255
            assertEquals("pixel $probe", expected, img.getRGB(x, y) and 255)
        }
    }

    @Test fun medianCutKeepsDistinctColors() {
        val pixels = IntArray(1000) { if (it % 2 == 0) 0xFF0000 else 0x0000FF }
        val palette = MedianCut.palette(pixels, 4)
        val mapper = PaletteMapper(palette)
        val a = palette[mapper.indexOf(0xFF0000)]
        val b = palette[mapper.indexOf(0x0000FF)]
        assertTrue(a != b)
        assertEquals(0xFF0000, a)
    }
}
