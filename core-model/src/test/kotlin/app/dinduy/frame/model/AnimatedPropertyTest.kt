package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimatedPropertyTest {
    private fun ramp() = AnimatedProperty(
        0f,
        listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(SEC, 10f, Easing.Linear)),
    )

    @Test fun constantPropertyReturnsBase() {
        assertEquals(4f, constant(4f).at(123L), 0f)
    }

    @Test fun interpolatesAndClampsOutsideRange() {
        val p = ramp()
        assertEquals(5f, p.at(SEC / 2), 1e-4f)
        assertEquals(0f, p.at(-5L), 0f)
        assertEquals(10f, p.at(5 * SEC), 0f)
    }

    @Test fun editedAtWritesBaseUntilAnimated() {
        val flat = constant(1f).editedAt(SEC, 2f)
        assertFalse(flat.isAnimated)
        assertEquals(2f, flat.base, 0f)
        val keyed = constant(1f).editedAt(SEC, 2f, forceKey = true)
        assertTrue(keyed.isAnimated)
        // No automatic Motion points: an edit between points is ignored...
        val again = keyed.editedAt(2 * SEC, 5f)
        assertEquals(1, again.keyframes.size)
        assertTrue(keyed.isLockedAt(2 * SEC))
        // ...but editing exactly on a point updates that point.
        val onPoint = keyed.editedAt(SEC, 7f)
        assertEquals(7f, onPoint.at(SEC), 0f)
        assertEquals(1, onPoint.keyframes.size)
    }

    @Test fun withKeyframeReplacesSameTimeAndKeepsId() {
        val p = ramp()
        val id = p.keyframes[1].id
        val q = p.withKeyframe(SEC, 99f)
        assertEquals(2, q.keyframes.size)
        assertEquals(id, q.keyframeAt(SEC)!!.id)
        assertEquals(99f, q.at(SEC), 0f)
    }

    @Test fun movedKeyframeKeepsOrder() {
        val p = ramp().withKeyframe(2 * SEC, 0f)
        val id = p.keyframes[0].id
        val q = p.movedKeyframe(id, 3 * SEC)
        assertEquals(listOf(SEC, 2 * SEC, 3 * SEC), q.keyframes.map { it.timeUs })
    }

    @Test fun splitKeepsValueContinuous() {
        val p = AnimatedProperty(
            0f,
            listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(SEC, 10f, Easing.Linear), Keyframe(2 * SEC, 0f, Easing.Linear)),
        )
        val cut = SEC / 2
        val (left, right) = p.splitAt(cut, FloatSpace)
        assertEquals(p.at(cut), left.at(cut), 1e-3f)
        assertEquals(p.at(cut), right.at(0L), 1e-3f)
        assertEquals(p.at(cut + SEC / 4), right.at(SEC / 4), 1e-3f)
        assertEquals(p.at(SEC + SEC / 2), right.at(SEC), 1e-3f)
    }

    @Test fun colorInterpolation() {
        val a = ArgbColor.of(255, 0, 0, 0)
        val b = ArgbColor.of(255, 200, 100, 50)
        val mid = ColorSpace.lerp(a, b, 0.5f)
        assertEquals(100, mid.red)
        assertEquals(50, mid.green)
        assertEquals(25, mid.blue)
    }

    @Test fun gradientsWithDifferentStopCountsInterpolate() {
        val two = GradientValue.simple(ArgbColor.BLACK, ArgbColor.WHITE)
        val three = GradientValue(stops = listOf(GradientStop(0f, ArgbColor.WHITE), GradientStop(0.5f, ArgbColor.BLACK), GradientStop(1f, ArgbColor.WHITE)))
        val mid = GradientSpace.lerp(two, three, 0.5f)
        assertEquals(3, mid.stops.size)
    }

    @Test fun vec2AndInsetsSpaces() {
        assertEquals(Vec2(5f, 10f), spaceOf<Vec2>().lerp(Vec2(0f, 0f), Vec2(10f, 20f), 0.5f))
        assertEquals(0.25f, spaceOf<Insets>().lerp(Insets(), Insets(left = 0.5f), 0.5f).left, 1e-6f)
    }

    @Test fun normalizedSortsAndDedupes() {
        val p = AnimatedProperty(0f, listOf(Keyframe(SEC, 1f), Keyframe(0L, 0f), Keyframe(SEC, 2f))).normalized()
        assertEquals(listOf(0L, SEC), p.keyframes.map { it.timeUs })
        assertEquals(2f, p.keyframes[1].value, 0f)
    }
}
