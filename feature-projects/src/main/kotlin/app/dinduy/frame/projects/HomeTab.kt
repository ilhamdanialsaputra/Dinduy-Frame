package app.dinduy.frame.projects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.ui.FrameShapes
import app.dinduy.frame.ui.rememberPolygonShape
import app.dinduy.frame.ui.R as UiR

/**
 * Home, laid out like Clipa: brand bar, greeting, one big "new project" card with quick actions beside it,
 * quick canvas starters, templates, then the recent projects as a two column grid.
 */
@Composable
internal fun HomeTab(
    vm: ProjectsViewModel, ui: ProjectsUi, state: LazyListState, actions: ProjectActions,
    onOpen: (String) -> Unit, onNew: () -> Unit, onOpenFile: () -> Unit, onSeeAll: () -> Unit,
    onTemplate: (TemplateId) -> Unit, onBlank: (CanvasPreset) -> Unit, onTemplates: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), state, contentPadding = PaddingValues(bottom = 32.dp)) {
        item { BrandBar() }
        if (ui.crash != null || ui.unfinishedProject != null || ui.exportInterrupted) {
            item { RecoveryCard(vm, ui, onOpen, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(stringResource(UiR.string.home_greeting), style = MaterialTheme.typography.headlineLarge)
                Text(stringResource(UiR.string.home_subtitle), style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant)
            }
        }
        item { Hero(onNew, onOpenFile, onTemplates) }
        item { SectionHeader(UiR.string.home_quick_start, null, {}) }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(CanvasPreset.entries.toList()) { p -> CanvasChip(p) { onBlank(p) } }
            }
        }
        item { SectionHeader(UiR.string.home_for_you, UiR.string.home_see_all, onTemplates) }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(TemplateCatalog.size) { i ->
                    TemplateCard(TemplateCatalog[i], i, { onTemplate(TemplateCatalog[i].id) }, Modifier.width(152.dp).height(196.dp))
                }
            }
        }
        item { SectionHeader(UiR.string.home_recent, if (ui.items.size > 4) UiR.string.home_see_all else null, onSeeAll) }
        if (ui.items.isEmpty()) {
            item {
                Text(
                    stringResource(UiR.string.home_no_recent), Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
                )
            }
        } else {
            val rows = ui.items.take(8).chunked(2)
            items(rows.size) { r ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (meta in rows[r]) Box(Modifier.weight(1f)) { ProjectCard(vm, meta, ui.thumbVersion, actions) }
                    if (rows[r].size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun BrandBar() {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(rememberPolygonShape(FrameShapes.Cookie)).background(cs.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = cs.onPrimary)
        }
        Text(stringResource(UiR.string.app_name), Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun SectionHeader(title: Int, action: Int?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (action != null) TextButton(onAction) { Text(stringResource(action)) }
    }
}

/** The big "new project" card (a slowly turning cookie) with two quick actions beside it. */
@Composable
private fun Hero(onNew: () -> Unit, onOpenFile: () -> Unit, onTemplates: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val turn = rememberInfiniteTransition(label = "hero").animateFloat(
        0f, 360f, infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "turn",
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(onNew, Modifier.weight(1.35f).height(188.dp), shape = RoundedCornerShape(32.dp), color = cs.primaryContainer) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.align(Alignment.Center).padding(bottom = 36.dp).size(88.dp).graphicsLayer { rotationZ = turn.value }
                        .clip(rememberPolygonShape(FrameShapes.Cookie)).background(cs.primary),
                )
                Box(Modifier.align(Alignment.Center).padding(bottom = 36.dp).size(88.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(40.dp), tint = cs.onPrimary)
                }
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                    Text(stringResource(UiR.string.action_new_project), style = MaterialTheme.typography.titleLarge, color = cs.onPrimaryContainer)
                    Text(stringResource(UiR.string.home_new_sub), style = MaterialTheme.typography.labelMedium, color = cs.onPrimaryContainer.copy(alpha = 0.8f), maxLines = 2)
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            MiniAction(Icons.Rounded.FileOpen, UiR.string.home_open_file, cs.secondaryContainer, cs.onSecondaryContainer, onOpenFile, Modifier.weight(1f))
            MiniAction(Icons.Rounded.AutoAwesomeMosaic, UiR.string.nav_templates, cs.tertiaryContainer, cs.onTertiaryContainer, onTemplates, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MiniAction(icon: ImageVector, label: Int, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, onClick: () -> Unit, modifier: Modifier) {
    Surface(onClick, modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = bg) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = fg)
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 2)
        }
    }
}

/** A quick canvas starter: a tiny shape in the real aspect ratio plus its name. Tap and the editor opens. */
@Composable
private fun CanvasChip(preset: CanvasPreset, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ratio = preset.width.toFloat() / preset.height
    val w = if (ratio >= 1f) 26f else 26f * ratio
    val h = if (ratio >= 1f) 26f / ratio else 26f
    Surface(onClick, shape = RoundedCornerShape(20.dp), color = cs.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(5.dp)).background(cs.primary.copy(alpha = 0.55f)))
            }
            Text(presetLabel(preset), style = MaterialTheme.typography.labelLarge)
        }
    }
}
