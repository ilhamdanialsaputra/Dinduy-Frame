package app.dinduy.frame.projects

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.ui.FrameShapes
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.rememberPolygonShape
import app.dinduy.frame.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeTab(
    vm: ProjectsViewModel, ui: ProjectsUi, state: LazyListState,
    onOpen: (String) -> Unit, onNew: () -> Unit, onOpenFile: () -> Unit, onSeeAll: () -> Unit, onTemplate: (TemplateId) -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(UiR.string.nav_home)) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { inner ->
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = inner.calculateTopPadding(), bottom = 24.dp)) {
            if (ui.crash != null || ui.unfinishedProject != null || ui.exportInterrupted) {
                item { RecoveryCard(vm, ui, onOpen, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
            item { Hero(onNew, onOpenFile) }
            item { SectionHeader(UiR.string.home_continue, if (ui.items.size > 1) UiR.string.home_see_all else null, onSeeAll) }
            if (ui.items.isEmpty()) {
                item {
                    Text(
                        stringResource(UiR.string.home_no_recent), Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                item { RecentCarousel(vm, ui.items.take(6), ui.thumbVersion, onOpen) }
            }
            item { SectionHeader(UiR.string.home_start, null, {}) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(TemplateCatalog.size) { i ->
                        TemplateCard(TemplateCatalog[i], i, { onTemplate(TemplateCatalog[i].id) }, Modifier.width(168.dp).height(216.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: Int, action: Int?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (action != null) TextButton(onAction) { Text(stringResource(action)) }
    }
}

/** The call to action. A slowly turning cookie shape bleeds off the corner. */
@Composable
private fun Hero(onNew: () -> Unit, onOpenFile: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val turn = rememberInfiniteTransition(label = "hero").animateFloat(
        0f, 360f, infiniteRepeatable(tween(48_000, easing = LinearEasing), RepeatMode.Restart), label = "turn",
    )
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), shape = RoundedCornerShape(32.dp), color = cs.primaryContainer) {
        Box {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 48.dp, y = (-40).dp).size(188.dp)
                    .graphicsLayer { rotationZ = turn.value }
                    .clip(rememberPolygonShape(FrameShapes.Cookie)).background(cs.tertiaryContainer),
            )
            Box(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 26.dp).size(56.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Movie, null, Modifier.size(40.dp), tint = cs.onTertiaryContainer)
            }
            Column(Modifier.padding(24.dp)) {
                Spacer(Modifier.height(72.dp))
                Text(stringResource(UiR.string.projects_tagline), style = MaterialTheme.typography.headlineMedium, color = cs.onPrimaryContainer, modifier = Modifier.fillMaxWidth(0.8f))
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(stringResource(UiR.string.action_new_project), onNew, icon = Icons.Rounded.Add, tone = PillTone.FILLED)
                    PillButton(stringResource(UiR.string.home_open_file), onOpenFile, icon = Icons.Rounded.FileOpen, tone = PillTone.TEXT)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecentCarousel(vm: ProjectsViewModel, recent: List<ProjectMeta>, thumbVersion: Int, onOpen: (String) -> Unit) {
    val state = rememberCarouselState { recent.size }
    HorizontalMultiBrowseCarousel(
        state = state, preferredItemWidth = 232.dp,
        modifier = Modifier.fillMaxWidth().height(264.dp), itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) { i ->
        val meta = recent[i]
        val thumb = rememberThumb(vm, meta, thumbVersion)
        val cs = MaterialTheme.colorScheme
        Box(Modifier.fillMaxHeight().maskClip(RoundedCornerShape(28.dp)).clickable { onOpen(meta.id) }) {
            ThumbBox(thumb, Modifier.fillMaxSize(), crop = true)
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(cs.surfaceContainer).padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                Text("${meta.width}×${meta.height} · ${formatDuration(meta.durationUs)}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}
