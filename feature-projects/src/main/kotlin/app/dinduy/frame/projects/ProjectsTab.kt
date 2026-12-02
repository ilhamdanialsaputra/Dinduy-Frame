package app.dinduy.frame.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.LottieHero
import app.dinduy.frame.ui.LottieRes
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProjectsTab(vm: ProjectsViewModel, ui: ProjectsUi, state: LazyGridState, actions: ProjectActions, onNew: () -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    // The FAB shows its label until the list scrolls away from the top.
    val expanded by remember { derivedStateOf { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < 24 } }
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(UiR.string.nav_projects)) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew, expanded = expanded,
                icon = { Icon(Icons.Rounded.Add, null) },
                text = { Text(stringResource(UiR.string.action_new_project)) },
            )
        },
    ) { inner ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding())) {
            // Always at least two columns; more on wide screens.
            val columns = maxOf(2, (maxWidth / 190.dp).toInt())
            LazyVerticalGrid(
                GridCells.Fixed(columns), Modifier.fillMaxSize(), state,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ui.items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            if (ui.items.size == 1) stringResource(UiR.string.projects_count_one) else stringResource(UiR.string.projects_count, ui.items.size),
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (ui.crash != null || ui.unfinishedProject != null || ui.exportInterrupted) {
                    item(span = { GridItemSpan(maxLineSpan) }) { RecoveryCard(vm, ui, actions.open) }
                }
                if (!ui.loading && ui.items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { EmptyState(onNew) }
                }
                items(ui.items, key = { it.id }) { meta -> ProjectCard(vm, meta, ui.thumbVersion, actions) }
            }
        }
    }
}

@Composable
private fun EmptyState(onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LottieHero(LottieRes.Empty, Modifier.size(220.dp))
        Text(stringResource(UiR.string.projects_empty_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(UiR.string.projects_empty_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
        PillButton(stringResource(UiR.string.action_new_project), onNew, tone = PillTone.FILLED, icon = Icons.Rounded.Add)
    }
}

@Composable
internal fun ProjectCard(vm: ProjectsViewModel, meta: ProjectMeta, thumbVersion: Int, actions: ProjectActions) {
    val thumb = rememberThumb(vm, meta, thumbVersion)
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Card(
        onClick = { actions.open(meta.id) }, shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
    ) {
        Column {
            ThumbBox(thumb, Modifier.fillMaxWidth().aspectRatio(1f), inset = 12.dp)
            Row(Modifier.padding(start = 16.dp, top = 4.dp, bottom = 4.dp, end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${meta.width}×${meta.height} · ${formatDuration(meta.durationUs)}", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant, maxLines = 1)
                }
                androidx.compose.foundation.layout.Box {
                    ExpressiveIconButton(Icons.Rounded.MoreVert, stringResource(UiR.string.cd_project_menu), { menu = true })
                    ProjectMenu(menu, { menu = false }, meta, actions)
                }
            }
        }
    }
}
