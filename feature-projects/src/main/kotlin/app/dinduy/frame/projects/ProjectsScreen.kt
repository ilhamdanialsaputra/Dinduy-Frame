package app.dinduy.frame.projects

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.ui.BottomPanel
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.FrameLogo
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.LoadingBlob
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home screen: your projects, a big New button in the thumb corner, examples to start from, and recovery if something went wrong. */
@Composable
fun ProjectsScreen(vm: ProjectsViewModel, settings: SettingsValues, onOpen: (String) -> Unit, onAbout: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var showNew by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<ProjectMeta?>(null) }
    var renameTarget by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectMeta?>(null) }
    var exportTarget by remember { mutableStateOf<ProjectMeta?>(null) }
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val t = exportTarget
        if (uri != null && t != null) vm.exportFile(t.id, uri)
        exportTarget = null
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFile(uri) }
    val left = app.dinduy.frame.ui.LocalLeftHanded.current

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        LazyVerticalGrid(
            GridCells.Adaptive(168.dp), Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 160.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    FrameLogo(size = 56.dp, description = stringResource(UiR.string.app_name))
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(stringResource(UiR.string.app_name), style = MaterialTheme.typography.headlineMedium)
                        Text(stringResource(UiR.string.projects_tagline), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ExpressiveIconButton(Icons.Rounded.FileOpen, stringResource(UiR.string.action_open_project_file), { openDoc.launch(arrayOf("*/*")) })
                    ExpressiveIconButton(Icons.Rounded.Settings, stringResource(UiR.string.panel_settings), { showSettings = true })
                }
            }
            if (ui.crash != null || ui.unfinishedProject != null || ui.exportInterrupted) {
                item(span = { GridItemSpan(maxLineSpan) }) { RecoveryCard(vm, ui, onOpen) }
            }
            if (ui.loading) item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingBlob() } }
            if (!ui.loading && ui.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyState(onNew = { showNew = true }) }
            items(ui.items, key = { it.id }) { meta ->
                ProjectCard(vm, meta, ui.thumbVersion, onOpen = { onOpen(meta.id) }, onMenu = { menuFor = meta }, menuOpen = menuFor?.id == meta.id, onDismissMenu = { menuFor = null },
                    onRename = { menuFor = null; renameTarget = meta }, onDuplicate = { menuFor = null; vm.duplicate(meta.id, meta.name + " " + ctx.getString(UiR.string.project_copy_suffix)) },
                    onExport = { menuFor = null; exportTarget = meta; createDoc.launch(meta.name.replace(Regex("[^A-Za-z0-9 _-]"), "") + ".dframe") },
                    onDelete = { menuFor = null; deleteTarget = meta })
            }
        }
        ExpressiveIconButton(
            Icons.Rounded.Add, stringResource(UiR.string.action_new_project), { showNew = true },
            Modifier.align(if (left) Alignment.BottomStart else Alignment.BottomEnd).navigationBarsPadding().padding(24.dp),
            size = 72.dp, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
        )
        AnimatedVisibility(
            showNew, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(FrameMotion.spatial()) { it } + fadeIn(FrameMotion.effects()), exit = slideOutVertically(FrameMotion.spatial()) { it } + fadeOut(FrameMotion.effects()),
        ) { NewProjectPanel(vm, onClose = { showNew = false }, onCreated = { showNew = false; onOpen(it) }) }
        AnimatedVisibility(
            showSettings, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(FrameMotion.spatial()) { it } + fadeIn(FrameMotion.effects()), exit = slideOutVertically(FrameMotion.spatial()) { it } + fadeOut(FrameMotion.effects()),
        ) { SettingsPanel(vm, settings, onClose = { showSettings = false }, onAbout = { showSettings = false; onAbout() }) }
    }

    ui.messageRes?.let { res ->
        AlertDialog(onDismissRequest = vm::dismissMessage, text = { Text(stringResource(res)) }, confirmButton = { TextButton(vm::dismissMessage) { Text(stringResource(UiR.string.action_ok)) } })
    }
    renameTarget?.let { m ->
        var name by remember(m.id) { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null }, title = { Text(stringResource(UiR.string.dialog_rename_project)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ vm.rename(m.id, name); renameTarget = null }) { Text(stringResource(UiR.string.action_ok)) } },
            dismissButton = { TextButton({ renameTarget = null }) { Text(stringResource(UiR.string.action_cancel)) } },
        )
    }
    deleteTarget?.let { m ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null }, title = { Text(stringResource(UiR.string.dialog_delete_project_title)) },
            text = { Text(stringResource(UiR.string.dialog_delete_project_body, m.name)) },
            confirmButton = { TextButton({ vm.delete(m.id); deleteTarget = null }) { Text(stringResource(UiR.string.action_delete)) } },
            dismissButton = { TextButton({ deleteTarget = null }) { Text(stringResource(UiR.string.action_cancel)) } },
        )
    }
}

@Composable
private fun RecoveryCard(vm: ProjectsViewModel, ui: ProjectsUi, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(if (ui.exportInterrupted) UiR.string.recovery_export_title else UiR.string.recovery_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(stringResource(if (ui.exportInterrupted) UiR.string.recovery_export_body else UiR.string.recovery_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.unfinishedProject?.let { id -> PillButton(stringResource(UiR.string.action_reopen), { vm.dismissRecovery(); onOpen(id) }, tone = PillTone.FILLED) }
                vm.crashReportText()?.let { text ->
                    PillButton(stringResource(UiR.string.action_report), {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                    }, tone = PillTone.TONAL)
                }
                PillButton(stringResource(UiR.string.action_dismiss), vm::dismissRecovery, tone = PillTone.TEXT)
            }
        }
    }
}

@Composable
private fun EmptyState(onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(UiR.string.projects_empty_title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(UiR.string.projects_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PillButton(stringResource(UiR.string.action_new_project), onNew, tone = PillTone.FILLED, icon = Icons.Rounded.Add)
    }
}

@Composable
private fun ProjectCard(
    vm: ProjectsViewModel, meta: ProjectMeta, thumbVersion: Int, onOpen: () -> Unit, onMenu: () -> Unit, menuOpen: Boolean, onDismissMenu: () -> Unit,
    onRename: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit,
) {
    val thumb by produceState<ImageBitmap?>(null, meta.id, meta.modifiedAtMs, thumbVersion) {
        value = withContext(Dispatchers.IO) { loadThumb(vm.thumbnailFile(meta.id)) }
    }
    val cs = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().aspectRatio(0.82f).clip(RoundedCornerShape(28.dp)).clickable(onClick = onOpen), shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerHigh) {
        Box {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                val t = thumb
                if (t != null) Image(t, null, Modifier.fillMaxSize().padding(bottom = 58.dp, top = 8.dp, start = 8.dp, end = 8.dp), contentScale = ContentScale.Fit)
                else FrameLogo(size = 48.dp)
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(cs.surfaceContainerHigh).padding(start = 14.dp, top = 8.dp, bottom = 10.dp, end = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${meta.width}×${meta.height} · ${formatDuration(meta.durationUs)}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, maxLines = 1)
                    }
                    Box {
                        ExpressiveIconButton(Icons.Rounded.MoreVert, stringResource(UiR.string.cd_project_menu), onMenu, size = 48.dp)
                        DropdownMenu(menuOpen, onDismissMenu) {
                            DropdownMenuItem({ Text(stringResource(UiR.string.action_rename)) }, onRename)
                            DropdownMenuItem({ Text(stringResource(UiR.string.action_duplicate)) }, onDuplicate)
                            DropdownMenuItem({ Text(stringResource(UiR.string.action_save_project_file)) }, onExport)
                            DropdownMenuItem({ Text(stringResource(UiR.string.action_delete)) }, onDelete)
                        }
                    }
                }
            }
        }
    }
}

private fun loadThumb(f: File): ImageBitmap? = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() else null

private fun formatDuration(us: Long): String {
    val s = us / 1_000_000L
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

@Composable
private fun NewProjectPanel(vm: ProjectsViewModel, onClose: () -> Unit, onCreated: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf(CanvasPreset.PORTRAIT_9_16) }
    BottomPanel(stringResource(UiR.string.action_new_project), onClose, Modifier.fillMaxWidth().heightIn(max = 560.dp).navigationBarsPadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), singleLine = true, label = { Text(stringResource(UiR.string.prop_project_name)) })
            SectionTitle(stringResource(UiR.string.section_canvas))
            for (row in CanvasPreset.entries.chunked(4)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in row) ToggleChip(presetText(p), preset == p, { preset = p })
                }
            }
            Row(Modifier.padding(16.dp)) { PillButton(stringResource(UiR.string.action_create_blank), { vm.createBlank(name, preset, onCreated) }, Modifier.weight(1f), Icons.Rounded.Add, PillTone.FILLED) }
            SectionTitle(stringResource(UiR.string.section_examples))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton(stringResource(UiR.string.template_hello), { vm.createFromTemplate(TemplateId.HELLO_MOTION, onCreated) }, Modifier.weight(1f))
                PillButton(stringResource(UiR.string.template_countdown), { vm.createFromTemplate(TemplateId.COUNTDOWN, onCreated) }, Modifier.weight(1f))
            }
            Row(Modifier.padding(16.dp, 8.dp)) { PillButton(stringResource(UiR.string.template_loop), { vm.createFromTemplate(TemplateId.COLOR_LOOP, onCreated) }, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun presetText(p: CanvasPreset): String = stringResource(
    when (p) {
        CanvasPreset.PORTRAIT_9_16 -> UiR.string.preset_9_16; CanvasPreset.SQUARE_1_1 -> UiR.string.preset_1_1; CanvasPreset.LANDSCAPE_16_9 -> UiR.string.preset_16_9
        CanvasPreset.PORTRAIT_4_5 -> UiR.string.preset_4_5; CanvasPreset.LANDSCAPE_4_3 -> UiR.string.preset_4_3; CanvasPreset.PORTRAIT_3_4 -> UiR.string.preset_3_4
        CanvasPreset.CINEMA_21_9 -> UiR.string.preset_21_9
    },
)

@Composable
private fun SettingsPanel(vm: ProjectsViewModel, s: SettingsValues, onClose: () -> Unit, onAbout: () -> Unit) {
    val modes = listOf("SYSTEM", "LIGHT", "DARK", "AMOLED")
    BottomPanel(stringResource(UiR.string.panel_settings), onClose, Modifier.fillMaxWidth().heightIn(max = 560.dp).navigationBarsPadding()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp)) {
            SectionTitle(stringResource(UiR.string.setting_theme))
            app.dinduy.frame.ui.ConnectedToggleGroup(
                listOf(stringResource(UiR.string.theme_system), stringResource(UiR.string.theme_light), stringResource(UiR.string.theme_dark), stringResource(UiR.string.theme_amoled)),
                modes.indexOf(s.themeMode).coerceAtLeast(0), { i -> vm.settings.update { it.copy(themeMode = modes[i]) } }, Modifier.padding(horizontal = 16.dp),
            )
            ToggleRow(stringResource(UiR.string.setting_dynamic_color), s.dynamicColor) { v -> vm.settings.update { it.copy(dynamicColor = v) } }
            ToggleRow(stringResource(UiR.string.setting_pro_mode), s.proMode) { v -> vm.settings.update { it.copy(proMode = v) } }
            ToggleRow(stringResource(UiR.string.setting_left_handed), s.leftHanded) { v -> vm.settings.update { it.copy(leftHanded = v) } }
            ToggleRow(stringResource(UiR.string.setting_haptics), s.haptics) { v -> vm.settings.update { it.copy(haptics = v) } }
            SectionTitle(stringResource(UiR.string.setting_performance))
            app.dinduy.frame.ui.ConnectedToggleGroup(
                listOf(stringResource(UiR.string.perf_auto), stringResource(UiR.string.perf_low), stringResource(UiR.string.perf_normal)),
                app.dinduy.frame.engine.PerformanceMode.entries.indexOf(s.performanceMode),
                { i -> vm.settings.update { it.copy(performanceMode = app.dinduy.frame.engine.PerformanceMode.entries[i]) } }, Modifier.padding(horizontal = 16.dp),
            )
            Row(Modifier.padding(16.dp)) {
                PillButton(stringResource(UiR.string.action_replay_tour), { vm.settings.update { it.copy(onboardingDone = false) }; onClose() }, Modifier.weight(1f), tone = PillTone.TONAL)
            }
            Row(Modifier.padding(horizontal = 16.dp)) { PillButton(stringResource(UiR.string.action_about), onAbout, Modifier.weight(1f), tone = PillTone.OUTLINED) }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        androidx.compose.material3.Switch(checked, onChange)
    }
}
