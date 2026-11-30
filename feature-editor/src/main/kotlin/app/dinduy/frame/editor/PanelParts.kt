package app.dinduy.frame.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.dinduy.frame.ui.ExpressiveSlider
import app.dinduy.frame.ui.ScrubField
import app.dinduy.frame.ui.ToggleChip

/** Scrollable panel body. */
@Composable
fun PanelBody(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp), content = content)
}

/** A labeled slider whose drag becomes ONE undo step. [key] is the undo label key. */
@Composable
fun EditSlider(
    vm: EditorViewModel, key: String, label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, detents: List<Float> = emptyList(),
) {
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        ExpressiveSlider(
            value = value, valueRange = range, detents = detents, contentDescription = label,
            onValueChange = { if (!editing) { vm.beginEdit(key); editing = true }; onChange(it) },
            onValueChangeFinished = { if (editing) { vm.endEdit(); editing = false } },
        )
    }
}

/** Scrub number whose drag becomes one undo step. */
@Composable
fun EditScrub(
    vm: EditorViewModel, key: String, label: String, value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier,
    unit: String = "", step: Float = 1f, decimals: Int = 0, range: ClosedFloatingPointRange<Float> = -100000f..100000f, snap: List<Float> = emptyList(),
) {
    ScrubField(label, value, onChange, modifier, unit, step, decimals, range, snap, onScrubStart = { vm.beginEdit(key) }, onScrubEnd = { vm.endEdit() })
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

/** Horizontally scrolling row of chips. */
@Composable
fun <T> ChipRow(items: List<T>, selected: (T) -> Boolean, label: @Composable (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (i in items) ToggleChip(label(i), selected(i), { onPick(i) })
    }
}

/** A row of equal-width children. */
@Composable
fun EqualRow(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}
