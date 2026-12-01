package app.dinduy.frame.projects

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.PerformanceMode
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.R as UiR

/**
 * Settings in grouped lists: each group is one container whose first and last rows have large corners
 * and whose inner rows have small ones, the way Android's own Settings app draws them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsTab(vm: ProjectsViewModel, s: SettingsValues, versionName: String, scrollState: ScrollState) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val modes = listOf("SYSTEM", "LIGHT", "DARK", "AMOLED")
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(UiR.string.nav_settings)) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface, scrolledContainerColor = MaterialTheme.colorScheme.surface),
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()).verticalScroll(scrollState).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GroupTitle(UiR.string.settings_appearance)
            Group(
                {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(UiR.string.setting_theme), style = MaterialTheme.typography.bodyLarge)
                        ConnectedToggleGroup(
                            listOf(stringResource(UiR.string.theme_system), stringResource(UiR.string.theme_light), stringResource(UiR.string.theme_dark), stringResource(UiR.string.theme_amoled)),
                            modes.indexOf(s.themeMode).coerceAtLeast(0), { i -> vm.settings.update { it.copy(themeMode = modes[i]) } },
                        )
                    }
                },
                { SwitchRow(stringResource(UiR.string.setting_dynamic_color), s.dynamicColor) { v -> vm.settings.update { it.copy(dynamicColor = v) } } },
            )

            GroupTitle(UiR.string.settings_editor)
            Group(
                { SwitchRow(stringResource(UiR.string.setting_pro_mode), s.proMode) { v -> vm.settings.update { it.copy(proMode = v) } } },
                { SwitchRow(stringResource(UiR.string.setting_haptics), s.haptics) { v -> vm.settings.update { it.copy(haptics = v) } } },
                {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(UiR.string.setting_performance), style = MaterialTheme.typography.bodyLarge)
                        ConnectedToggleGroup(
                            listOf(stringResource(UiR.string.perf_auto), stringResource(UiR.string.perf_low), stringResource(UiR.string.perf_normal)),
                            PerformanceMode.entries.indexOf(s.performanceMode),
                            { i -> vm.settings.update { it.copy(performanceMode = PerformanceMode.entries[i]) } },
                        )
                    }
                },
            )

            GroupTitle(UiR.string.settings_help)
            Group({
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(UiR.string.action_replay_tour), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    PillButton(stringResource(UiR.string.action_replay_tour), { vm.settings.update { it.copy(onboardingDone = false) } }, tone = PillTone.TONAL)
                }
            })

            GroupTitle(UiR.string.settings_about)
            Group({
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(UiR.string.app_name), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(UiR.string.about_version, versionName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(UiR.string.about_tagline), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(UiR.string.about_privacy), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(UiR.string.about_fonts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            })
        }
    }
}

@Composable
private fun GroupTitle(res: Int) {
    Text(stringResource(res), Modifier.padding(start = 12.dp, top = 12.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Group(vararg rows: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row ->
            val big = 28.dp
            val small = 6.dp
            val shape = RoundedCornerShape(
                topStart = if (i == 0) big else small, topEnd = if (i == 0) big else small,
                bottomStart = if (i == rows.lastIndex) big else small, bottomEnd = if (i == rows.lastIndex) big else small,
            )
            Surface(Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) { row() }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onChange, thumbContent = if (checked) { { Icon(Icons.Rounded.Check, null, Modifier.padding(2.dp)) } } else null)
    }
}
