package app.dinduy.frame.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    private fun history(): Pair<ProjectHistory, Layer> {
        val l = shapeLayer("a")
        return ProjectHistory(emptyProject(l)) to l
    }

    private fun moveTo(id: String, x: Float) = Commands.UpdateLayer(id, "move") {
        it.copy(transform = it.transform.copy(position = constant(Vec2(x, 0f))))
    }

    @Test fun undoRedoRoundTrip() {
        val (h, l) = history()
        assertTrue(h.execute(moveTo(l.id, 10f)))
        assertTrue(h.canUndo)
        h.undo()
        assertEquals(540f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
        assertTrue(h.canRedo)
        h.redo()
        assertEquals(10f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
    }

    @Test fun noOpCommandIsNotRecorded() {
        val (h, _) = history()
        assertFalse(h.execute(Commands.Rename("Test")))
        assertFalse(h.canUndo)
    }

    @Test fun newEditClearsRedo() {
        val (h, l) = history()
        h.execute(moveTo(l.id, 1f))
        h.undo()
        h.execute(moveTo(l.id, 2f))
        assertFalse(h.canRedo)
    }

    @Test fun gestureBecomesOneUndoStep() {
        val (h, l) = history()
        h.beginGesture("move")
        for (x in 1..50) h.updateFromStart(moveTo(l.id, x.toFloat()))
        h.commitGesture()
        assertEquals(50f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
        h.undo()
        assertEquals(540f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
        assertFalse(h.canUndo)
    }

    @Test fun cancelledGestureRestoresStart() {
        val (h, l) = history()
        h.beginGesture("move")
        h.updateFromStart(moveTo(l.id, 99f))
        h.cancelGesture()
        assertEquals(540f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
        assertFalse(h.canUndo)
    }

    @Test fun batchIsOneStep() {
        val (h, l) = history()
        h.execute(Commands.Batch("batch", listOf(moveTo(l.id, 5f), Commands.Rename("New"))))
        h.undo()
        assertEquals("Test", h.current.name)
        assertEquals(540f, h.current.findLayer(l.id)!!.transform.position.base.x, 0f)
    }

    @Test fun undoIsUnlimited() {
        val (h, l) = history()
        for (i in 1..500) h.execute(moveTo(l.id, i.toFloat()))
        var steps = 0
        while (h.undo()) steps++
        assertEquals(500, steps)
    }
}
