package app.dinduy.frame.model

/** Ready-made [Command]s covering every editing action. */
object Commands {
    class AddLayer(private val layer: Layer, private val intoGroupId: String? = null, private val track: Int? = null) : Command {
        override val label = "add_layer"
        override fun apply(project: Project) = ProjectOps.addLayer(project, layer, intoGroupId, track)
    }

    class RemoveLayers(private val ids: Set<String>) : Command {
        override val label = "delete_layers"
        override fun apply(project: Project) = ProjectOps.removeLayers(project, ids)
    }

    class RippleDelete(private val ids: Set<String>) : Command {
        override val label = "ripple_delete"
        override fun apply(project: Project) = ProjectOps.rippleDelete(project, ids)
    }

    /** Generic single-layer edit. [label] must be a stable key, [edit] a pure function. */
    class UpdateLayer(private val id: String, override val label: String, private val edit: (Layer) -> Layer) : Command {
        override fun apply(project: Project) = ProjectOps.updateLayer(project, id, edit)
    }

    class UpdateLayers(private val ids: Set<String>, override val label: String, private val edit: (Layer) -> Layer) : Command {
        override fun apply(project: Project) = ProjectOps.updateLayers(project, ids, edit)
    }

    class SplitLayer(private val id: String, private val atUs: TimeUs) : Command {
        override val label = "split"
        override fun apply(project: Project) = ProjectOps.splitLayer(project, id, atUs).first
    }

    class TrimStart(private val id: String, private val newStartUs: TimeUs) : Command {
        override val label = "trim"
        override fun apply(project: Project) = ProjectOps.trimStart(project, id, newStartUs)
    }

    class TrimEnd(private val id: String, private val newEndUs: TimeUs) : Command {
        override val label = "trim"
        override fun apply(project: Project) = ProjectOps.trimEnd(project, id, newEndUs)
    }

    class MoveLayers(private val ids: Set<String>, private val deltaUs: TimeUs, private val trackDelta: Int) : Command {
        override val label = "move"
        override fun apply(project: Project) = ProjectOps.moveLayers(project, ids, deltaUs, trackDelta)
    }

    class MoveLayer(private val id: String, private val startUs: TimeUs, private val track: Int?) : Command {
        override val label = "move"
        override fun apply(project: Project) = ProjectOps.moveLayer(project, id, startUs, track)
    }

    class Reorder(private val id: String, private val delta: Int) : Command {
        override val label = "reorder"
        override fun apply(project: Project) = ProjectOps.reorderLayer(project, id, delta)
    }

    class BringToFront(private val id: String) : Command {
        override val label = "reorder"
        override fun apply(project: Project) = ProjectOps.bringToFront(project, id)
    }

    class SendToBack(private val id: String) : Command {
        override val label = "reorder"
        override fun apply(project: Project) = ProjectOps.sendToBack(project, id)
    }

    class Duplicate(private val ids: Set<String>) : Command {
        override val label = "duplicate"
        override fun apply(project: Project) = ProjectOps.duplicateLayers(project, ids).first
    }

    class Group(private val ids: Set<String>, private val name: String) : Command {
        override val label = "group"
        override fun apply(project: Project) = ProjectOps.groupLayers(project, ids, name).first
    }

    class Ungroup(private val id: String) : Command {
        override val label = "ungroup"
        override fun apply(project: Project) = ProjectOps.ungroup(project, id).first
    }

    class SetParent(private val id: String, private val parentId: String?, private val atUs: TimeUs) : Command {
        override val label = "set_parent"
        override fun apply(project: Project) = ProjectOps.setParent(project, id, parentId, atUs)
    }

    class SetSpeed(private val id: String, private val speed: Float) : Command {
        override val label = "speed"
        override fun apply(project: Project) = ProjectOps.setSpeed(project, id, speed)
    }

    class SetReverse(private val id: String, private val reverse: Boolean) : Command {
        override val label = "reverse"
        override fun apply(project: Project) = ProjectOps.setReverse(project, id, reverse)
    }

    class SetLoop(private val id: String, private val loop: Boolean) : Command {
        override val label = "loop"
        override fun apply(project: Project) = ProjectOps.setLoop(project, id, loop)
    }

    class FreezeFrame(private val id: String, private val atUs: TimeUs, private val durationUs: TimeUs) : Command {
        override val label = "freeze_frame"
        override fun apply(project: Project) = ProjectOps.freezeFrame(project, id, atUs, durationUs)
    }

    class SetCanvas(private val canvas: CanvasSpec) : Command {
        override val label = "canvas"
        override fun apply(project: Project) = ProjectOps.setCanvas(project, canvas)
    }

    class Rename(private val name: String) : Command {
        override val label = "rename"
        override fun apply(project: Project) = project.copy(name = name.trim().ifEmpty { project.name })
    }

    class AddMarker(private val marker: Marker) : Command {
        override val label = "add_marker"
        override fun apply(project: Project) = ProjectOps.addMarker(project, marker)
    }

    class RemoveMarker(private val id: String) : Command {
        override val label = "remove_marker"
        override fun apply(project: Project) = ProjectOps.removeMarker(project, id)
    }

    class MoveMarker(private val id: String, private val timeUs: TimeUs) : Command {
        override val label = "move_marker"
        override fun apply(project: Project) = ProjectOps.moveMarker(project, id, timeUs)
    }

    class AddSwatch(private val color: ArgbColor) : Command {
        override val label = "add_swatch"
        override fun apply(project: Project) = ProjectOps.addSwatch(project, color)
    }

    /** Applies several commands as ONE undo step. */
    class Batch(override val label: String, private val commands: List<Command>) : Command {
        override fun apply(project: Project) = commands.fold(project) { p, c -> c.apply(p) }
    }

    /** Replaces the whole project (used by "restore version"). */
    class Replace(private val replacement: Project, override val label: String = "restore") : Command {
        override fun apply(project: Project) = replacement
    }
}
