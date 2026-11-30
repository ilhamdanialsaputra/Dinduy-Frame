package app.dinduy.frame.projects

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.R as UiR

private class Destination(val filled: ImageVector, val outlined: ImageVector, val label: Int)

private val Destinations = listOf(
    Destination(Icons.Filled.Home, Icons.Outlined.Home, UiR.string.nav_home),
    Destination(Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary, UiR.string.nav_projects),
    Destination(Icons.Filled.Dashboard, Icons.Outlined.Dashboard, UiR.string.nav_templates),
    Destination(Icons.Filled.Settings, Icons.Outlined.Settings, UiR.string.nav_settings),
)

/**
 * The app's home: four top-level destinations in a navigation bar.
 * Home (continue + start), Projects (2-column grid), Templates (examples and blank canvases), Settings.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProjectsScreen(vm: ProjectsViewModel, settings: SettingsValues, versionName: String, onOpen: (String) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showNew by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ProjectMeta?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectMeta?>(null) }
    var exportTarget by remember { mutableStateOf<ProjectMeta?>(null) }

    val homeState = rememberLazyListState()
    val projectsState = rememberLazyGridState()
    val templatesState = rememberLazyGridState()
    val settingsScroll = rememberScrollState()

    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val t = exportTarget
        if (uri != null && t != null) vm.exportFile(t.id, uri)
        exportTarget = null
    }
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFile(uri) }

    val actions = ProjectActions(
        open = onOpen,
        rename = { renameTarget = it },
        duplicate = { m -> vm.duplicate(m.id, m.name + " " + ctx.getString(UiR.string.project_copy_suffix)) },
        export = { m -> exportTarget = m; createDoc.launch(m.name.replace(Regex("[^A-Za-z0-9 _-]"), "") + ".dframe") },
        delete = { deleteTarget = it },
    )

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            ShortNavigationBar {
                Destinations.forEachIndexed { i, d ->
                    ShortNavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(if (tab == i) d.filled else d.outlined, null) },
                        label = { Text(stringResource(d.label)) },
                    )
                }
            }
        },
    ) { inner ->
        AnimatedContent(
            tab, Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding()),
            transitionSpec = { (fadeIn(FrameMotion.effects()) + scaleIn(FrameMotion.spatial(), initialScale = 0.96f)) togetherWith fadeOut(FrameMotion.effects()) },
            label = "destination",
        ) { t ->
            when (t) {
                0 -> HomeTab(
                    vm, ui, homeState, onOpen = onOpen, onNew = { showNew = true }, onOpenFile = { openDoc.launch(arrayOf("*/*")) },
                    onSeeAll = { tab = 1 }, onTemplate = { id -> vm.createFromTemplate(id, onOpen) },
                )
                1 -> ProjectsTab(vm, ui, projectsState, actions, onNew = { showNew = true })
                2 -> TemplatesTab(templatesState, onTemplate = { id -> vm.createFromTemplate(id, onOpen) }, onBlank = { p -> vm.createBlank("", p, onOpen) })
                else -> SettingsTab(vm, settings, versionName, settingsScroll)
            }
        }
    }

    if (showNew) NewProjectSheet(onDismiss = { showNew = false }, onCreate = { name, preset -> showNew = false; vm.createBlank(name, preset, onOpen) })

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

/** What a project card can do; shared by the carousel and the grid. */
internal class ProjectActions(
    val open: (String) -> Unit,
    val rename: (ProjectMeta) -> Unit,
    val duplicate: (ProjectMeta) -> Unit,
    val export: (ProjectMeta) -> Unit,
    val delete: (ProjectMeta) -> Unit,
)

/** Recovery after a crash or a killed export. Shown at the top of Home. */
@Composable
internal fun RecoveryCard(vm: ProjectsViewModel, ui: ProjectsUi, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer, modifier = modifier.fillMaxWidth()) {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewProjectSheet(onDismiss: () -> Unit, onCreate: (String, CanvasPreset) -> Unit) {
    var name by remember { mutableStateOf("") }
    var preset by remember { mutableStateOf(CanvasPreset.PORTRAIT_9_16) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(stringResource(UiR.string.new_project_title), Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), singleLine = true,
                label = { Text(stringResource(UiR.string.prop_project_name)) }, shape = RoundedCornerShape(16.dp),
            )
            SectionTitle(stringResource(UiR.string.section_canvas), Modifier.padding(horizontal = 4.dp))
            for (row in CanvasPreset.entries.chunked(4)) {
                Row(Modifier.padding(horizontal = 24.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in row) ToggleChip(presetLabel(p), preset == p, { preset = p })
                }
            }
            Row(Modifier.padding(24.dp)) {
                PillButton(stringResource(UiR.string.action_create_blank), { onCreate(name, preset) }, Modifier.weight(1f), Icons.Rounded.Add, PillTone.FILLED)
            }
        }
    }
}

@Composable
internal fun presetLabel(p: CanvasPreset): String = stringResource(
    when (p) {
        CanvasPreset.PORTRAIT_9_16 -> UiR.string.preset_9_16; CanvasPreset.SQUARE_1_1 -> UiR.string.preset_1_1; CanvasPreset.LANDSCAPE_16_9 -> UiR.string.preset_16_9
        CanvasPreset.PORTRAIT_4_5 -> UiR.string.preset_4_5; CanvasPreset.LANDSCAPE_4_3 -> UiR.string.preset_4_3; CanvasPreset.PORTRAIT_3_4 -> UiR.string.preset_3_4
        CanvasPreset.CINEMA_21_9 -> UiR.string.preset_21_9
    },
)
