package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectOpsTest {
    private fun Project.layer(name: String) = allLayers().first { it.name == name }

    @Test fun overlappingLayersGetSeparateLanes() {
        var p = emptyProject()
        p = ProjectOps.addLayer(p, shapeLayer("a"))
        p = ProjectOps.addLayer(p, shapeLayer("b"))
        assertNotEquals(p.layer("a").track, p.layer("b").track)
        assertTrue(p.layer("b").track > p.layer("a").track)
    }

    @Test fun splitDividesDurationAndSource() {
        val v = videoLayer(start = SEC)
        val (p, rightId) = ProjectOps.splitLayer(emptyProject(v), v.id, 4 * SEC)
        val left = p.findLayer(v.id)!!
        val right = p.findLayer(rightId!!)!!
        assertEquals(3 * SEC, left.durationUs)
        assertEquals(SourceRange(0L, 3 * SEC), left.source)
        assertEquals(4 * SEC, right.startUs)
        assertEquals(7 * SEC, right.durationUs)
        assertEquals(SourceRange(3 * SEC, 10 * SEC), right.source)
        assertNotEquals(left.id, right.id)
    }

    @Test fun splitRespectsSpeed() {
        val v = videoLayer().copy(timeRemap = TimeRemap(speed = 2f), durationUs = 5 * SEC)
        val (p, rightId) = ProjectOps.splitLayer(emptyProject(v), v.id, 2 * SEC)
        assertEquals(SourceRange(0L, 4 * SEC), p.findLayer(v.id)!!.source)
        assertEquals(SourceRange(4 * SEC, 10 * SEC), p.findLayer(rightId!!)!!.source)
    }

    @Test fun splitReverseKeepsPlaybackOrder() {
        val v = videoLayer().copy(timeRemap = TimeRemap(reverse = true))
        val (p, rightId) = ProjectOps.splitLayer(emptyProject(v), v.id, 4 * SEC)
        val left = p.findLayer(v.id)!!
        val right = p.findLayer(rightId!!)!!
        // Left half plays source 10s -> 6s, right half continues 6s -> 0s.
        assertEquals(10 * SEC, left.sourceTimeAt(0L))
        assertEquals(6 * SEC, right.sourceTimeAt(0L))
    }

    @Test fun splitOutsideLayerDoesNothing() {
        val v = videoLayer()
        val (p, right) = ProjectOps.splitLayer(emptyProject(v), v.id, 20 * SEC)
        assertNull(right)
        assertEquals(v, p.findLayer(v.id))
    }

    @Test fun splitKeepsAnimationContinuous() {
        val base = shapeLayer(duration = 4 * SEC)
        val anim = AnimatedProperty(
            Vec2.ZERO,
            listOf(Keyframe(0L, Vec2(0f, 0f), Easing.Linear), Keyframe(4 * SEC, Vec2(400f, 0f), Easing.Linear)),
        )
        val l = base.copy(transform = base.transform.copy(position = anim))
        val (p, rightId) = ProjectOps.splitLayer(emptyProject(l), l.id, SEC)
        val right = p.findLayer(rightId!!)!!
        // Absolute time 2s: original value 200.
        assertEquals(200f, right.transform.position.at(2 * SEC - right.startUs).x, 1e-2f)
    }

    @Test fun trimStartKeepsKeyframesGluedToContent() {
        val base = shapeLayer(duration = 4 * SEC)
        val anim = AnimatedProperty(
            Vec2.ZERO,
            listOf(Keyframe(0L, Vec2(0f, 0f), Easing.Linear), Keyframe(4 * SEC, Vec2(400f, 0f), Easing.Linear)),
        )
        val l = base.copy(transform = base.transform.copy(position = anim))
        val before = l.transform.position.at(2 * SEC).x
        val p = ProjectOps.trimStart(emptyProject(l), l.id, SEC)
        val t = p.findLayer(l.id)!!
        assertEquals(SEC, t.startUs)
        assertEquals(3 * SEC, t.durationUs)
        assertEquals(before, t.transform.position.at(2 * SEC - t.startUs).x, 1e-2f)
    }

    @Test fun trimMediaCannotExtendPastSource() {
        val v = videoLayer(sourceDuration = 10 * SEC)
        val shortened = ProjectOps.trimEnd(emptyProject(v), v.id, 4 * SEC)
        assertEquals(4 * SEC, shortened.findLayer(v.id)!!.durationUs)
        val extended = ProjectOps.trimEnd(shortened, v.id, 99 * SEC)
        assertEquals(10 * SEC, extended.findLayer(v.id)!!.durationUs)
        val head = ProjectOps.trimStart(extended, v.id, -5 * SEC)
        assertEquals(0L, head.findLayer(v.id)!!.startUs)
    }

    @Test fun trimStartAdvancesSourceIn() {
        val v = videoLayer()
        val p = ProjectOps.trimStart(emptyProject(v), v.id, 3 * SEC)
        val t = p.findLayer(v.id)!!
        assertEquals(3 * SEC, t.source.inUs)
        assertEquals(7 * SEC, t.durationUs)
    }

    @Test fun duplicateCreatesIndependentCopy() {
        val l = shapeLayer("a")
        val (p, ids) = ProjectOps.duplicateLayers(emptyProject(l), setOf(l.id))
        assertEquals(2, p.layers.size)
        assertNotEquals(l.id, ids.single())
    }

    @Test fun groupAndUngroupRoundTripPositions() {
        val a = shapeLayer("a", position = Vec2(100f, 100f))
        val b = shapeLayer("b", position = Vec2(300f, 500f), track = 1)
        val p0 = emptyProject(a, b)
        val (grouped, gid) = ProjectOps.groupLayers(p0, setOf(a.id, b.id), "Group")
        assertEquals(1, grouped.layers.size)
        val (back, _) = ProjectOps.ungroup(grouped, gid!!)
        val na = back.layer("a")
        val nb = back.layer("b")
        assertEquals(100f, na.transform.position.base.x, 1e-3f)
        assertEquals(500f, nb.transform.position.base.y, 1e-3f)
    }

    @Test fun groupedLayersRenderWhereTheyWere() {
        val a = shapeLayer("a", position = Vec2(100f, 100f))
        val p0 = emptyProject(a)
        val (grouped, _) = ProjectOps.groupLayers(p0, setOf(a.id), "Group")
        val c = FrameEvaluator.evaluate(grouped, 0L).items.single().matrix.map(50f, 50f)
        c.x.near(100f); c.y.near(100f)
    }

    @Test fun rippleDeleteClosesTheGap() {
        val a = shapeLayer("a", start = 0L, duration = 2 * SEC)
        val b = shapeLayer("b", start = 2 * SEC, duration = 2 * SEC)
        var p = ProjectOps.addLayer(emptyProject(), a, track = 0)
        p = ProjectOps.addLayer(p, b, track = 0)
        assertEquals(p.layer("a").track, p.layer("b").track)
        val r = ProjectOps.rippleDelete(p, setOf(a.id))
        assertEquals(0L, r.layer("b").startUs)
    }

    @Test fun removeLayerClearsDanglingParents() {
        val a = shapeLayer("a")
        val b = shapeLayer("b", track = 1).copy(parentId = a.id)
        val p = ProjectOps.removeLayers(emptyProject(a, b), setOf(a.id))
        assertNull(p.layers.single().parentId)
    }

    @Test fun setParentPreservesWorldPosition() {
        val parent = shapeLayer("parent", position = Vec2(100f, 100f))
        val child = shapeLayer("child", position = Vec2(300f, 300f), track = 1)
        val p = ProjectOps.setParent(emptyProject(parent, child), child.id, parent.id, 0L)
        val c = FrameEvaluator.evaluate(p, 0L).items.first { it.layer.name == "child" }.matrix.map(50f, 50f)
        c.x.near(300f); c.y.near(300f)
    }

    @Test fun setParentRejectsCycles() {
        val a = shapeLayer("a")
        val b = shapeLayer("b", track = 1).copy(parentId = a.id)
        val p = ProjectOps.setParent(emptyProject(a, b), a.id, b.id, 0L)
        assertNull(p.layer("a").parentId)
    }

    @Test fun reorderMovesLayerAboveNeighbor() {
        val a = shapeLayer("a", track = 0)
        val b = shapeLayer("b", track = 1)
        val p = ProjectOps.reorderLayer(emptyProject(a, b), a.id, +1)
        assertTrue(p.layer("a").track > p.layer("b").track)
    }

    @Test fun speedChangeAdjustsDuration() {
        val v = videoLayer()
        val p = ProjectOps.setSpeed(emptyProject(v), v.id, 2f)
        assertEquals(5 * SEC, p.findLayer(v.id)!!.durationUs)
    }

    @Test fun freezeFrameInsertsHoldBetweenHalves() {
        val v = videoLayer()
        val p = ProjectOps.freezeFrame(emptyProject(v), v.id, 4 * SEC, 2 * SEC)
        assertEquals(3, p.layers.size)
        val frozen = p.layers.first { it.timeRemap.freezeAtUs != null }
        assertEquals(4 * SEC, frozen.timeRemap.freezeAtUs)
        assertEquals(2 * SEC, frozen.durationUs)
        val right = p.layers.maxBy { it.startUs }
        assertEquals(6 * SEC, right.startUs)
    }

    @Test fun canvasIsAlwaysEven() {
        val p = ProjectOps.setCanvas(emptyProject(), CanvasSpec(1081, 1921, 30))
        assertEquals(0, p.canvas.width % 2)
        assertEquals(0, p.canvas.height % 2)
    }
}
