package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameEvaluatorTest {
    @Test fun anchorLandsOnPosition() {
        val p = emptyProject(shapeLayer(position = Vec2(300f, 400f)))
        val item = FrameEvaluator.evaluate(p, SEC / 2).items.single()
        val c = item.matrix.map(50f, 50f)
        c.x.near(300f); c.y.near(400f)
    }

    @Test fun scaleAndRotationAboutAnchor() {
        val base = shapeLayer(position = Vec2(100f, 100f))
        val l = base.copy(transform = base.transform.copy(scale = constant(Vec2(2f, 2f)), rotation = constant(90f)))
        val item = FrameEvaluator.evaluate(emptyProject(l), 0L).items.single()
        // Point at the right edge (100,50) is 50px right of the anchor; scaled to 100 and rotated 90deg it sits 100px below.
        val p = item.matrix.map(100f, 50f)
        p.x.near(100f); p.y.near(200f)
    }

    @Test fun inactiveAndHiddenLayersAreSkipped() {
        val a = shapeLayer("a", start = 0L, duration = SEC)
        val b = shapeLayer("b", start = 2 * SEC, duration = SEC, track = 1)
        val c = shapeLayer("c", start = 0L, duration = 5 * SEC, track = 2).copy(hidden = true)
        val items = FrameEvaluator.evaluate(emptyProject(a, b, c), SEC / 2).items
        assertEquals(listOf("a"), items.map { it.layer.name })
    }

    @Test fun soloShowsOnlySoloLayers() {
        val a = shapeLayer("a")
        val b = shapeLayer("b", track = 1).copy(solo = true)
        val items = FrameEvaluator.evaluate(emptyProject(a, b), 0L).items
        assertEquals(listOf("b"), items.map { it.layer.name })
    }

    @Test fun drawOrderFollowsTracks() {
        val top = shapeLayer("top", track = 5)
        val bottom = shapeLayer("bottom", track = 0)
        val items = FrameEvaluator.evaluate(emptyProject(top, bottom), 0L).items
        assertEquals(listOf("bottom", "top"), items.map { it.layer.name })
    }

    @Test fun groupChildrenInheritTransformAndOpacity() {
        val child = shapeLayer("child", position = Vec2.ZERO)
        val base = Layer(
            name = "group", content = LayerContent.Group(listOf(child)), size = Vec2(1080f, 1920f),
            durationUs = 2 * SEC, transform = Transform(position = constant(Vec2(540f, 960f)), opacity = constant(0.5f)),
        )
        val item = FrameEvaluator.evaluate(emptyProject(base), 0L).items.single()
        val c = item.matrix.map(50f, 50f)
        c.x.near(540f); c.y.near(960f)
        assertEquals(0.5f, item.opacity, 1e-4f)
    }

    @Test fun parentedLayerFollowsParent() {
        val parent = shapeLayer("parent", position = Vec2(100f, 100f))
        val child = shapeLayer("child", position = Vec2(10f, 0f), track = 1).copy(parentId = parent.id)
        val items = FrameEvaluator.evaluate(emptyProject(parent, child), 0L).items
        val c = items.first { it.layer.name == "child" }.matrix.map(50f, 50f)
        c.x.near(110f); c.y.near(100f)
    }

    @Test fun parentCycleDoesNotCrash() {
        val a = shapeLayer("a")
        val b = shapeLayer("b", track = 1).copy(parentId = a.id)
        val cyclic = a.copy(parentId = b.id)
        val items = FrameEvaluator.evaluate(emptyProject(cyclic, b), 0L).items
        assertEquals(2, items.size)
    }

    @Test fun animatedPositionIsEvaluatedInLayerLocalTime() {
        val base = shapeLayer(start = 2 * SEC, duration = 2 * SEC)
        val anim = AnimatedProperty(
            Vec2.ZERO,
            listOf(Keyframe(0L, Vec2(0f, 0f), Easing.Linear), Keyframe(2 * SEC, Vec2(200f, 0f), Easing.Linear)),
        )
        val l = base.copy(transform = base.transform.copy(position = anim))
        val item = FrameEvaluator.evaluate(emptyProject(l), 3 * SEC).items.single()
        item.matrix.map(50f, 50f).x.near(100f)
    }

    @Test fun sourceTimeHandlesSpeedReverseLoopFreeze() {
        val v = videoLayer(sourceDuration = 10 * SEC)
        assertEquals(2 * SEC, v.copy(timeRemap = TimeRemap(speed = 2f)).sourceTimeAt(SEC))
        assertEquals(9 * SEC, v.copy(timeRemap = TimeRemap(reverse = true)).sourceTimeAt(SEC))
        val looping = v.copy(durationUs = 25 * SEC, timeRemap = TimeRemap(loop = true))
        assertEquals(2 * SEC, looping.sourceTimeAt(12 * SEC))
        assertEquals(4 * SEC, v.copy(timeRemap = TimeRemap(freezeAtUs = 4 * SEC)).sourceTimeAt(7 * SEC))
    }

    @Test fun sourceTimeNeverLeavesTheWindow() {
        val v = videoLayer(sourceDuration = 10 * SEC)
        val t = v.sourceTimeAt(50 * SEC)
        assertTrue(t in 0L..10 * SEC)
    }

    @Test fun audioPlanAppliesFadesAndMute() {
        val a = Layer(
            name = "music", content = LayerContent.Audio("content://a", 10 * SEC, audio = AudioSettings(fadeInUs = SEC, fadeOutUs = SEC)),
            size = Vec2(1f, 1f), durationUs = 10 * SEC,
        )
        val clip = AudioPlanner.plan(emptyProject(a)).single()
        assertEquals(0f, clip.gainAt(0L), 1e-4f)
        assertEquals(0.5f, clip.gainAt(SEC / 2), 1e-3f)
        assertEquals(1f, clip.gainAt(5 * SEC), 1e-4f)
        assertEquals(0.5f, clip.gainAt(10 * SEC - SEC / 2), 1e-3f)
        val muted = a.copy(content = (a.content as LayerContent.Audio).copy(audio = AudioSettings(muted = true)))
        assertEquals(0f, AudioPlanner.plan(emptyProject(muted)).single().gainAt(5 * SEC), 0f)
    }
}
