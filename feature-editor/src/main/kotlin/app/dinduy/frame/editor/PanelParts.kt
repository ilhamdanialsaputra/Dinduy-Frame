package app.dinduy.frame.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.dinduy.frame.model.LayerProperties.KeyStatus
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.KeyframeYellow
import app.dinduy.frame.ui.rememberHaptics
import app.dinduy.frame.ui.R as UiR
import app.dinduy.frame.ui.ExpressiveSlider
import app.dinduy.frame.ui.ScrubField
import app.dinduy.frame.ui.ToggleChip

/** Scrollable panel body. */
@Composable
fun PanelBody(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 20.dp), content = content)
}

/**
 * The "+" of a Motion point, drawn as a diamond like CapCut: outline = no animation yet, yellow outline = animated but
 * no point here, filled yellow = there is a point at the playhead. Tapping adds or removes the point; nothing else does.
 */
@Composable
fun KeyDiamond(status: KeyStatus, onClick: () -> Unit, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 48.dp) {
    val haptics = rememberHaptics()
    val cs = MaterialTheme.colorScheme
    val desc = stringResource(if (status == KeyStatus.HERE) UiR.string.cd_remove_point else UiR.string.cd_add_point)
    val line = if (status == KeyStatus.NONE) cs.onSurfaceVariant else KeyframeYellow
    Box(
        modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(role = Role.Button, onClickLabel = desc) { haptics.perform(HapticKind.CONFIRM); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.width * 0.42f
            val d = Path().apply { moveTo(c.x, c.y - r); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r); lineTo(c.x - r, c.y); close() }
            if (status == KeyStatus.HERE) drawPath(d, KeyframeYellow) else drawPath(d, line, style = Stroke(2.dp.toPx()))
            if (status == KeyStatus.NONE) {
                val k = r * 0.45f
                drawLine(line, Offset(c.x - k, c.y), Offset(c.x + k, c.y), 2.dp.toPx())
                drawLine(line, Offset(c.x, c.y - k), Offset(c.x, c.y + k), 2.dp.toPx())
            } else if (status == KeyStatus.HERE) {
                val k = r * 0.4f
                drawLine(Color(0xFF3B2F00), Offset(c.x - k, c.y), Offset(c.x + k, c.y), 2.dp.toPx())
                drawLine(Color(0xFF3B2F00), Offset(c.x, c.y - k), Offset(c.x, c.y + k), 2.dp.toPx())
            }
        }
    }
}

/**
 * A labeled slider whose drag becomes ONE undo step. [key] is the undo label key.
 * Give [keyStatus] and [onKey] to show the Motion point diamond for this property next to its name.
 */
@Composable
fun EditSlider(
    vm: EditorViewModel, key: String, label: String, valueText: String, value: Float,
    range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, detents: List<Float> = emptyList(),
    keyStatus: KeyStatus? = null, onKey: (() -> Unit)? = null,
) {
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            if (keyStatus != null && onKey != null) KeyDiamond(keyStatus, onKey, Modifier.padding(start = 4.dp))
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
