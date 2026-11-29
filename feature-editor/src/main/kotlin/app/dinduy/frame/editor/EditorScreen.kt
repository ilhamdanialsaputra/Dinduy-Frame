package app.dinduy.frame.editor

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.NavigateBefore
import androidx.compose.material.icons.rounded.NavigateNext
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinduy.frame.engine.PreviewEngine
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.Project
import app.dinduy.frame.timeline.TimelineRows
import app.dinduy.frame.timeline.TimelineState
import app.dinduy.frame.timeline.TimelineView
import app.dinduy.frame.timeline.formatTimecode
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.LoadingBlob
import app.dinduy.frame.ui.LocalLeftHanded
import app.dinduy.frame.ui.MorphingTransportButton
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.TransportMode
import app.dinduy.frame.ui.rememberHaptics
import app.dinduy.frame.ui.R as UiR

/** One button in the contextual toolbar. */
private class Tool(val icon: ImageVector, val label: Int, val selected: Boolean = false, val onClick: () -> Unit)

/**
 * The editor. Layout follows the thumb: preview on top, everything you touch in the lower half:
 * transport, timeline, contextual toolbar, bottom panels, the Add button and the Thumb Dial.
 */
@Composable
fun EditorScreen(vm: EditorViewModel, settings: SettingsValues, onExit: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val engine by vm.preview.collectAsStateWithLifecycle()
    val project by vm.project.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    // Messages
    val msg = ui.message
    if (msg != null) {
        val text = stringResource(msg.textRes, *msg.args.toTypedArray())
        val action = msg.actionRes?.let { stringResource(it) }
        LaunchedEffect(msg.id) {
            val r = snackbar.showSnackbar(text, actionLabel = action, withDismissAction = action == null)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) msg.action?.invoke()
            vm.dismissMessage()
        }
    }

    BackHandler(enabled = ui.phase == EditorPhase.READY) {
        when {
            ui.recordMotion.active -> vm.stopRecordMotion()
            ui.dial.open -> vm.openDial(false)
            ui.panel != Panel.NONE -> vm.closePanel()
            ui.selection.isNotEmpty() -> vm.clearSelection()
            else -> { vm.closeEditor(); onExit() }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        when {
            ui.phase == EditorPhase.LOADING || (ui.phase == EditorPhase.READY && engine == null) -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingBlob(size = 64.dp) }
            }
            ui.phase == EditorPhase.FAILED -> FailedScreen(vm, onExit)
            else -> EditorContent(vm, ui, project, engine!!, settings, snackbar, onExit)
        }
    }
}

@Composable
private fun FailedScreen(vm: EditorViewModel, onExit: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(UiR.string.error_project_load_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(UiR.string.error_project_load_body), Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
        PillButton(stringResource(UiR.string.action_back), onExit, tone = PillTone.FILLED)
        val report = vm.crashReportText()
        if (report != null) {
            PillButton(stringResource(UiR.string.action_report), {
                val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                ctx.startActivity(Intent.createChooser(i, null))
            }, Modifier.padding(top = 8.dp), tone = PillTone.TONAL)
        }
    }
}

@Composable
private fun EditorContent(
    vm: EditorViewModel, ui: EditorUiState, project: Project, engine: PreviewEngine, settings: SettingsValues,
    snackbar: SnackbarHostState, onExit: () -> Unit,
) {
    val ctx = LocalContext.current
    val haptics = rememberHaptics()
    val left = LocalLeftHanded.current
    val pvState = engine.state.collectAsState()
    val frameState = engine.frame.collectAsState()
    val isPlaying by remember(engine) { derivedStateOf { pvState.value.isPlaying } }
    val audioPreparing by remember(engine) { derivedStateOf { pvState.value.audioPreparing } }
    val loopOn by remember(engine) { derivedStateOf { pvState.value.loop } }
    val timelineState = remember { TimelineState() }
    val rows = remember(project, ui.expandedGroups, ui.expandedMotion) { TimelineRows.build(project, ui.expandedGroups, ui.expandedMotion) }
    val selectedLayers = remember(project, ui.selection) { ui.selection.mapNotNull { project.findLayer(it) } }
    val kind = remember(selectedLayers) { kindOf(selectedLayers) }
    var showAddText by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }

    // Pickers
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris -> vm.importMedia(uris) }
    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.importMedia(uris) }
    val pickAnything = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> vm.importMedia(uris) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) vm.startVoiceOver() }

    val actions = remember(vm) { vm.timelineActions }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(vm, ui, project, onBack = { vm.closeEditor(); onExit() }, onRename = { showRename = true }, onExport = { vm.openPanel(Panel.EXPORT) })

            // Preview
            Box(Modifier.weight(1f).fillMaxWidth()) {
                PreviewCanvas(
                    vm = vm, ui = ui, project = project, frame = frameState, preview = pvState, settings = settings,
                    positionUs = { pvState.value.positionUs }, modifier = Modifier.fillMaxSize(),
                    description = stringResource(UiR.string.cd_preview),
                )
                // Hold-to-peek mini timeline
                AnimatedVisibility(
                    ui.peekTimeline, Modifier.align(Alignment.BottomCenter).padding(12.dp),
                    enter = fadeIn(FrameMotion.effects()) + slideInVertically(FrameMotion.spatial()) { it / 2 },
                    exit = fadeOut(FrameMotion.effects()) + slideOutVertically(FrameMotion.spatial()) { it / 2 },
                ) {
                    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f), shadowElevation = 8.dp) {
                        TimelineView(
                            project, rows, ui.selection, ui.keyframeSelection, ui.multiSelect, { pvState.value.positionUs }, timelineState,
                            vm.timelineMedia, actions, followPlayhead = true, modifier = Modifier.fillMaxWidth().height(140.dp),
                        )
                    }
                }
                // Smart suggestion chip
                val s = ui.suggestion
                AnimatedVisibility(s != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), enter = fadeIn(FrameMotion.effects()) + slideInVertically(FrameMotion.playful()) { it }, exit = fadeOut(FrameMotion.effects())) {
                    if (s != null) SuggestionChip(s.kind, onApply = { haptics.perform(HapticKind.CONFIRM); vm.applySuggestion() }, onDismiss = vm::dismissSuggestion)
                }
                if (ui.importing != null) ImportBanner(ui.importing, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                if (audioPreparing) AudioBadge(Modifier.align(Alignment.TopEnd).padding(12.dp))
                if (ui.recordMotion.active) RecordBanner(onStop = vm::stopRecordMotion, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                if (ui.voiceRecording) VoiceBanner(ui.voiceLevel, onStop = vm::stopVoiceOver, onCancel = vm::cancelVoiceOver, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                // Canvas aids
                CanvasAids(vm, ui, settings, Modifier.align(if (left) Alignment.TopEnd else Alignment.TopStart).padding(8.dp))
            }

            TransportBar(vm, ui, engine, pvState, isPlaying, loopOn, selectedLayers.isNotEmpty(), left)

            Box(Modifier.fillMaxWidth().height(196.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
                TimelineView(
                    project, rows, ui.selection, ui.keyframeSelection, ui.multiSelect, { pvState.value.positionUs }, timelineState,
                    vm.timelineMedia, actions, followPlayhead = isPlaying, modifier = Modifier.fillMaxSize(),
                    describe = stringResource(UiR.string.cd_timeline),
                )
                TimelineZoomButtons(timelineState, project, Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd).padding(6.dp))
            }

            ContextToolbar(vm, ui, kind, selectedLayers, onAdd = { vm.openPanel(Panel.ADD) })
        }

        // Add button + Thumb Dial live at the bottom corner near the thumb
        Row(
            Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).navigationBarsPadding().padding(end = 14.dp, start = 14.dp, bottom = 154.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom,
        ) {
            if (!left) ThumbDialButton(vm, ui)
            AddFab(onClick = { vm.openPanel(Panel.ADD) })
            if (left) ThumbDialButton(vm, ui)
        }
        if (ui.dial.open) ThumbDial(vm, ui, left)

        // Bottom panels
        AnimatedVisibility(
            ui.panel != Panel.NONE, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(FrameMotion.spatial()) { it } + fadeIn(FrameMotion.effects()),
            exit = slideOutVertically(FrameMotion.spatial()) { it } + fadeOut(FrameMotion.effects()),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                PanelHost(
                    vm, ui, project, settings, Modifier.fillMaxWidth().heightIn(max = maxHeight * 0.62f).navigationBarsPadding(),
                    onPickMedia = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    onPickAudio = { pickAudio.launch(arrayOf("audio/*")) },
                    onPickAny = { pickAnything.launch(arrayOf("video/*", "image/*", "audio/*")) },
                    onAddText = { showAddText = true },
                    onRecordVoice = {
                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startVoiceOver()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                )
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp)) { data ->
            Snackbar(data, shape = RoundedCornerShape(20.dp))
        }
    }

    if (showAddText) TextEntryDialog(stringResource(UiR.string.dialog_add_text_title), "", onConfirm = { showAddText = false; if (it.isNotBlank()) vm.addText(it) }, onDismiss = { showAddText = false })
    if (showRename) TextEntryDialog(stringResource(UiR.string.dialog_rename_project), project.name, onConfirm = { showRename = false; vm.renameProject(it) }, onDismiss = { showRename = false })
    ExportResultDialog(vm, ui)
}

@Composable
private fun TopBar(vm: EditorViewModel, ui: EditorUiState, project: Project, onBack: () -> Unit, onRename: () -> Unit, onExport: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ExpressiveIconButton(Icons.Rounded.ArrowBack, stringResource(UiR.string.action_back), onBack)
        Text(
            project.name, Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onRename).padding(horizontal = 8.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        ExpressiveIconButton(Icons.Rounded.Undo, stringResource(UiR.string.action_undo), vm::undo, enabled = ui.canUndo)
        ExpressiveIconButton(Icons.Rounded.Redo, stringResource(UiR.string.action_redo), vm::redo, enabled = ui.canRedo)
        PillButton(stringResource(UiR.string.action_export), onExport, icon = Icons.Rounded.Download, tone = PillTone.FILLED, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun TransportBar(
    vm: EditorViewModel, ui: EditorUiState, engine: PreviewEngine, pv: androidx.compose.runtime.State<app.dinduy.frame.engine.PreviewState>,
    isPlaying: Boolean, loopOn: Boolean, hasSelection: Boolean, left: Boolean,
) {
    val project by vm.project.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TimeReadout(pv, project, Modifier.widthIn(min = 84.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(Icons.Rounded.SkipPrevious, stringResource(UiR.string.cd_prev_motion_point), { vm.seekToKeyframe(false) })
            ExpressiveIconButton(Icons.Rounded.NavigateBefore, stringResource(UiR.string.cd_prev_frame), { vm.stepFrames(-1) })
            MorphingTransportButton(
                if (isPlaying) TransportMode.PAUSE else TransportMode.PLAY, vm::togglePlay,
                stringResource(if (isPlaying) UiR.string.cd_pause else UiR.string.cd_play), Modifier.padding(horizontal = 4.dp),
            )
            ExpressiveIconButton(Icons.Rounded.NavigateNext, stringResource(UiR.string.cd_next_frame), { vm.stepFrames(1) })
            ExpressiveIconButton(Icons.Rounded.SkipNext, stringResource(UiR.string.cd_next_motion_point), { vm.seekToKeyframe(true) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(Icons.Rounded.Loop, stringResource(UiR.string.cd_loop), { engine.setLoop(!loopOn) }, selected = loopOn)
            MorphingTransportButton(
                if (ui.recordMotion.active) TransportMode.RECORDING else TransportMode.RECORD,
                { if (ui.recordMotion.active) vm.stopRecordMotion() else vm.startRecordMotion() },
                stringResource(UiR.string.cd_record_motion), size = 48.dp,
            )
        }
    }
}

@Composable
private fun TimeReadout(pv: androidx.compose.runtime.State<app.dinduy.frame.engine.PreviewState>, project: Project, modifier: Modifier) {
    val frame by remember(project.canvas.fps) { derivedStateOf { pv.value.positionUs * project.canvas.fps / 1_000_000L } }
    Column(modifier) {
        Text(formatTimecode(frame * 1_000_000L / project.canvas.fps, project.canvas.fps, true), style = MaterialTheme.typography.titleSmall)
        Text(formatTimecode(project.durationUs, project.canvas.fps, false), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun TimelineZoomButtons(state: TimelineState, project: Project, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ExpressiveIconButton(Icons.Rounded.Add, stringResource(UiR.string.cd_zoom_in), { state.zoomAround(0f, 1.5f, 8f, project.canvas.fps * 120f) }, size = 40.dp, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        ExpressiveIconButton(Icons.Rounded.Timeline, stringResource(UiR.string.cd_zoom_fit), { state.scrollUs = 0L; state.pxPerSecond = 120f }, size = 40.dp, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    }
}

@Composable
private fun CanvasAids(vm: EditorViewModel, ui: EditorUiState, s: SettingsValues, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val bg = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
        ExpressiveIconButton(Icons.Rounded.OpenWith, stringResource(UiR.string.cd_reset_view), vm::resetCanvasView, size = 40.dp, containerColor = bg)
        ExpressiveIconButton(Icons.Rounded.AutoAwesome, stringResource(UiR.string.cd_onion_skin), { vm.setOnion(!ui.showOnion) }, selected = ui.showOnion, size = 40.dp, containerColor = if (ui.showOnion) null else bg)
    }
}

@Composable
private fun AddFab(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    ExpressiveIconButton(Icons.Rounded.Add, stringResource(UiR.string.action_add), onClick, size = 64.dp, containerColor = cs.primary, contentColor = cs.onPrimary)
}

@Composable
private fun ContextToolbar(vm: EditorViewModel, ui: EditorUiState, kind: LayerKind, layers: List<Layer>, onAdd: () -> Unit) {
    val tools = remember(kind, ui.panel, ui.multiSelect, layers) { toolsFor(vm, ui, kind, layers) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (t in tools) ToolButton(t)
    }
}

private fun toolsFor(vm: EditorViewModel, ui: EditorUiState, kind: LayerKind, layers: List<Layer>): List<Tool> {
    fun panel(p: Panel, icon: ImageVector, label: Int) = Tool(icon, label, ui.panel == p) { vm.openPanel(if (ui.panel == p) Panel.NONE else p) }
    val split = Tool(Icons.Rounded.ContentCut, UiR.string.tool_split) { vm.splitAtPlayhead() }
    val dup = Tool(Icons.Rounded.ContentCopy, UiR.string.tool_duplicate) { vm.duplicateSelection() }
    val del = Tool(Icons.Rounded.Delete, UiR.string.tool_delete) { vm.deleteSelection() }
    val rip = Tool(Icons.Rounded.DeleteSweep, UiR.string.tool_ripple_delete) { vm.deleteSelection(ripple = true) }
    val lock = Tool(if (layers.any { it.locked }) Icons.Rounded.Lock else Icons.Rounded.LockOpen, UiR.string.tool_lock) { vm.toggleLock() }
    val multi = Tool(Icons.Rounded.CheckBox, UiR.string.tool_select_many, ui.multiSelect) { vm.setMultiSelect(!ui.multiSelect) }
    return when (kind) {
        LayerKind.NONE -> listOf(
            panel(Panel.ADD, Icons.Rounded.Add, UiR.string.tool_add), panel(Panel.LAYERS, Icons.Rounded.Layers, UiR.string.tool_layers),
            Tool(Icons.Rounded.Flag, UiR.string.tool_marker) { vm.addMarker() }, split, multi, panel(Panel.PROJECT, Icons.Rounded.Settings, UiR.string.tool_project),
        )
        LayerKind.VIDEO -> listOf(split, panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform), panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_motion),
            panel(Panel.SPEED, Icons.Rounded.Speed, UiR.string.tool_speed), panel(Panel.AUDIO, Icons.Rounded.GraphicEq, UiR.string.tool_audio), panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects),
            panel(Panel.LAYERS, Icons.Rounded.Layers, UiR.string.tool_layers), dup, lock, del, rip)
        LayerKind.IMAGE, LayerKind.ANIMATED -> listOf(split, panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform), panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_motion),
            panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects), panel(Panel.LAYERS, Icons.Rounded.Layers, UiR.string.tool_layers), dup, lock, del, rip)
        LayerKind.AUDIO -> listOf(split, panel(Panel.AUDIO, Icons.Rounded.GraphicEq, UiR.string.tool_audio), panel(Panel.SPEED, Icons.Rounded.Speed, UiR.string.tool_speed), panel(Panel.LAYERS, Icons.Rounded.Layers, UiR.string.tool_layers), dup, lock, del, rip)
        LayerKind.TEXT -> listOf(panel(Panel.TEXT, Icons.Rounded.TextFields, UiR.string.tool_text), panel(Panel.STYLE, Icons.Rounded.Palette, UiR.string.tool_style), panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform),
            panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_motion), panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects), split, dup, lock, del, rip)
        LayerKind.SHAPE -> listOf(panel(Panel.STYLE, Icons.Rounded.Palette, UiR.string.tool_style), panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform), panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_motion),
            panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects), split, dup, lock, del, rip)
        LayerKind.GROUP -> listOf(Tool(Icons.Rounded.CallSplit, UiR.string.tool_ungroup) { vm.ungroupSelection() }, panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform),
            panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_motion), panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects), split, dup, lock, del, rip)
        LayerKind.ADJUSTMENT -> listOf(panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects), panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform), split, dup, lock, del, rip)
        LayerKind.MIXED -> listOf(Tool(Icons.Rounded.Folder, UiR.string.tool_group) { vm.groupSelection() }, panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform), panel(Panel.LAYERS, Icons.Rounded.Layers, UiR.string.tool_layers), multi, dup, lock, del, rip)
    }
}

@Composable
private fun ToolButton(t: Tool) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ExpressiveIconButton(t.icon, stringResource(t.label), t.onClick, selected = t.selected, size = 48.dp)
        Text(stringResource(t.label), style = MaterialTheme.typography.labelSmall, color = if (t.selected) cs.primary else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun TextEntryDialog(title: String, initial: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = false, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ onConfirm(text) }) { Text(stringResource(UiR.string.action_ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(UiR.string.action_cancel)) } },
    )
}
