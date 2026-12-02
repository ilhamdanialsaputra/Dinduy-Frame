package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionTest {
    private fun layer() = shapeLayer(duration = 4 * SEC).copy(
        transitionIn = TransitionSpec(TransitionKind.FADE, SEC),
        transitionOut = TransitionSpec(TransitionKind.WIPE_LEFT, SEC),
    )

    @Test fun incomingProgressRisesDuringTheFirstSecond() {
        val t = resolveTransition(layer(), SEC / 2)
        assertNotNull(t)
        assertFalse(t!!.outgoing)
        assertEquals(0.5f, t.progress, 1e-4f)
    }

    @Test fun noTransitionInTheMiddle() {
        assertNull(resolveTransition(layer(), 2 * SEC))
    }

    @Test fun outgoingProgressRisesDuringTheLastSecond() {
        val t = resolveTransition(layer(), 3 * SEC + SEC / 2)
        assertNotNull(t)
        assertTrue(t!!.outgoing)
        assertEquals(0.5f, t.progress, 1e-4f)
    }

    @Test fun durationIsCappedToHalfTheLayer() {
        val l = shapeLayer(duration = SEC).copy(transitionIn = TransitionSpec(TransitionKind.FADE, 5 * SEC))
        val t = resolveTransition(l, SEC / 4)
        assertNotNull(t)
        assertEquals(0.5f, t!!.progress, 1e-4f)
    }

    @Test fun splitMovesTransitionsToTheOuterEdges() {
        val l = layer()
        val (p, rightId) = ProjectOps.splitLayer(emptyProject(l), l.id, 2 * SEC)
        val left = p.findLayer(l.id)!!
        val right = p.findLayer(rightId!!)!!
        assertNotNull(left.transitionIn)
        assertNull(left.transitionOut)
        assertNull(right.transitionIn)
        assertNotNull(right.transitionOut)
    }
}
