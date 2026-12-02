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
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.SwapHoriz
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinduy.frame.engine.PreviewEngine
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.LayerProperties
import app.dinduy.frame.model.Project
import app.dinduy.frame.timeline.TimelineRows
import app.dinduy.frame.timeline.TimelineState
import app.dinduy.frame.timeline.TimelineView
import app.dinduy.frame.timeline.formatTimecode
import app.dinduy.frame.ui.ClipaEditorTheme
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.bounceClick
import app.dinduy.frame.ui.DockItem
import app.dinduy.frame.ui.KeyframeYellow
import app.dinduy.frame.ui.ToolbarItem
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

    // The editor is always dark (like Clipa and CapCut), whatever the app theme is.
    ClipaEditorTheme {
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
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importAiModel(uri) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) vm.startVoiceOver() }

    val actions = remember(vm) { vm.timelineActions }
    val cs = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            TopBar(vm, project, settings, onBack = { vm.closeEditor(); onExit() }, onRename = { showRename = true }, onExport = { vm.openPanel(Panel.EXPORT) })

            // Preview stage
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerLowest),
            ) {
                PreviewCanvas(
                    vm = vm, ui = ui, project = project, frame = frameState, preview = pvState, settings = settings,
                    positionUs = { pvState.value.positionUs }, modifier = Modifier.fillMaxSize(),
                    description = stringResource(UiR.string.cd_preview),
                )
                // Banners: only while something is happening.
                if (ui.importing != null) ImportBanner(ui.importing, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                if (audioPreparing) AudioBadge(Modifier.align(Alignment.TopEnd).padding(12.dp))
                if (ui.recordMotion.active) RecordBanner(onStop = vm::stopRecordMotion, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                if (ui.voiceRecording) VoiceBanner(ui.voiceLevel, onStop = vm::stopVoiceOver, onCancel = vm::cancelVoiceOver, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
                // Only shown once you have zoomed or panned the canvas.
                this@Column.AnimatedVisibility(
                    ui.canvasZoom != 1f, Modifier.align(Alignment.TopStart).padding(12.dp),
                    enter = fadeIn(FrameMotion.effects()) + scaleIn(FrameMotion.spatial()), exit = fadeOut(FrameMotion.effects()) + scaleOut(FrameMotion.spatial()),
                ) { PillButton(stringResource(UiR.string.action_fit_view), vm::resetCanvasView, icon = Icons.Rounded.OpenWith, tone = PillTone.TONAL) }
                // Smart suggestion, one at a time.
                val sug = ui.suggestion
                this@Column.AnimatedVisibility(
                    sug != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                    enter = fadeIn(FrameMotion.effects()) + slideInVertically(FrameMotion.spatial()) { it }, exit = fadeOut(FrameMotion.effects()),
                ) {
                    if (sug != null) SuggestionChip(sug.kind, onApply = { haptics.perform(HapticKind.CONFIRM); vm.applySuggestion() }, onDismiss = vm::dismissSuggestion)
                }
            }

            TransportBar(vm, pvState, project, isPlaying)

            KeyframeBar(vm, ui, project, selectedLayers, pvState)

            // Timeline: the playhead stays in the middle and the clips slide under it (CapCut style).
            Surface(Modifier.fillMaxWidth().height(196.dp), color = cs.surfaceContainerLow, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
                Box(Modifier.fillMaxSize()) {
                    TimelineView(
                        project, rows, ui.selection, ui.keyframeSelection, ui.multiSelect, { pvState.value.positionUs }, timelineState,
                        vm.timelineMedia, actions, followPlayhead = false, modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                        centerPlayhead = true, describe = stringResource(UiR.string.cd_timeline),
                    )
                    TimelinePin(Icons.Rounded.VolumeUp, stringResource(UiR.string.cd_mute_clip), Modifier.align(Alignment.CenterStart).padding(start = 6.dp, top = 24.dp)) {
                        if (selectedLayers.any { it.content.hasSound }) vm.toggleMuteSelection() else vm.toast(UiR.string.msg_select_layer_first)
                    }
                    TimelinePin(Icons.Rounded.Add, stringResource(UiR.string.cd_add_media), Modifier.align(Alignment.CenterEnd).padding(end = 6.dp, top = 24.dp), primary = true) {
                        vm.openPanel(Panel.ADD)
                    }
                }
            }

            BottomToolbar(vm, ui, kind, selectedLayers, onText = { showAddText = true }, onAudio = { pickAudio.launch(arrayOf("audio/*")) }, onRename = { showRename = true })
        }

        // Bottom sheet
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
                    onImportModel = { vm.toast(UiR.string.ai_model_missing); pickModel.launch(arrayOf("*/*")) },
                    onRecordVoice = {
                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startVoiceOver()
                        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                )
            }
        }

        SnackbarHost(snackbar, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp)) { data ->
            Snackbar(data, shape = RoundedCornerShape(16.dp))
        }
    }

    if (showAddText) TextEntryDialog(stringResource(UiR.string.dialog_add_text_title), "", onConfirm = { showAddText = false; if (it.isNotBlank()) vm.addText(it) }, onDismiss = { showAddText = false })
    if (showRename) TextEntryDialog(stringResource(UiR.string.dialog_rename_project), project.name, onConfirm = { showRename = false; vm.renameProject(it) }, onDismiss = { showRename = false })
    ExportResultDialog(vm, ui)
}

@Composable
private fun TopBar(vm: EditorViewModel, project: Project, settings: SettingsValues, onBack: () -> Unit, onRename: () -> Unit, onExport: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    var qualityMenu by remember { mutableStateOf(false) }
    // Minimal: tutup di kiri; kualitas dan Export di kanan. Nama proyek ada di menu titik tiga.
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ExpressiveIconButton(Icons.Rounded.Close, stringResource(UiR.string.action_back), onBack)
        Spacer(Modifier.weight(1f))
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(cs.surfaceContainerHigh)
                    .bounceClick(role = Role.Button) { qualityMenu = true }
                    .padding(start = 14.dp, end = 8.dp).height(36.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(qualityLabel(settings.exportShortSide), style = MaterialTheme.typography.labelLarge)
                Icon(Icons.Rounded.ArrowDropDown, null, Modifier.size(20.dp))
            }
            DropdownMenu(qualityMenu, { qualityMenu = false }) {
                for (q in listOf(720, 1080, 1440, 2160, 0)) {
                    DropdownMenuItem({ Text(qualityLabel(q)) }, { qualityMenu = false; vm.setExportShortSide(q) })
                }
            }
        }
        val exportLabel = stringResource(UiR.string.action_export)
        Box(
            Modifier.padding(start = 10.dp, end = 4.dp).size(44.dp).bounceClick(onClick = onExport).clip(RoundedCornerShape(16.dp)).background(cs.primary)
                .semantics { contentDescription = exportLabel },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Download, null, Modifier.size(24.dp), tint = cs.onPrimary) }
    }
}

/** Time on the left, play in the middle, undo and redo on the right. */
@Composable
private fun TransportBar(vm: EditorViewModel, pv: androidx.compose.runtime.State<app.dinduy.frame.engine.PreviewState>, project: Project, isPlaying: Boolean) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        TimeReadout(pv, project, Modifier.align(Alignment.CenterStart))
        MorphingTransportButton(
            if (isPlaying) TransportMode.PAUSE else TransportMode.PLAY, vm::togglePlay,
            stringResource(if (isPlaying) UiR.string.cd_pause else UiR.string.cd_play), size = 52.dp,
        )
        Row(Modifier.align(Alignment.CenterEnd)) {
            ExpressiveIconButton(Icons.Rounded.Undo, stringResource(UiR.string.action_undo), vm::undo, enabled = ui.canUndo)
            ExpressiveIconButton(Icons.Rounded.Redo, stringResource(UiR.string.action_redo), vm::redo, enabled = ui.canRedo)
        }
    }
}

@Composable
private fun TimeReadout(pv: androidx.compose.runtime.State<app.dinduy.frame.engine.PreviewState>, project: Project, modifier: Modifier) {
    val frame by remember(project.canvas.fps) { derivedStateOf { pv.value.positionUs * project.canvas.fps / 1_000_000L } }
    Column(modifier) {
        Text(formatTimecode(frame * 1_000_000L / project.canvas.fps, project.canvas.fps, true), style = MaterialTheme.typography.titleSmall)
        Text("/ " + formatTimecode(project.durationUs, project.canvas.fps, false), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The CapCut keyframe strip. Appears when a layer is selected: previous point, the big + (add a point here, or remove it when
 * the playhead is on one), next point. It is the only way points are created besides the per-property diamonds and presets.
 */
@Composable
private fun KeyframeBar(
    vm: EditorViewModel, ui: EditorUiState, project: Project, layers: List<Layer>,
    pv: androidx.compose.runtime.State<app.dinduy.frame.engine.PreviewState>,
) {
    val cs = MaterialTheme.colorScheme
    val layer = layers.firstOrNull()
    AnimatedVisibility(
        layer != null && !ui.multiSelect, enter = fadeIn(FrameMotion.effects()) + slideInVertically(FrameMotion.spatial()) { it / 2 }, exit = fadeOut(FrameMotion.effects()),
    ) {
        if (layer == null) return@AnimatedVisibility
        // Dihitung lewat derivedStateOf: bar ini hanya recompose saat HASILNYA berubah, bukan tiap frame saat playback.
        val status by remember(layer, project) { derivedStateOf { vm.standardKeyStatus(pv.value.positionUs) } }
        val hasGap by remember(layer, project) { derivedStateOf { vm.hasSegmentAtPlayhead(pv.value.positionUs) } }
        val count = remember(layer) { LayerProperties.tracks(layer).sumOf { it.keyframes.size } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ExpressiveIconButton(Icons.Rounded.NavigateBefore, stringResource(UiR.string.cd_prev_motion_point), { vm.seekToKeyframe(false) }, size = 40.dp)
            val here = status == LayerProperties.KeyStatus.HERE
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(if (here) KeyframeYellow else cs.surfaceContainerHigh)
                    .clickable(role = Role.Button) { vm.toggleKeyframeHere() }.height(40.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (here) Icons.Rounded.Remove else Icons.Rounded.Add, null, tint = if (here) Color(0xFF3B2F00) else KeyframeYellow, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(if (here) UiR.string.kf_remove_here else UiR.string.kf_add_here), style = MaterialTheme.typography.labelLarge,
                    color = if (here) Color(0xFF3B2F00) else cs.onSurface, maxLines = 1,
                )
            }
            ExpressiveIconButton(Icons.Rounded.NavigateNext, stringResource(UiR.string.cd_next_motion_point), { vm.seekToKeyframe(true) }, size = 40.dp)
            Box(Modifier.weight(1f))
            if (count > 0) Text(stringResource(UiR.string.kf_points_count, count), style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(if (ui.panel == Panel.CURVE) cs.primaryContainer else cs.surfaceContainerHigh)
                    .clickable(enabled = hasGap, role = Role.Button) { vm.openPanel(Panel.CURVE) }.height(40.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.ShowChart, null, Modifier.size(20.dp), tint = if (hasGap) cs.onSurface else cs.onSurface.copy(alpha = 0.38f))
                Text(stringResource(UiR.string.kf_curve), style = MaterialTheme.typography.labelLarge, color = if (hasGap) cs.onSurface else cs.onSurface.copy(alpha = 0.38f))
            }
            ExpressiveIconButton(Icons.Rounded.Timeline, stringResource(UiR.string.panel_keyframe), { vm.openPanel(Panel.KEYFRAME) }, size = 40.dp, selected = ui.panel == Panel.KEYFRAME)
        }
    }
}

/** Round pin floating at the side of the timeline (mute on the left, add on the right), like Clipa. */
@Composable
private fun TimelinePin(icon: ImageVector, description: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (primary) cs.primary else cs.surfaceContainerHighest.copy(alpha = 0.92f))
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (primary) cs.onPrimary else cs.onSurface, modifier = Modifier.size(22.dp)) }
}

/** One button of the dock. */
private class Tool(val icon: ImageVector, val label: Int, val selected: Boolean = false, val onClick: () -> Unit) {
    var accent = false
}

/**
 * Dock mengambang: hanya ikon, dan hanya tool yang aktif menampilkan namanya (melar dengan spring). Tanpa pilihan ia berisi
 * hal-hal untuk memulai; pilih sebuah layer dan ia berubah menjadi tool layer itu, dengan Kembali di kiri. Aksi jarang
 * dipakai ada di menu titik tiga.
 */
@Composable
private fun BottomToolbar(
    vm: EditorViewModel, ui: EditorUiState, kind: LayerKind, layers: List<Layer>,
    onText: () -> Unit, onAudio: () -> Unit, onRename: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var more by remember { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), color = cs.surfaceContainerHigh,
        shape = RoundedCornerShape(32.dp), tonalElevation = 3.dp, shadowElevation = 6.dp,
    ) {
      androidx.compose.animation.AnimatedContent(
        targetState = kind,
        transitionSpec = { (fadeIn(FrameMotion.effects()) + slideInVertically(FrameMotion.playful()) { it / 2 }) togetherWith fadeOut(FrameMotion.effects()) },
        label = "dockSwap",
      ) { k ->
        val tools = remember(k, ui.panel, layers) { toolsFor(vm, ui, k, onText, onAudio) }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            if (k != LayerKind.NONE) DockItem(Icons.Rounded.ArrowBack, stringResource(UiR.string.action_back), false, { vm.clearSelection() })
            for (t in tools) DockItem(t.icon, stringResource(t.label), t.selected, t.onClick, accent = t.accent)
            androidx.compose.foundation.layout.Box {
                DockItem(Icons.Rounded.MoreVert, stringResource(UiR.string.tool_more), more, { more = true })
                DropdownMenu(more, { more = false }) {
                    if (k == LayerKind.NONE) {
                        DropdownMenuItem({ Text(stringResource(UiR.string.dialog_rename_project)) }, { more = false; onRename() }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_marker)) }, { more = false; vm.addMarker() }, leadingIcon = { Icon(Icons.Rounded.Flag, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_layers)) }, { more = false; vm.openPanel(Panel.LAYERS) }, leadingIcon = { Icon(Icons.Rounded.Layers, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_project)) }, { more = false; vm.openPanel(Panel.PROJECT) }, leadingIcon = { Icon(Icons.Rounded.Settings, null) })
                    } else {
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_duplicate)) }, { more = false; vm.duplicateSelection() }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_keyframe)) }, { more = false; vm.openPanel(Panel.KEYFRAME) }, leadingIcon = { Icon(Icons.Rounded.Timeline, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_lock)) }, { more = false; vm.toggleLock() }, leadingIcon = { Icon(if (layers.any { it.locked }) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_ripple_delete)) }, { more = false; vm.deleteSelection(ripple = true) }, leadingIcon = { Icon(Icons.Rounded.DeleteSweep, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_select_many)) }, { more = false; vm.setMultiSelect(!ui.multiSelect) }, leadingIcon = { Icon(Icons.Rounded.CheckBox, null) })
                        DropdownMenuItem({ Text(stringResource(UiR.string.tool_layers)) }, { more = false; vm.openPanel(Panel.LAYERS) }, leadingIcon = { Icon(Icons.Rounded.Layers, null) })
                    }
                }
            }
        }
      }
    }
}

private fun toolsFor(vm: EditorViewModel, ui: EditorUiState, kind: LayerKind, onText: () -> Unit, onAudio: () -> Unit): List<Tool> {
    fun panel(p: Panel, icon: ImageVector, label: Int) = Tool(icon, label, ui.panel == p) { vm.openPanel(if (ui.panel == p) Panel.NONE else p) }
    val split = Tool(Icons.Rounded.ContentCut, UiR.string.tool_split) { vm.splitAtPlayhead() }
    val del = Tool(Icons.Rounded.Delete, UiR.string.tool_delete) { vm.deleteSelection() }
    val move = panel(Panel.TRANSFORM, Icons.Rounded.OpenWith, UiR.string.tool_transform)
    val motion = panel(Panel.MOTION, Icons.Rounded.AutoAwesome, UiR.string.tool_animate)
    // Filter + efek + AI digabung jadi satu panel "tampilan"; kecepatan + suara digabung jadi satu panel.
    val look = panel(Panel.FILTERS, Icons.Rounded.PhotoFilter, UiR.string.tool_filters)
    val transitions = panel(Panel.TRANSITIONS, Icons.Rounded.SwapHoriz, UiR.string.tool_transitions)
    val speed = panel(Panel.SPEED, Icons.Rounded.Speed, UiR.string.tool_speed)
    val effects = panel(Panel.EFFECTS, Icons.Rounded.Tune, UiR.string.tool_effects)
    return when (kind) {
        LayerKind.NONE -> listOf(
            panel(Panel.ADD, Icons.Rounded.Add, UiR.string.tool_add).also { it.accent = true },
            Tool(Icons.Rounded.TextFields, UiR.string.tool_text, false, onText),
            Tool(Icons.Rounded.GraphicEq, UiR.string.tool_audio, false, onAudio),
            split,
        )
        LayerKind.VIDEO -> listOf(split, move, motion, look, transitions, speed, del)
        LayerKind.IMAGE, LayerKind.ANIMATED -> listOf(split, move, motion, look, transitions, del)
        LayerKind.AUDIO -> listOf(split, panel(Panel.AUDIO, Icons.Rounded.GraphicEq, UiR.string.tool_audio), speed, del)
        LayerKind.TEXT -> listOf(panel(Panel.TEXT, Icons.Rounded.TextFields, UiR.string.tool_text), panel(Panel.STYLE, Icons.Rounded.Palette, UiR.string.tool_style), move, motion, transitions, split, del)
        LayerKind.SHAPE -> listOf(panel(Panel.STYLE, Icons.Rounded.Palette, UiR.string.tool_style), move, motion, transitions, split, del)
        LayerKind.GROUP -> listOf(Tool(Icons.Rounded.CallSplit, UiR.string.tool_ungroup) { vm.ungroupSelection() }, move, motion, split, del)
        LayerKind.ADJUSTMENT -> listOf(effects, move, split, del)
        LayerKind.MIXED -> listOf(Tool(Icons.Rounded.Folder, UiR.string.tool_group) { vm.groupSelection() }, move, del)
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
