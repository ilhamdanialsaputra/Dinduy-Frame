package app.dinduy.frame.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.ui.FrameShapes
import app.dinduy.frame.ui.rememberPolygonShape
import app.dinduy.frame.ui.R as UiR
import androidx.graphics.shapes.RoundedPolygon

internal class TemplateInfo(val id: TemplateId, val title: Int, val preset: CanvasPreset, val seconds: Int, val shape: RoundedPolygon)

internal val TemplateCatalog = listOf(
    TemplateInfo(TemplateId.HELLO_MOTION, UiR.string.template_hello, CanvasPreset.PORTRAIT_9_16, 5, FrameShapes.Cookie),
    TemplateInfo(TemplateId.COUNTDOWN, UiR.string.template_countdown, CanvasPreset.SQUARE_1_1, 4, FrameShapes.Clover),
    TemplateInfo(TemplateId.COLOR_LOOP, UiR.string.template_loop, CanvasPreset.SQUARE_1_1, 4, FrameShapes.Flower),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TemplatesTab(state: LazyGridState, onTemplate: (TemplateId) -> Unit, onBlank: (CanvasPreset) -> Unit) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(UiR.string.nav_templates)) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { inner ->
        LazyVerticalGrid(
            GridCells.Fixed(2), Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()), state,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { GridHeader(UiR.string.templates_examples) }
            items(TemplateCatalog.size) { i -> TemplateCard(TemplateCatalog[i], i, { onTemplate(TemplateCatalog[i].id) }, Modifier.aspectRatio(0.8f)) }
            item(span = { GridItemSpan(maxLineSpan) }) { GridHeader(UiR.string.templates_blank) }
            items(CanvasPreset.entries.toList()) { p -> PresetCard(p, { onBlank(p) }) }
        }
    }
}

@Composable
private fun GridHeader(title: Int) {
    Text(stringResource(title), Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge)
}

/** A starter project. The decorative polygon is tone-on-tone and bleeds off the corner. */
@Composable
internal fun TemplateCard(info: TemplateInfo, index: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (index % 3) {
        0 -> cs.primaryContainer to cs.onPrimaryContainer
        1 -> cs.secondaryContainer to cs.onSecondaryContainer
        else -> cs.tertiaryContainer to cs.onTertiaryContainer
    }
    Surface(onClick, modifier, shape = RoundedCornerShape(28.dp), color = bg) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 28.dp, y = (-28).dp).size(120.dp)
                    .clip(rememberPolygonShape(info.shape)).background(fg.copy(alpha = 0.12f)),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                Text(stringResource(info.title), style = MaterialTheme.typography.titleMedium, color = fg)
                Text(
                    stringResource(presetRes(info.preset)) + " · " + info.seconds + " s",
                    style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.8f),
                )
            }
        }
    }
}

@Composable
private fun PresetCard(preset: CanvasPreset, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ratio = preset.width.toFloat() / preset.height
    val w = if (ratio >= 1f) 64f else 64f * ratio
    val h = if (ratio >= 1f) 64f / ratio else 64f
    Surface(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = cs.surfaceContainer) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(8.dp)).background(cs.primary.copy(alpha = 0.18f)))
            }
            Text(presetLabel(preset), style = MaterialTheme.typography.titleSmall)
        }
    }
}

private fun presetRes(p: CanvasPreset): Int = when (p) {
    CanvasPreset.PORTRAIT_9_16 -> UiR.string.preset_9_16; CanvasPreset.SQUARE_1_1 -> UiR.string.preset_1_1; CanvasPreset.LANDSCAPE_16_9 -> UiR.string.preset_16_9
    CanvasPreset.PORTRAIT_4_5 -> UiR.string.preset_4_5; CanvasPreset.LANDSCAPE_4_3 -> UiR.string.preset_4_3; CanvasPreset.PORTRAIT_3_4 -> UiR.string.preset_3_4
    CanvasPreset.CINEMA_21_9 -> UiR.string.preset_21_9
}
