package app.dinduy.frame.editor

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.AudioSettings
import app.dinduy.frame.model.BlendMode
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.model.Commands
import app.dinduy.frame.model.EffectInstance
import app.dinduy.frame.model.EffectKind
import app.dinduy.frame.model.FloatSpace
import app.dinduy.frame.model.Insets
import app.dinduy.frame.model.InsetsSpace
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.PropKey
import app.dinduy.frame.model.LayerProperties
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.Vec2Space
import app.dinduy.frame.model.constant
import app.dinduy.frame.ui.BottomPanel
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.ColorDot
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun localOf(vm: EditorViewModel, layer: Layer, pos: TimeUs): TimeUs = (pos - vm.absoluteStartOf(layer)).coerceIn(0L, layer.durationUs)

/** Hosts whichever bottom panel is open. Panels show values at the playhead (refreshed at ~10 Hz while playing). */
@Composable
fun PanelHost(
    vm: EditorViewModel, ui: EditorUiState, project: Project, settings: SettingsValues, modifier: Modifier,
    onPickMedia: () -> Unit, onPickAudio: () -> Unit, onPickAny: () -> Unit, onAddText: () -> Unit, onRecordVoice: () -> Unit, onImportModel: () -> Unit = {},
) {
    val engine by vm.preview.collectAsStateWithLifecycle()
    val pvState = engine?.state?.collectAsState()
    // Exact while paused (the Motion point diamonds need the true playhead); coarse while playing so panels do not recompose every frame.
    val pos by remember(pvState) { derivedStateOf {
        val st = pvState?.value
        val p = st?.positionUs ?: 0L
        if (st?.isPlaying == true) (p / 100_000L) * 100_000L else p
    } }
    val frameState = engine?.frame?.collectAsState()
    val layers = ui.selection.mapNotNull { project.findLayer(it) }
    val primary = layers.firstOrNull()
    val title = when (ui.panel) {
        Panel.ADD -> UiR.string.panel_add; Panel.LAYERS -> UiR.string.panel_layers; Panel.TRANSFORM -> UiR.string.panel_transform
        Panel.STYLE -> UiR.string.panel_style; Panel.TEXT -> UiR.string.panel_text; Panel.AUDIO -> UiR.string.panel_audio
        Panel.SPEED -> UiR.string.panel_speed; Panel.MOTION -> UiR.string.panel_animate; Panel.KEYFRAME -> UiR.string.panel_keyframe; Panel.CURVE -> UiR.string.panel_curve; Panel.EFFECTS -> UiR.string.panel_effects
        Panel.FILTERS -> UiR.string.panel_filters; Panel.TRANSITIONS -> UiR.string.panel_transitions
        Panel.PROJECT -> UiR.string.panel_project; Panel.EXPORT -> UiR.string.panel_export; Panel.COLOR -> UiR.string.panel_color; Panel.NONE -> UiR.string.panel_add
    }
    BottomPanel(stringResource(title), vm::closePanel, modifier) {
        when (ui.panel) {
            Panel.ADD -> AddPanel(vm, onPickMedia, onPickAudio, onPickAny, onAddText, onRecordVoice)
            Panel.LAYERS -> LayersPanel(vm, ui, project)
            Panel.TRANSFORM -> if (primary != null) TransformPanel(vm, project, settings, primary, pos)
            Panel.STYLE -> if (primary != null) StylePanel(vm, ui, primary, pos)
            Panel.TEXT -> if (primary != null) TextPanel(vm, ui, primary, pos, settings)
            Panel.AUDIO -> if (primary != null) AudioPanel(vm, primary, pos, onRecordVoice)
            Panel.SPEED -> if (primary != null) PanelBody {
                // Kecepatan dan suara digabung: satu tombol di dock, satu panel.
                SpeedContent(vm, primary)
                if (primary.content.hasSound) AudioContent(vm, primary, pos, onRecordVoice)
            }
            Panel.MOTION -> if (primary != null) MotionPanel(vm, ui, primary, pos, settings)
            Panel.KEYFRAME -> if (primary != null) KeyframePanel(vm, ui, primary, pos)
            Panel.CURVE -> if (primary != null) CurvePanel(vm, primary, pos)
            Panel.EFFECTS -> if (primary != null) EffectsPanel(vm, primary, pos, onImportModel)
            Panel.FILTERS -> if (primary != null) PanelBody {
                // "Tampilan": filter visual di atas, efek dan AI di bawahnya, dalam satu panel.
                FiltersContent(vm, primary, frameState)
                EffectsContent(vm, primary, pos, onImportModel)
            }
            Panel.TRANSITIONS -> if (primary != null) TransitionsPanel(vm, primary)
            Panel.PROJECT -> ProjectPanel(vm, project, settings)
            Panel.EXPORT -> ExportPanel(vm, ui, project)
            Panel.COLOR -> ColorPickerPanel(vm, ui, project, primary, pos)
            Panel.NONE -> Unit
        }
    }
}

// ------------------------------------------------------------------------------------------------ add

@Composable
private fun AddPanel(vm: EditorViewModel, onPickMedia: () -> Unit, onPickAudio: () -> Unit, onPickAny: () -> Unit, onAddText: () -> Unit, onRecordVoice: () -> Unit) {
    PanelBody {
        SectionTitle(stringResource(UiR.string.section_import))
        EqualRow { PillButton(stringResource(UiR.string.add_photo_video), onPickMedia, Modifier.weight(1f), Icons.Rounded.PhotoLibrary, PillTone.FILLED) }
        EqualRow {
            PillButton(stringResource(UiR.string.add_music), onPickAudio, Modifier.weight(1f), Icons.Rounded.MusicNote)
            PillButton(stringResource(UiR.string.add_voice_over), onRecordVoice, Modifier.weight(1f), Icons.Rounded.Mic)
        }
        EqualRow { PillButton(stringResource(UiR.string.add_any_file), onPickAny, Modifier.weight(1f), Icons.Rounded.Folder, PillTone.OUTLINED) }
        SectionTitle(stringResource(UiR.string.section_create))
        EqualRow {
            PillButton(stringResource(UiR.string.add_text), onAddText, Modifier.weight(1f), Icons.Rounded.TextFields)
            PillButton(stringResource(UiR.string.add_adjustment), { vm.addAdjustment() }, Modifier.weight(1f), Icons.Rounded.Tune)
        }
        SectionTitle(stringResource(UiR.string.section_shapes))
        for (row in ShapeKind.entries.chunked(4)) {
            EqualRow { for (k in row) ToggleChip(stringResource(shapeLabel(k)), false, { vm.addShape(k) }, Modifier.weight(1f)) }
        }
    }
}

// ------------------------------------------------------------------------------------------------ layers

private fun iconFor(c: LayerContent): ImageVector = when (c) {
    is LayerContent.Video -> Icons.Rounded.Videocam
    is LayerContent.Image, is LayerContent.AnimatedImage -> Icons.Rounded.Image
    is LayerContent.Audio -> Icons.Rounded.AudioFile
    is LayerContent.Text -> Icons.Rounded.TextFields
    is LayerContent.Shape -> Icons.Rounded.Star
    is LayerContent.Group -> Icons.Rounded.Folder
    LayerContent.Adjustment -> Icons.Rounded.Tune
}

@Composable
private fun LayersPanel(vm: EditorViewModel, ui: EditorUiState, project: Project) {
    var renaming by remember { mutableStateOf<Layer?>(null) }
    val rows = remember(project) {
        val out = ArrayList<Pair<Layer, Int>>()
        fun walk(list: List<Layer>, depth: Int) {
            for (l in app.dinduy.frame.model.FrameEvaluator.drawOrder(list).asReversed()) {
                out += l to depth
                (l.content as? LayerContent.Group)?.let { walk(it.children, depth + 1) }
            }
        }
        walk(project.layers, 0)
        out
    }
    PanelBody {
        if (rows.isEmpty()) Text(stringResource(UiR.string.layers_empty), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge)
        for ((layer, depth) in rows) {
            LayerRow(vm, layer, depth, layer.id in ui.selection, onRename = { renaming = layer })
        }
    }
    renaming?.let { l ->
        var text by remember(l.id) { mutableStateOf(l.name) }
        AlertDialog(
            onDismissRequest = { renaming = null }, title = { Text(stringResource(UiR.string.dialog_rename_layer)) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.rename(l.id, text); renaming = null }) { Text(stringResource(UiR.string.action_ok)) } },
            dismissButton = { TextButton({ renaming = null }) { Text(stringResource(UiR.string.action_cancel)) } },
        )
    }
}

@Composable
private fun LayerRow(vm: EditorViewModel, layer: Layer, depth: Int, selected: Boolean, onRename: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val offsetX = remember(layer.id) { Animatable(0f) }
    val dragY = remember(layer.id) { Animatable(0f) }
    val rowPx = with(LocalDensity.current) { 56.dp.toPx() }
    val threshold = with(LocalDensity.current) { 96.dp.toPx() }
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp, vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(18.dp)).background(if (offsetX.value > 0) cs.primaryContainer else cs.errorContainer).padding(horizontal = 16.dp),
            horizontalArrangement = if (offsetX.value > 0) Arrangement.Start else Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Icon(if (offsetX.value > 0) Icons.Rounded.ContentCopy else Icons.Rounded.Delete, null, tint = if (offsetX.value > 0) cs.onPrimaryContainer else cs.onErrorContainer)
        }
        Row(
            Modifier.offset { IntOffset(offsetX.value.roundToInt(), dragY.value.roundToInt()) }.fillMaxWidth().height(52.dp)
                .clip(RoundedCornerShape(18.dp)).background(if (selected) cs.secondaryContainer else cs.surfaceContainerHigh)
                .pointerInput(layer.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val x = offsetX.value
                            scope.launch {
                                offsetX.animateTo(0f, app.dinduy.frame.ui.FrameMotion.spatial())
                                if (x < -threshold) vm.deleteOf(layer.id) else if (x > threshold) vm.duplicateOf(layer.id)
                            }
                        },
                        onDragCancel = { scope.launch { offsetX.animateTo(0f) } },
                        onHorizontalDrag = { c, d -> c.consume(); scope.launch { offsetX.snapTo((offsetX.value + d).coerceIn(-threshold * 1.4f, threshold * 1.4f)) } },
                    )
                }
                .clickable { if (selected) onRename() else vm.select(layer.id, vm.ui.value.multiSelect) }
                .padding(start = (8 + depth * 18).dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.DragHandle, stringResource(UiR.string.cd_drag_to_reorder),
                Modifier.size(36.dp).padding(6.dp).pointerInput(layer.id) {
                    detectDragGesturesAfterLongPress(
                        onDragEnd = {
                            val steps = (dragY.value / rowPx).roundToInt()
                            scope.launch { dragY.snapTo(0f) }
                            if (steps != 0) {
                                val dir = if (steps < 0) 1 else -1
                                vm.run(Commands.Batch("reorder", List(kotlin.math.abs(steps)) { Commands.Reorder(layer.id, dir) }))
                            }
                        },
                        onDragCancel = { scope.launch { dragY.snapTo(0f) } },
                        onDrag = { c, d -> c.consume(); scope.launch { dragY.snapTo(dragY.value + d.y) } },
                    )
                },
            )
            Icon(iconFor(layer.content), null, Modifier.padding(horizontal = 6.dp).size(22.dp), tint = cs.onSurfaceVariant)
            Text(layer.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            ExpressiveIconButton(Icons.Rounded.ArrowUpward, stringResource(UiR.string.cd_move_up), { vm.moveOf(layer.id, 1) }, size = 40.dp)
            ExpressiveIconButton(Icons.Rounded.ArrowDownward, stringResource(UiR.string.cd_move_down), { vm.moveOf(layer.id, -1) }, size = 40.dp)
            ExpressiveIconButton(if (layer.hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, stringResource(UiR.string.tool_hide), { vm.toggleHiddenOf(layer.id) }, size = 40.dp)
            ExpressiveIconButton(Icons.Rounded.Headphones, stringResource(UiR.string.tool_solo), { vm.toggleSoloOf(layer.id) }, selected = layer.solo, size = 40.dp)
            ExpressiveIconButton(if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, stringResource(UiR.string.tool_lock), { vm.toggleLockOf(layer.id) }, size = 40.dp)
        }
    }
}

// ------------------------------------------------------------------------------------------------ transform

@Composable
private fun TransformPanel(vm: EditorViewModel, project: Project, settings: SettingsValues, layer: Layer, pos: TimeUs) {
    val local = localOf(vm, layer, pos)
    val t = layer.transform
    val p = t.position.valueAt(local, Vec2Space)
    val s = t.scale.valueAt(local, Vec2Space)
    val rot = t.rotation.valueAt(local, FloatSpace)
    val op = t.opacity.valueAt(local, FloatSpace)
    val an = t.anchor.valueAt(local, Vec2Space)
    val sk = t.skew.valueAt(local, Vec2Space)
    val cr = t.crop.valueAt(local, InsetsSpace)
    val key = vm.forceKey
    val absLocal = pos - vm.absoluteStartOf(layer)
    fun st(k: PropKey) = LayerProperties.statusOf(layer, k, absLocal)
    var nudgeStep by remember { mutableStateOf(1f) }
    fun edit(k: String, f: (Layer, TimeUs) -> app.dinduy.frame.model.Transform) = vm.editLayers(k) { l, lt -> l.copy(transform = f(l, lt.coerceIn(0L, l.durationUs))) }
    PanelBody {
        EditSlider(vm, "scale", stringResource(UiR.string.prop_size), "${(s.x * 100).roundToInt()}%", s.x * 100f, 5f..400f, { v ->
            edit("scale") { l, lt -> val c = l.transform.scale.valueAt(lt, Vec2Space); val ratio = if (c.x == 0f) 1f else c.y / c.x; l.transform.copy(scale = l.transform.scale.editedAt(lt, Vec2(v / 100f, v / 100f * ratio), key)) }
        }, listOf(100f), keyStatus = st(PropKey.SCALE), onKey = { vm.toggleKeyframe(PropKey.SCALE) })
        EditSlider(vm, "rotation", stringResource(UiR.string.prop_rotation), "${rot.roundToInt()}°", rot, -180f..180f, { v ->
            edit("rotation") { l, lt -> l.transform.copy(rotation = l.transform.rotation.editedAt(lt, v, key)) }
        }, listOf(-180f, -135f, -90f, -45f, 0f, 45f, 90f, 135f, 180f), keyStatus = st(PropKey.ROTATION), onKey = { vm.toggleKeyframe(PropKey.ROTATION) })
        EditSlider(vm, "opacity", stringResource(UiR.string.prop_opacity), "${(op * 100).roundToInt()}%", op * 100f, 0f..100f, { v ->
            edit("opacity") { l, lt -> l.transform.copy(opacity = l.transform.opacity.editedAt(lt, v / 100f, key)) }
        }, listOf(0f, 50f, 100f), keyStatus = st(PropKey.OPACITY), onKey = { vm.toggleKeyframe(PropKey.OPACITY) })
        Row(Modifier.fillMaxWidth().padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(UiR.string.section_position), Modifier.weight(1f))
            KeyDiamond(st(PropKey.POSITION), { vm.toggleKeyframe(PropKey.POSITION) })
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ConnectedToggleGroup(listOf("1", "10", "50"), listOf(1f, 10f, 50f).indexOf(nudgeStep).coerceAtLeast(0), { nudgeStep = listOf(1f, 10f, 50f)[it] }, Modifier.weight(1f))
        }
        EqualRow {
            NudgeButton(Icons.Rounded.ArrowUpward, UiR.string.cd_nudge_up) { edit("nudge") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(p.x, p.y - nudgeStep), key)) } }
            NudgeButton(Icons.Rounded.ArrowDownward, UiR.string.cd_nudge_down) { edit("nudge") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(p.x, p.y + nudgeStep), key)) } }
            NudgeButton(Icons.Rounded.ArrowBack, UiR.string.cd_nudge_left) { edit("nudge") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(p.x - nudgeStep, p.y), key)) } }
            NudgeButton(Icons.Rounded.ArrowForward, UiR.string.cd_nudge_right) { edit("nudge") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(p.x + nudgeStep, p.y), key)) } }
        }
        EqualRow {
            PillButton(stringResource(UiR.string.action_center), { edit("center") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, project.canvas.center, key)) } }, Modifier.weight(1f))
            PillButton(stringResource(UiR.string.action_fit), { edit("fit") { l, lt -> val k = minOf(project.canvas.width / l.size.x, project.canvas.height / l.size.y); l.transform.copy(scale = l.transform.scale.editedAt(lt, Vec2(k, k), key), position = l.transform.position.editedAt(lt, project.canvas.center, key)) } }, Modifier.weight(1f))
            PillButton(stringResource(UiR.string.action_fill), { edit("fill") { l, lt -> val k = maxOf(project.canvas.width / l.size.x, project.canvas.height / l.size.y); l.transform.copy(scale = l.transform.scale.editedAt(lt, Vec2(k, k), key), position = l.transform.position.editedAt(lt, project.canvas.center, key)) } }, Modifier.weight(1f))
        }
        EqualRow {
            ToggleChip(stringResource(UiR.string.action_flip_h), t.flipH, { edit("flip") { l, _ -> l.transform.copy(flipH = !l.transform.flipH) } })
            ToggleChip(stringResource(UiR.string.action_flip_v), t.flipV, { edit("flip") { l, _ -> l.transform.copy(flipV = !l.transform.flipV) } })
        }
        if (settings.proMode) {
            SectionTitle(stringResource(UiR.string.section_numeric))
            EqualRow {
                EditScrub(vm, "x", "X", p.x, { v -> edit("x") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(v, p.y), key)) } }, Modifier.weight(1f), "px", 1f, 1, snap = listOf(project.canvas.width / 2f))
                EditScrub(vm, "y", "Y", p.y, { v -> edit("y") { l, lt -> l.transform.copy(position = l.transform.position.editedAt(lt, Vec2(p.x, v), key)) } }, Modifier.weight(1f), "px", 1f, 1, snap = listOf(project.canvas.height / 2f))
            }
            EqualRow {
                EditScrub(vm, "sx", stringResource(UiR.string.prop_scale_x), s.x * 100f, { v -> edit("sx") { l, lt -> l.transform.copy(scale = l.transform.scale.editedAt(lt, Vec2(v / 100f, s.y), key)) } }, Modifier.weight(1f), "%", 1f, 0, 1f..2000f, listOf(100f))
                EditScrub(vm, "sy", stringResource(UiR.string.prop_scale_y), s.y * 100f, { v -> edit("sy") { l, lt -> l.transform.copy(scale = l.transform.scale.editedAt(lt, Vec2(s.x, v / 100f), key)) } }, Modifier.weight(1f), "%", 1f, 0, 1f..2000f, listOf(100f))
            }
            EqualRow {
                EditScrub(vm, "skx", stringResource(UiR.string.prop_skew_x), sk.x, { v -> edit("skx") { l, lt -> l.transform.copy(skew = l.transform.skew.editedAt(lt, Vec2(v, sk.y), key)) } }, Modifier.weight(1f), "°", 1f, 0, -75f..75f, listOf(0f))
                EditScrub(vm, "sky", stringResource(UiR.string.prop_skew_y), sk.y, { v -> edit("sky") { l, lt -> l.transform.copy(skew = l.transform.skew.editedAt(lt, Vec2(sk.x, v), key)) } }, Modifier.weight(1f), "°", 1f, 0, -75f..75f, listOf(0f))
            }
            EqualRow {
                EditScrub(vm, "ax", stringResource(UiR.string.prop_anchor_x), an.x * 100f, { v -> edit("ax") { l, lt -> l.transform.copy(anchor = l.transform.anchor.editedAt(lt, Vec2(v / 100f, an.y), key)) } }, Modifier.weight(1f), "%", 1f, 0, -100f..200f, listOf(0f, 50f, 100f))
                EditScrub(vm, "ay", stringResource(UiR.string.prop_anchor_y), an.y * 100f, { v -> edit("ay") { l, lt -> l.transform.copy(anchor = l.transform.anchor.editedAt(lt, Vec2(an.x, v / 100f), key)) } }, Modifier.weight(1f), "%", 1f, 0, -100f..200f, listOf(0f, 50f, 100f))
            }
        }
        SectionTitle(stringResource(UiR.string.section_crop))
        EqualRow {
            for ((label, ratio) in listOf("" to 0f, "1:1" to 1f, "16:9" to 16f / 9f, "9:16" to 9f / 16f, "4:5" to 0.8f)) {
                val text = if (ratio == 0f) stringResource(UiR.string.crop_none) else label
                ToggleChip(text, false, {
                    edit("crop") { l, lt ->
                        val a = l.size.x / l.size.y
                        val ins = when {
                            ratio == 0f -> Insets.NONE
                            ratio > a -> Insets(top = (1f - a / ratio) / 2f, bottom = (1f - a / ratio) / 2f)
                            else -> Insets(left = (1f - ratio / a) / 2f, right = (1f - ratio / a) / 2f)
                        }
                        l.transform.copy(crop = l.transform.crop.editedAt(lt, ins, key))
                    }
                })
            }
        }
        if (settings.proMode) {
            EqualRow {
                EditScrub(vm, "cl", stringResource(UiR.string.prop_crop_left), cr.left * 100f, { v -> edit("cl") { l, lt -> l.transform.copy(crop = l.transform.crop.editedAt(lt, cr.copy(left = v / 100f).sanitized(), key)) } }, Modifier.weight(1f), "%", 1f, 0, 0f..95f)
                EditScrub(vm, "ct", stringResource(UiR.string.prop_crop_top), cr.top * 100f, { v -> edit("ct") { l, lt -> l.transform.copy(crop = l.transform.crop.editedAt(lt, cr.copy(top = v / 100f).sanitized(), key)) } }, Modifier.weight(1f), "%", 1f, 0, 0f..95f)
            }
            EqualRow {
                EditScrub(vm, "cr", stringResource(UiR.string.prop_crop_right), cr.right * 100f, { v -> edit("cr") { l, lt -> l.transform.copy(crop = l.transform.crop.editedAt(lt, cr.copy(right = v / 100f).sanitized(), key)) } }, Modifier.weight(1f), "%", 1f, 0, 0f..95f)
                EditScrub(vm, "cb", stringResource(UiR.string.prop_crop_bottom), cr.bottom * 100f, { v -> edit("cb") { l, lt -> l.transform.copy(crop = l.transform.crop.editedAt(lt, cr.copy(bottom = v / 100f).sanitized(), key)) } }, Modifier.weight(1f), "%", 1f, 0, 0f..95f)
            }
            SectionTitle(stringResource(UiR.string.section_parent))
            val siblings = project.layers.filter { it.id != layer.id }
            ChipRow(listOf<Layer?>(null) + siblings, { it?.id == layer.parentId }, { it?.name ?: stringResource(UiR.string.parent_none) }, { vm.setParent(layer.id, it?.id) })
        }
    }
}

@Composable
private fun NudgeButton(icon: ImageVector, desc: Int, onClick: () -> Unit) {
    ExpressiveIconButton(icon, stringResource(desc), onClick, containerColor = MaterialTheme.colorScheme.secondaryContainer)
}

// ------------------------------------------------------------------------------------------------ audio

@Composable
internal fun ColumnScope.AudioContent(vm: EditorViewModel, layer: Layer, pos: TimeUs, onRecordVoice: () -> Unit) {
    val local = localOf(vm, layer, pos)
    val settings = when (val c = layer.content) { is LayerContent.Video -> c.audio; is LayerContent.Audio -> c.audio; else -> null } ?: return
    val key = vm.forceKey
    fun editAudio(k: String, f: (AudioSettings, TimeUs) -> AudioSettings) = vm.editLayers(k) { l, lt ->
        when (val c = l.content) {
            is LayerContent.Video -> l.copy(content = c.copy(audio = f(c.audio, lt.coerceIn(0L, l.durationUs))))
            is LayerContent.Audio -> l.copy(content = c.copy(audio = f(c.audio, lt.coerceIn(0L, l.durationUs))))
            else -> l
        }
    }
    val vol = settings.volume.valueAt(local, FloatSpace)
    val volStatus = LayerProperties.statusOf(layer, PropKey.VOLUME, pos - vm.absoluteStartOf(layer))
        EditSlider(vm, "volume", stringResource(UiR.string.prop_volume), "${(vol * 100).roundToInt()}%", vol * 100f, 0f..200f, { v -> editAudio("volume") { a, lt -> a.copy(volume = a.volume.editedAt(lt, v / 100f, key)) } }, listOf(0f, 100f), keyStatus = volStatus, onKey = { vm.toggleKeyframe(PropKey.VOLUME) })
        EditSlider(vm, "fade_in", stringResource(UiR.string.prop_fade_in), "${"%.1f".format(settings.fadeInUs / 1_000_000f)}s", settings.fadeInUs / 1_000_000f, 0f..5f, { v -> editAudio("fade_in") { a, _ -> a.copy(fadeInUs = (v * 1_000_000f).toLong()) } })
        EditSlider(vm, "fade_out", stringResource(UiR.string.prop_fade_out), "${"%.1f".format(settings.fadeOutUs / 1_000_000f)}s", settings.fadeOutUs / 1_000_000f, 0f..5f, { v -> editAudio("fade_out") { a, _ -> a.copy(fadeOutUs = (v * 1_000_000f).toLong()) } })
        SwitchRow(stringResource(UiR.string.prop_mute), settings.muted, { m -> editAudio("mute") { a, _ -> a.copy(muted = m) } })
        EqualRow {
            if (layer.content is LayerContent.Video) PillButton(stringResource(UiR.string.action_extract_audio), vm::extractAudio, Modifier.weight(1f), Icons.Rounded.AudioFile)
            PillButton(stringResource(UiR.string.add_voice_over), onRecordVoice, Modifier.weight(1f), Icons.Rounded.Mic)
        }
}

@Composable
private fun AudioPanel(vm: EditorViewModel, layer: Layer, pos: TimeUs, onRecordVoice: () -> Unit) {
    PanelBody { AudioContent(vm, layer, pos, onRecordVoice) }
}

// ------------------------------------------------------------------------------------------------ speed

@Composable
internal fun ColumnScope.SpeedContent(vm: EditorViewModel, layer: Layer) {
    val speed = layer.timeRemap.speed
        EditSlider(vm, "speed", stringResource(UiR.string.prop_speed), "${"%.2f".format(speed)}x", speed, 0.1f..4f, { v -> vm.setSpeed(v) }, listOf(0.5f, 1f, 2f))
        ChipRow(listOf(0.25f, 0.5f, 1f, 1.5f, 2f, 4f), { it == speed }, { "${it}x" }, { vm.setSpeed(it) })
        SwitchRow(stringResource(UiR.string.prop_reverse), layer.timeRemap.reverse, { vm.setReverse(it) })
        SwitchRow(stringResource(UiR.string.prop_loop), layer.timeRemap.loop, { vm.setLoop(it) })
        if (layer.content is LayerContent.Video || layer.content is LayerContent.AnimatedImage) {
            EqualRow { PillButton(stringResource(UiR.string.action_freeze_frame), vm::freezeFrame, Modifier.weight(1f), Icons.Rounded.Image) }
        }
}

@Composable
private fun SpeedPanel(vm: EditorViewModel, layer: Layer) {
    PanelBody { SpeedContent(vm, layer) }
}

// ------------------------------------------------------------------------------------------------ effects

@Composable
internal fun ColumnScope.EffectsContent(vm: EditorViewModel, layer: Layer, pos: TimeUs, onImportModel: () -> Unit) {
    val local = localOf(vm, layer, pos)
    val key = vm.forceKey
        SectionTitle(stringResource(UiR.string.section_blend))
        for (row in BlendMode.entries.chunked(3)) {
            EqualRow { for (m in row) ToggleChip(stringResource(blendLabel(m)), layer.blendMode == m, { vm.editLayers("blend") { l, _ -> l.copy(blendMode = m) } }, Modifier.weight(1f)) }
        }
        SectionTitle(stringResource(UiR.string.section_effects))
        for (e in layer.effects.filter { !it.kind.isFilter }) {
            val v = e.amount.valueAt(local, FloatSpace)
            val range = effectRange(e.kind)
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    EditSlider(vm, "effect", stringResource(effectLabel(e.kind)), "%.2f".format(v), v, range, { nv ->
                        vm.editLayers("effect") { l, lt -> l.copy(effects = l.effects.map { x -> if (x.id == e.id) x.copy(amount = x.amount.editedAt(lt.coerceIn(0L, l.durationUs), nv, key)) else x }) }
                    }, keyStatus = LayerProperties.statusOf(layer, PropKey.EFFECT, pos - vm.absoluteStartOf(layer), e.id), onKey = { vm.toggleKeyframe(PropKey.EFFECT, e.id) })
                }
                ExpressiveIconButton(Icons.Rounded.Delete, stringResource(UiR.string.action_remove_effect), { vm.editLayers("remove_effect") { l, _ -> l.copy(effects = l.effects.filter { x -> x.id != e.id }) } })
            }
        }
        ChipRow(EffectKind.entries.filter { !it.isFilter && it != EffectKind.OPACITY_BOOST } + EffectKind.OPACITY_BOOST, { false }, { stringResource(effectLabel(it)) }, { k ->
            vm.editLayers("add_effect") { l, _ -> l.copy(effects = l.effects + EffectInstance(k, constant(effectDefault(k)))) }
        })
        AiSection(vm, layer, onImportModel)
}

@Composable
private fun EffectsPanel(vm: EditorViewModel, layer: Layer, pos: TimeUs, onImportModel: () -> Unit) {
    PanelBody { EffectsContent(vm, layer, pos, onImportModel) }
}

// ------------------------------------------------------------------------------------------------ project & settings

@Composable
private fun ProjectPanel(vm: EditorViewModel, project: Project, settings: SettingsValues) {
    val c = project.canvas
    PanelBody {
        SectionTitle(stringResource(UiR.string.section_canvas))
        for (row in CanvasPreset.entries.chunked(4)) {
            EqualRow { for (p in row) ToggleChip(stringResource(presetLabel(p)), c.width == p.width && c.height == p.height, { vm.setCanvas(p.toCanvas(c.fps, c.background)) }, Modifier.weight(1f)) }
        }
        EqualRow {
            EditScrub(vm, "canvas_w", stringResource(UiR.string.prop_width), c.width.toFloat(), { v -> vm.setCanvas(c.copy(width = v.roundToInt())) }, Modifier.weight(1f), "px", 2f, 0, 16f..4096f)
            EditScrub(vm, "canvas_h", stringResource(UiR.string.prop_height), c.height.toFloat(), { v -> vm.setCanvas(c.copy(height = v.roundToInt())) }, Modifier.weight(1f), "px", 2f, 0, 16f..4096f)
        }
        SectionTitle(stringResource(UiR.string.prop_fps))
        ChipRow(listOf(24, 25, 30, 50, 60), { it == c.fps }, { "$it" }, { vm.setCanvas(c.copy(fps = it)) })
        EqualRow {
            ColorDot(androidx.compose.ui.graphics.Color(c.background.argb), false, { vm.openColorPicker(ColorTarget.BACKGROUND) }, stringResource(UiR.string.prop_background))
            Text(stringResource(UiR.string.prop_background), Modifier.padding(start = 8.dp).align(Alignment.CenterVertically), style = MaterialTheme.typography.bodyLarge)
        }
        SectionTitle(stringResource(UiR.string.section_editor_settings))
        SwitchRow(stringResource(UiR.string.setting_snapping), settings.snapping, { v -> vm.settings.update { it.copy(snapping = v) } })
        SwitchRow(stringResource(UiR.string.setting_grid), settings.showGrid, { v -> vm.settings.update { it.copy(showGrid = v) } })
        SwitchRow(stringResource(UiR.string.setting_safe_area), settings.showSafeArea, { v -> vm.settings.update { it.copy(showSafeArea = v) } })
        SwitchRow(stringResource(UiR.string.setting_rulers), settings.showRulers, { v -> vm.settings.update { it.copy(showRulers = v) } })
        SwitchRow(stringResource(UiR.string.setting_left_handed), settings.leftHanded, { v -> vm.settings.update { it.copy(leftHanded = v) } })
        SwitchRow(stringResource(UiR.string.setting_haptics), settings.haptics, { v -> vm.settings.update { it.copy(haptics = v) } })
        SectionTitle(stringResource(UiR.string.setting_theme))
        val modes = listOf("SYSTEM", "LIGHT", "DARK", "AMOLED")
        ConnectedToggleGroup(
            listOf(stringResource(UiR.string.theme_system), stringResource(UiR.string.theme_light), stringResource(UiR.string.theme_dark), stringResource(UiR.string.theme_amoled)),
            modes.indexOf(settings.themeMode).coerceAtLeast(0), { i -> vm.settings.update { it.copy(themeMode = modes[i]) } }, Modifier.padding(horizontal = 16.dp),
        )
        SwitchRow(stringResource(UiR.string.setting_dynamic_color), settings.dynamicColor, { v -> vm.settings.update { it.copy(dynamicColor = v) } })
    }
}
