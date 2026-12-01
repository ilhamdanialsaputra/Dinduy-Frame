package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapAndMotionTest {
    @Test fun snapPicksNearestCandidateWithinThreshold() {
        val r = Snapping.snap(103f, listOf(0f, 100f, 200f), 8f)
        assertTrue(r.snapped); assertEquals(100f, r.value, 0f)
        assertEquals(false, Snapping.snap(150f, listOf(0f, 200f), 8f).snapped)
    }

    @Test fun angleSnapsToFortyFiveSteps() {
        assertEquals(45f, Snapping.snapAngle(47f).value, 0f)
        assertEquals(-90f, Snapping.snapAngle(-88f).value, 0f)
        assertEquals(false, Snapping.snapAngle(20f).snapped)
    }

    @Test fun boxSnapsEdgeOrCenter() {
        val (delta, guide) = Snapping.snapBox(95f, 205f, listOf(100f, 540f), 8f)!!
        assertEquals(5f, delta, 1e-4f); assertEquals(100f, guide, 0f)
        val c = Snapping.snapBox(10f, 110f, listOf(60f), 4f)!!
        assertEquals(0f, c.first, 1e-4f)
        assertNull(Snapping.snapBox(0f, 10f, listOf(500f), 4f))
    }

    @Test fun timeSnapAndSpan() {
        assertEquals(1_000_000L, Snapping.snapTime(1_010_000L, listOf(1_000_000L, 5_000_000L), 50_000L))
        val delta = Snapping.snapSpan(990_000L, 1_000_000L, listOf(2_000_000L), 50_000L)
        assertEquals(10_000L, delta)
    }

    @Test fun simplifierKeepsCornersDropsStraightRuns() {
        val n = 100
        val times = LongArray(n) { it * 10_000L }
        val values = Array(n) { floatArrayOf(it.toFloat(), 0f) }
        val kept = PathSimplifier.simplify(times, values, 0.5f)
        assertEquals(listOf(0, n - 1), kept)
        val bent = Array(n) { floatArrayOf(if (it < 50) it.toFloat() else 50f, if (it < 50) 0f else (it - 50).toFloat()) }
        val keptBent = PathSimplifier.simplify(times, bent, 0.5f)
        assertTrue(49 in keptBent || 50 in keptBent)
        assertTrue(keptBent.size <= 5)
    }

    @Test fun recorderWritesFewKeyframes() {
        val layer = shapeLayer()
        val samples = (0..200).map { MotionSample(it * 10_000L, Vec2(it * 2f, 100f), null, null) }
        val out = MotionRecorder.apply(layer, samples, 0L)
        assertTrue(out.transform.position.keyframes.size in 2..4)
        assertEquals(400f, out.transform.position.at(2_000_000L).x, 1e-2f)
    }

    @Test fun keyframeEditing() {
        val base = shapeLayer(duration = 4 * SEC)
        val anim = AnimatedProperty(0f, listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(SEC, 1f, Easing.Linear)))
        val l = base.copy(transform = base.transform.copy(opacity = anim))
        val tracks = LayerProperties.tracks(l)
        assertEquals(1, tracks.size)
        assertEquals(PropKey.OPACITY, tracks[0].key)
        val id = tracks[0].keyframes[1].id
        val moved = LayerProperties.moveKeyframes(l, setOf(id), SEC)
        assertEquals(2 * SEC, moved.transform.opacity.keyframes[1].timeUs)
        val deleted = LayerProperties.deleteKeyframes(l, setOf(id))
        assertEquals(1, deleted.transform.opacity.keyframes.size)
        val added = LayerProperties.addKeyframe(base, PropKey.POSITION, SEC)
        assertNotNull(added.transform.position.keyframeAt(SEC))
    }

    @Test fun plusButtonAddsAndRemovesStandardPoints() {
        val l = shapeLayer(duration = 4 * SEC)
        assertEquals(LayerProperties.KeyStatus.NONE, LayerProperties.statusOf(l, PropKey.OPACITY, SEC))
        val added = LayerProperties.toggleStandardKeyframes(l, SEC)
        for (k in listOf(PropKey.POSITION, PropKey.SCALE, PropKey.ROTATION, PropKey.OPACITY)) {
            assertEquals(LayerProperties.KeyStatus.HERE, LayerProperties.statusOf(added, k, SEC))
        }
        // Elsewhere the property is animated but has no point: edits there are ignored, never auto-keyed.
        assertEquals(LayerProperties.KeyStatus.ANIMATED, LayerProperties.statusOf(added, PropKey.OPACITY, 2 * SEC))
        val ignored = added.transform.opacity.editedAt(2 * SEC, 0.2f)
        assertEquals(1, ignored.keyframes.size)
        // Tapping + again on the point removes it and the layer is plain again.
        val removed = LayerProperties.toggleStandardKeyframes(added, SEC)
        assertEquals(LayerProperties.KeyStatus.NONE, LayerProperties.statusOf(removed, PropKey.OPACITY, SEC))
        assertTrue(!removed.transform.opacity.isAnimated)
    }

    @Test fun singlePropertyDiamondTogglesOnlyThatProperty() {
        val l = shapeLayer(duration = 4 * SEC)
        val on = LayerProperties.toggleKeyframe(l, PropKey.OPACITY, SEC)
        assertEquals(LayerProperties.KeyStatus.HERE, LayerProperties.statusOf(on, PropKey.OPACITY, SEC))
        assertEquals(LayerProperties.KeyStatus.NONE, LayerProperties.statusOf(on, PropKey.ROTATION, SEC))
        val off = LayerProperties.toggleKeyframe(on, PropKey.OPACITY, SEC)
        assertTrue(!off.transform.opacity.isAnimated)
    }

    @Test fun copyPasteKeyframesBetweenLayers() {
        val a = shapeLayer("a", duration = 4 * SEC)
        val anim = AnimatedProperty(1f, listOf(Keyframe(SEC, 0f, Easing.Linear), Keyframe(2 * SEC, 1f, Easing.Linear)))
        val src = a.copy(transform = a.transform.copy(opacity = anim))
        val ids = src.transform.opacity.keyframes.map { it.id }.toSet()
        val clip = LayerProperties.copyKeyframes(src, ids)!!
        assertEquals(SEC, clip.spanUs)
        val dst = LayerProperties.pasteKeyframes(shapeLayer("b", duration = 4 * SEC), clip, 2 * SEC)
        assertEquals(listOf(2 * SEC, 3 * SEC), dst.transform.opacity.keyframes.map { it.timeUs })
    }

    @Test fun flattenBakesCurrentValue() {
        val base = shapeLayer()
        val anim = AnimatedProperty(0f, listOf(Keyframe(0L, 0f, Easing.Linear), Keyframe(SEC, 1f, Easing.Linear)))
        val flat = LayerProperties.flattenAll(base.copy(transform = base.transform.copy(opacity = anim)), SEC / 2)
        assertEquals(0.5f, flat.transform.opacity.base, 1e-3f)
        assertTrue(!flat.hasKeyframes())
    }
}
