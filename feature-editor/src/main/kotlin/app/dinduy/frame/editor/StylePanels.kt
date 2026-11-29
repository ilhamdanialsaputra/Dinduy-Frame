package app.dinduy.frame.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.BundledFonts
import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.ColorSpace
import app.dinduy.frame.model.FillSpec
import app.dinduy.frame.model.FloatSpace
import app.dinduy.frame.model.FontRef
import app.dinduy.frame.model.GradientKind
import app.dinduy.frame.model.GradientSpace
import app.dinduy.frame.model.GradientStop
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.model.ShapeSpec
import app.dinduy.frame.model.ShadowSpec
import app.dinduy.frame.model.StrokeCapStyle
import app.dinduy.frame.model.StrokeJoinStyle
import app.dinduy.frame.model.StrokeSpec
import app.dinduy.frame.model.TextAlignment
import app.dinduy.frame.model.TextBackgroundSpec
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.Vec2Space
import app.dinduy.frame.model.constant
import app.dinduy.frame.engine.SettingsValues
import app.dinduy.frame.ui.ColorDot
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun local(vm: EditorViewModel, l: Layer, pos: TimeUs) = (pos - vm.absoluteStartOf(l)).coerceIn(0L, l.durationUs)

private fun editShape(vm: EditorViewModel, key: String, f: (ShapeSpec) -> ShapeSpec) = vm.editLayers(key) { l, _ ->
    val c = l.content as? LayerContent.Shape ?: return@editLayers l
    l.copy(content = LayerContent.Shape(f(c.spec)))
}

/** Fill editor (none / solid / gradient) shared by shapes and text. */
@Composable
fun FillSection(vm: EditorViewModel, ui: EditorUiState, layer: Layer, target: ColorTarget, pos: TimeUs, title: String) {
    val lt = local(vm, layer, pos)
    val fill = FillAccess.fillOf(layer, target)
    val kind = when (fill) {
        null, FillSpec.None -> "none"
        is FillSpec.Solid -> "solid"
        is FillSpec.Gradient -> when (fill.gradient.valueAt(lt, GradientSpace).kind) { GradientKind.LINEAR -> "linear"; GradientKind.RADIAL -> "radial"; GradientKind.SWEEP -> "sweep" }
    }
    SectionTitle(title)
    ChipRow(listOf("none", "solid", "linear", "radial", "sweep"), { it == kind }, {
        stringResource(when (it) { "none" -> UiR.string.fill_none; "solid" -> UiR.string.fill_solid; "linear" -> UiR.string.fill_linear; "radial" -> UiR.string.fill_radial; else -> UiR.string.fill_sweep })
    }, { vm.setFillKind(target, it) })
    when (fill) {
        is FillSpec.Solid -> Row(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
            val c = fill.color.valueAt(lt, ColorSpace)
            ColorDot(Color(c.argb), false, { vm.selectGradientStop(-1); vm.openColorPicker(target) }, stringResource(UiR.string.cd_pick_color), size = 48.dp)
        }
        is FillSpec.Gradient -> {
            val g = fill.gradient.valueAt(lt, GradientSpace)
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                g.stops.forEachIndexed { i, st -> ColorDot(Color(st.color.argb), false, { vm.selectGradientStop(i); vm.openColorPicker(target) }, stringResource(UiR.string.cd_pick_color), size = 44.dp) }
                if (g.stops.size < 6) ExpressiveIconButton(Icons.Rounded.Add, stringResource(UiR.string.action_add_stop), {
                    vm.editGradient { x -> val mid = x.colorAt(0.5f); x.copy(stops = (x.stops + GradientStop(0.5f, mid)).sortedBy { it.position }) }
                })
                if (g.stops.size > 2) ExpressiveIconButton(Icons.Rounded.Delete, stringResource(UiR.string.action_remove_stop), { vm.editGradient { x -> x.copy(stops = x.stops.dropLast(1)) } })
            }
            if (g.kind == GradientKind.LINEAR) EditSlider(vm, "gradient_angle", stringResource(UiR.string.prop_angle), "${g.angleDeg.roundToInt()}°", g.angleDeg, -180f..180f, { v -> vm.editGradient { x -> x.copy(angleDeg = v) } }, listOf(-90f, 0f, 90f))
            if (g.kind != GradientKind.LINEAR) EditSlider(vm, "gradient_radius", stringResource(UiR.string.prop_radius), "${(g.radius * 100).roundToInt()}%", g.radius * 100f, 5f..150f, { v -> vm.editGradient { x -> x.copy(radius = v / 100f) } })
        }
        else -> Unit
    }
}

@Composable
fun StylePanel(vm: EditorViewModel, ui: EditorUiState, layer: Layer, pos: TimeUs) {
    val lt = local(vm, layer, pos)
    PanelBody {
        when (val c = layer.content) {
            is LayerContent.Shape -> {
                val spec = c.spec
                ChipRow(ShapeKind.entries, { it == spec.shape }, { stringResource(shapeLabel(it)) }, { k -> editShape(vm, "shape_kind") { s -> s.copy(shape = k) } })
                if (!ShapePathsOpen(spec.shape)) FillSection(vm, ui, layer, ColorTarget.FILL, pos, stringResource(UiR.string.section_fill))
                StrokeSection(vm, ui, layer, spec.stroke, ColorTarget.STROKE, pos, isLine = ShapePathsOpen(spec.shape))
                if (spec.shape == ShapeKind.ROUNDED_RECTANGLE) {
                    val r = spec.cornerRadius.valueAt(lt, FloatSpace)
                    EditSlider(vm, "corner", stringResource(UiR.string.prop_corner_radius), "${r.roundToInt()}px", r, 0f..400f, { v -> editShape(vm, "corner") { s -> s.copy(cornerRadius = s.cornerRadius.editedAt(lt, v, vm.forceKey)) } })
                }
                if (spec.shape == ShapeKind.STAR || spec.shape == ShapeKind.POLYGON) {
                    EditSlider(vm, "points", stringResource(UiR.string.prop_points), "${spec.points}", spec.points.toFloat(), 3f..16f, { v -> editShape(vm, "points") { s -> s.copy(points = v.roundToInt().coerceIn(3, 16)) } })
                }
                if (spec.shape == ShapeKind.STAR) {
                    val ir = spec.innerRatio.valueAt(lt, FloatSpace)
                    EditSlider(vm, "inner", stringResource(UiR.string.prop_inner_ratio), "${(ir * 100).roundToInt()}%", ir * 100f, 5f..95f, { v -> editShape(vm, "inner") { s -> s.copy(innerRatio = s.innerRatio.editedAt(lt, v / 100f, vm.forceKey)) } })
                }
            }
            is LayerContent.Text -> TextStyleSections(vm, ui, layer, c, pos)
            else -> Unit
        }
    }
}

private fun ShapePathsOpen(k: ShapeKind) = k == ShapeKind.LINE || k == ShapeKind.ARROW

@Composable
private fun StrokeSection(vm: EditorViewModel, ui: EditorUiState, layer: Layer, stroke: StrokeSpec?, target: ColorTarget, pos: TimeUs, isLine: Boolean) {
    val lt = local(vm, layer, pos)
    SectionTitle(stringResource(UiR.string.section_stroke))
    if (!isLine) SwitchRow(stringResource(UiR.string.prop_outline), stroke != null, { on ->
        editShape(vm, "stroke") { s -> s.copy(stroke = if (on) (s.stroke ?: StrokeSpec()) else null) }
    })
    if (stroke != null) {
        val w = stroke.width.valueAt(lt, FloatSpace)
        FillSection(vm, ui, layer, target, pos, stringResource(UiR.string.section_stroke_color))
        EditSlider(vm, "stroke_width", stringResource(UiR.string.prop_stroke_width), "${w.roundToInt()}px", w, 0f..80f, { v -> editShape(vm, "stroke_width") { s -> s.copy(stroke = s.stroke?.copy(width = s.stroke!!.width.editedAt(lt, v, vm.forceKey))) } })
        ChipRow(StrokeCapStyle.entries, { it == stroke.cap }, { stringResource(when (it) { StrokeCapStyle.BUTT -> UiR.string.cap_butt; StrokeCapStyle.ROUND -> UiR.string.cap_round; StrokeCapStyle.SQUARE -> UiR.string.cap_square }) }, { c -> editShape(vm, "stroke_cap") { s -> s.copy(stroke = s.stroke?.copy(cap = c)) } })
        ChipRow(StrokeJoinStyle.entries, { it == stroke.join }, { stringResource(when (it) { StrokeJoinStyle.MITER -> UiR.string.join_miter; StrokeJoinStyle.ROUND -> UiR.string.join_round; StrokeJoinStyle.BEVEL -> UiR.string.join_bevel }) }, { j -> editShape(vm, "stroke_join") { s -> s.copy(stroke = s.stroke?.copy(join = j)) } })
        EditSlider(vm, "dash", stringResource(UiR.string.prop_dash), "${stroke.dashLength.roundToInt()}px", stroke.dashLength, 0f..120f, { v -> editShape(vm, "dash") { s -> s.copy(stroke = s.stroke?.copy(dashLength = v, dashGap = if (v > 0f) maxOf(v / 2f, 4f) else 0f)) } })
    }
}

@Composable
private fun TextStyleSections(vm: EditorViewModel, ui: EditorUiState, layer: Layer, c: LayerContent.Text, pos: TimeUs) {
    val spec = c.spec
    val lt = local(vm, layer, pos)
    FillSection(vm, ui, layer, ColorTarget.TEXT_FILL, pos, stringResource(UiR.string.section_fill))
    SectionTitle(stringResource(UiR.string.prop_outline))
    SwitchRow(stringResource(UiR.string.prop_outline), spec.outline != null, { on -> vm.editText("outline") { s -> s.copy(outline = if (on) (s.outline ?: StrokeSpec(width = constant(6f))) else null) } })
    spec.outline?.let { o ->
        FillSection(vm, ui, layer, ColorTarget.TEXT_OUTLINE, pos, stringResource(UiR.string.section_stroke_color))
        val w = o.width.valueAt(lt, FloatSpace)
        EditSlider(vm, "outline_width", stringResource(UiR.string.prop_stroke_width), "${w.roundToInt()}px", w, 0f..40f, { v -> vm.editText("outline_width") { s -> s.copy(outline = s.outline?.copy(width = s.outline!!.width.editedAt(lt, v, vm.forceKey))) } })
    }
    SectionTitle(stringResource(UiR.string.prop_shadow))
    SwitchRow(stringResource(UiR.string.prop_shadow), spec.shadow != null, { on -> vm.editText("shadow") { s -> s.copy(shadow = if (on) (s.shadow ?: ShadowSpec()) else null) } })
    spec.shadow?.let { sh ->
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ColorDot(Color(sh.color.valueAt(lt, ColorSpace).argb), false, { vm.openColorPicker(ColorTarget.TEXT_SHADOW) }, stringResource(UiR.string.cd_pick_color))
        }
        val blur = sh.blur.valueAt(lt, FloatSpace)
        val off = sh.offset.valueAt(lt, Vec2Space)
        EditSlider(vm, "shadow_blur", stringResource(UiR.string.prop_blur), "${blur.roundToInt()}px", blur, 0f..60f, { v -> vm.editText("shadow_blur") { s -> s.copy(shadow = s.shadow?.copy(blur = s.shadow!!.blur.editedAt(lt, v, vm.forceKey))) } })
        EditSlider(vm, "shadow_offset", stringResource(UiR.string.prop_offset), "${off.y.roundToInt()}px", off.y, -60f..60f, { v -> vm.editText("shadow_offset") { s -> s.copy(shadow = s.shadow?.copy(offset = s.shadow!!.offset.editedAt(lt, Vec2(v * 0.5f, v), vm.forceKey))) } })
    }
    SectionTitle(stringResource(UiR.string.prop_text_background))
    SwitchRow(stringResource(UiR.string.prop_text_background), spec.background != null, { on -> vm.editText("text_bg") { s -> s.copy(background = if (on) (s.background ?: TextBackgroundSpec()) else null) } })
    spec.background?.let { bg ->
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) { ColorDot(Color(bg.color.valueAt(lt, ColorSpace).argb), false, { vm.openColorPicker(ColorTarget.TEXT_BACKGROUND) }, stringResource(UiR.string.cd_pick_color)) }
        EditSlider(vm, "bg_padding", stringResource(UiR.string.prop_padding), "${bg.padding.roundToInt()}px", bg.padding, 0f..80f, { v -> vm.editText("bg_padding") { s -> s.copy(background = s.background?.copy(padding = v)) } })
        EditSlider(vm, "bg_radius", stringResource(UiR.string.prop_corner_radius), "${bg.cornerRadius.roundToInt()}px", bg.cornerRadius, 0f..80f, { v -> vm.editText("bg_radius") { s -> s.copy(background = s.background?.copy(cornerRadius = v)) } })
    }
}

@Composable
fun TextPanel(vm: EditorViewModel, ui: EditorUiState, layer: Layer, pos: TimeUs, settings: SettingsValues) {
    val c = layer.content as? LayerContent.Text ?: return
    val spec = c.spec
    val lt = local(vm, layer, pos)
    var text by remember(layer.id) { mutableStateOf(spec.text) }
    var editing by remember { mutableStateOf(false) }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFont(uri) }
    LaunchedEffect(text) { delay(900); if (editing) { vm.endEdit(); editing = false } }
    DisposableEffect(layer.id) { onDispose { if (editing) vm.endEdit() } }
    PanelBody {
        OutlinedTextField(
            text, { v ->
                text = v
                if (!editing) { vm.beginEdit("edit_text"); editing = true }
                vm.editText("edit_text") { s -> s.copy(text = v) }
            },
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), label = { androidx.compose.material3.Text(stringResource(UiR.string.prop_text)) },
        )
        SectionTitle(stringResource(UiR.string.prop_font))
        val fonts: List<FontRef> = BundledFonts.all.map { FontRef.Bundled(it.id) } + BundledFonts.systemFamilies.map { FontRef.System(it) }
        ChipRow(fonts, { it == spec.font }, { f ->
            when (f) { is FontRef.Bundled -> BundledFonts.all.first { it.id == f.id }.displayName; is FontRef.System -> f.family.replace('-', ' '); is FontRef.File -> f.displayName }
        }, { f -> vm.editText("font") { s -> s.copy(font = f) } })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (spec.font is FontRef.File) ToggleChip((spec.font as FontRef.File).displayName, true, {})
            ToggleChip(stringResource(UiR.string.action_font_from_device), false, { fontPicker.launch(arrayOf("font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream")) }, icon = Icons.Rounded.Folder)
        }
        val size = spec.fontSize.valueAt(lt, FloatSpace)
        EditSlider(vm, "font_size", stringResource(UiR.string.prop_font_size), "${size.roundToInt()}px", size, 12f..400f, { v -> vm.editText("font_size") { s -> s.copy(fontSize = s.fontSize.editedAt(lt, v, vm.forceKey)) } })
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleChip(stringResource(UiR.string.action_bold), spec.bold, { vm.editText("bold") { s -> s.copy(bold = !s.bold) } })
            ToggleChip(stringResource(UiR.string.action_italic), spec.italic, { vm.editText("italic") { s -> s.copy(italic = !s.italic) } })
        }
        ConnectedToggleGroup(
            listOf(stringResource(UiR.string.align_start), stringResource(UiR.string.align_center), stringResource(UiR.string.align_end), stringResource(UiR.string.align_justify)),
            TextAlignment.entries.indexOf(spec.alignment), { i -> vm.editText("align") { s -> s.copy(alignment = TextAlignment.entries[i]) } }, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        val ls = spec.letterSpacing.valueAt(lt, FloatSpace)
        EditSlider(vm, "letter_spacing", stringResource(UiR.string.prop_letter_spacing), "%.2f".format(ls), ls, -0.2f..1f, { v -> vm.editText("letter_spacing") { s -> s.copy(letterSpacing = s.letterSpacing.editedAt(lt, v, vm.forceKey)) } }, listOf(0f))
        val lh = spec.lineHeight.valueAt(lt, FloatSpace)
        EditSlider(vm, "line_height", stringResource(UiR.string.prop_line_height), "%.2f".format(lh), lh, 0.6f..2.5f, { v -> vm.editText("line_height") { s -> s.copy(lineHeight = s.lineHeight.editedAt(lt, v, vm.forceKey)) } }, listOf(1f))
        EqualRow { app.dinduy.frame.ui.PillButton(stringResource(UiR.string.tool_style), { vm.openPanel(Panel.STYLE) }, Modifier.weight(1f), tone = app.dinduy.frame.ui.PillTone.TONAL) }
    }
}
