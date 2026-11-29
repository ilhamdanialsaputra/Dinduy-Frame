package app.dinduy.frame.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A named, atomic change to a [Project]. Every edit in the app, including gestures, goes through a command. */
interface Command {
    /** Short key used to look up the user-facing undo label (the UI maps keys to English strings). */
    val label: String

    /** Returns the edited project. Must be pure. Returning the same instance means "no change". */
    fun apply(project: Project): Project
}

/**
 * Unlimited undo/redo over immutable snapshots (cheap thanks to structural sharing).
 * Gestures: call [beginGesture], then [update] many times (each applies on top of the gesture's start),
 * then [commitGesture]. The whole gesture becomes ONE undo step. Not thread safe: use from one thread;
 * other threads may read the published [project] flow.
 */
class ProjectHistory(initial: Project) {
    private data class Entry(val label: String, val before: Project, val after: Project)

    private val undoStack = ArrayList<Entry>()
    private val redoStack = ArrayList<Entry>()
    private val _project = MutableStateFlow(initial)
    private val _stackVersion = MutableStateFlow(0)

    private var gestureStart: Project? = null
    private var gestureLabel: String = ""

    /** The current project. */
    val project: StateFlow<Project> get() = _project

    /** Increments whenever undo/redo availability or labels may have changed. */
    val stackVersion: StateFlow<Int> get() = _stackVersion

    val current: Project get() = _project.value
    val canUndo: Boolean get() = gestureStart == null && undoStack.isNotEmpty()
    val canRedo: Boolean get() = gestureStart == null && redoStack.isNotEmpty()
    val undoLabel: String? get() = undoStack.lastOrNull()?.label
    val redoLabel: String? get() = redoStack.lastOrNull()?.label
    val inGesture: Boolean get() = gestureStart != null

    /** Applies [command] as one undo step. Returns true if the project changed. */
    fun execute(command: Command): Boolean {
        if (gestureStart != null) { update(command); return true }
        val before = _project.value
        val after = command.apply(before)
        if (after === before || after == before) return false
        undoStack += Entry(command.label, before, after)
        redoStack.clear()
        _project.value = after
        bump()
        return true
    }

    fun beginGesture(label: String) {
        if (gestureStart != null) commitGesture()
        gestureStart = _project.value
        gestureLabel = label
    }

    /** Applies [command] to the gesture's CURRENT state; commands should be idempotent against the start state. */
    fun update(command: Command) {
        if (gestureStart == null) { execute(command); return }
        _project.value = command.apply(_project.value)
    }

    /** Replaces the live state with [command] applied to the gesture START, so repeated updates do not accumulate. */
    fun updateFromStart(command: Command) {
        val start = gestureStart ?: run { execute(command); return }
        _project.value = command.apply(start)
    }

    fun commitGesture() {
        val start = gestureStart ?: return
        gestureStart = null
        val after = _project.value
        if (after != start) {
            undoStack += Entry(gestureLabel, start, after)
            redoStack.clear()
        }
        bump()
    }

    fun cancelGesture() {
        val start = gestureStart ?: return
        gestureStart = null
        _project.value = start
        bump()
    }

    fun undo(): Boolean {
        if (gestureStart != null) cancelGesture()
        val e = undoStack.removeLastOrNull() ?: return false
        redoStack += e
        _project.value = e.before
        bump()
        return true
    }

    fun redo(): Boolean {
        if (gestureStart != null) cancelGesture()
        val e = redoStack.removeLastOrNull() ?: return false
        undoStack += e
        _project.value = e.after
        bump()
        return true
    }

    /** Replaces the project without recording history (used after load or crash recovery). Clears the stacks. */
    fun reset(project: Project) {
        undoStack.clear()
        redoStack.clear()
        gestureStart = null
        _project.value = project
        bump()
    }

    private fun bump() {
        _stackVersion.value = _stackVersion.value + 1
    }
}
