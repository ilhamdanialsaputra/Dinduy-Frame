package app.dinduy.frame.editor

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.model.EffectKind
import app.dinduy.frame.model.FloatSpace
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.TransitionKind
import app.dinduy.frame.model.TransitionSpec
import app.dinduy.frame.model.EffectInstance
import app.dinduy.frame.model.constant
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.R as UiR
import kotlin.math.roundToInt

/** Filter preset ala CapCut: satu ketukan, intensitas lewat slider. Satu layer hanya punya satu filter preset. */
@Composable
internal fun FiltersPanel(vm: EditorViewModel, layer: Layer) {
    val active = layer.effects.firstOrNull { it.kind.isFilter }
    PanelBody {
        SectionTitle(stringResource(UiR.string.panel_filters))
        EqualRow {
            ToggleChip(
                stringResource(UiR.string.filter_none), active == null,
                { vm.editLayers("filter") { l, _ -> l.copy(effects = l.effects.filter { !it.kind.isFilter }) } },
                Modifier.weight(1f),
            )
        }
        val filters = EffectKind.entries.filter { it.isFilter }
        for (row in filters.chunked(3)) {
            EqualRow {
                for (k in row) {
                    ToggleChip(
                        stringResource(effectLabel(k)), active?.kind == k,
                        {
                            vm.editLayers("filter") { l, _ ->
                                l.copy(effects = l.effects.filter { !it.kind.isFilter } + EffectInstance(k, constant(1f)))
                            }
                        },
                        Modifier.weight(1f),
                    )
                }
            }
        }
        if (active != null) {
            val v = active.amount.valueAt(0L, FloatSpace)
            EditSlider(
                vm, "filter_amount", stringResource(UiR.string.filter_intensity), "${(v * 100).roundToInt()}%", v, 0f..1f,
                { nv ->
                    vm.editLayers("filter_amount") { l, _ ->
                        l.copy(effects = l.effects.map { x -> if (x.id == active.id) x.copy(amount = constant(nv)) else x })
                    }
                },
            )
        }
    }
}

/** Transisi masuk / keluar untuk layer terpilih (shader GL Transitions). */
@Composable
internal fun TransitionsPanel(vm: EditorViewModel, layer: Layer) {
    var outgoing by remember { mutableStateOf(false) }
    val current = if (outgoing) layer.transitionOut else layer.transitionIn
    fun set(spec: TransitionSpec?) {
        vm.editLayers("transition") { l, _ -> if (outgoing) l.copy(transitionOut = spec) else l.copy(transitionIn = spec) }
    }
    PanelBody {
        ConnectedToggleGroup(
            listOf(stringResource(UiR.string.tr_in), stringResource(UiR.string.tr_out)),
            if (outgoing) 1 else 0, { outgoing = it == 1 }, Modifier.padding(horizontal = 16.dp),
        )
        EqualRow { ToggleChip(stringResource(UiR.string.tr_none), current == null, { set(null) }, Modifier.weight(1f)) }
        for (row in TransitionKind.entries.chunked(3)) {
            EqualRow {
                for (k in row) {
                    ToggleChip(
                        stringResource(transitionLabel(k)), current?.kind == k,
                        { set(TransitionSpec(k, current?.durationUs ?: TransitionSpec.DEFAULT_US)) },
                        Modifier.weight(1f),
                    )
                }
            }
        }
        if (current != null) {
            val seconds = current.durationUs / 1_000_000f
            EditSlider(
                vm, "tr_duration", stringResource(UiR.string.tr_duration), "%.1f s".format(seconds), seconds, 0.1f..3f,
                { v -> set(current.copy(durationUs = (v * 1_000_000f).toLong().coerceIn(TransitionSpec.MIN_US, TransitionSpec.MAX_US))) },
            )
        }
    }
}

/** Bagian "AI offline" di panel Efek: hapus latar belakang gambar dengan ONNX Runtime. */
@Composable
internal fun AiSection(vm: EditorViewModel, layer: Layer, onImportModel: () -> Unit) {
    SectionTitle("AI")
    EqualRow {
        PillButton(
            stringResource(UiR.string.ai_cutout),
            { if (layer.content is LayerContent.Image) vm.cutoutBackground(layer.id, onImportModel) else vm.toast(UiR.string.ai_image_only) },
            Modifier.weight(1f), Icons.Rounded.AutoFixHigh, PillTone.TONAL,
        )
    }
}
