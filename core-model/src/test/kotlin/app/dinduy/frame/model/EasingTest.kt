package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EasingTest {
    @Test fun linearIsIdentity() {
        assertEquals(0.3f, Easing.Linear.transform(0.3f), 1e-6f)
    }

    @Test fun everyPresetStartsAtZeroAndEndsAtOne() {
        for (style in MotionStyle.entries) {
            assertEquals("${style.id} start", 0f, style.easing.transform(0f), 1e-4f)
            assertEquals("${style.id} end", 1f, style.easing.transform(1f), 1e-4f)
        }
    }

    @Test fun smoothBezierIsMonotonic() {
        var prev = -1f
        var t = 0f
        while (t <= 1f) {
            val v = MotionStyle.SMOOTH.easing.transform(t)
            assertTrue("t=$t v=$v prev=$prev", v >= prev - 1e-4f)
            prev = v
            t += 0.05f
        }
    }

    @Test fun overshootLeavesZeroToOneRange() {
        val max = (0..100).maxOf { MotionStyle.OVERSHOOT.easing.transform(it / 100f) }
        assertTrue(max > 1.05f)
    }

    @Test fun bouncySpringOvershootsAndSettles() {
        val e = MotionStyle.BOUNCY.easing
        val max = (0..200).maxOf { e.transform(it / 200f) }
        assertTrue("max=$max", max > 1.1f)
        assertEquals(1f, e.transform(0.999f), 0.02f)
    }

    @Test fun holdJumpsOnlyAtTheEnd() {
        assertEquals(0f, Easing.Hold.transform(0.99f), 0f)
        assertEquals(1f, Easing.Hold.transform(1f), 0f)
    }

    @Test fun matchingFindsPresets() {
        assertEquals(MotionStyle.SNAPPY, MotionStyle.matching(MotionStyle.SNAPPY.easing))
        assertEquals(null, MotionStyle.matching(Easing.CubicBezier(0.1f, 0.2f, 0.3f, 0.4f)))
    }

    @Test fun safeTransformNeverReturnsNaN() {
        val v = Easing.Spring(Float.NaN, Float.NaN).safeTransform(0.5f)
        assertTrue(!v.isNaN())
    }
}
