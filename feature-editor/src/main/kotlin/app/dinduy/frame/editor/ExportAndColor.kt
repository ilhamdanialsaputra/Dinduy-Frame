package app.dinduy.frame.editor

import android.graphics.Color as AColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.ExportFormat
import app.dinduy.frame.engine.ExportSettings
import app.dinduy.frame.engine.VideoCodec
import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.ColorSpace
import app.dinduy.frame.model.FillSpec
import app.dinduy.frame.model.GradientSpace
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.ui.ColorDot
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.ExpressiveSlider
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.SectionTitle
import app.dinduy.frame.ui.WavyProgress
import app.dinduy.frame.ui.R as UiR
import kotlin.math.roundToInt

// ------------------------------------------------------------------------------------------------ export

@Composable
fun ExportPanel(vm: EditorViewModel, ui: EditorUiState, project: Project) {
    var format by remember { mutableStateOf(ExportFormat.MP4) }
    val appSettings by vm.settings.values.collectAsState()
    var side by remember(appSettings.exportShortSide) { mutableStateOf(appSettings.exportShortSide) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pending by remember { mutableStateOf<ExportSettings?>(null) }
    // Android 9 and older still need the storage permission to write into the public gallery folders.
    val storagePermission = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        val p = pending
        pending = null
        if (granted && p != null) vm.startExport(p)
    }
    fun start(st: ExportSettings) {
        val needs = android.os.Build.VERSION.SDK_INT < 29 && (st.format != ExportFormat.PNG_SEQUENCE || true) &&
            androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
        if (needs) { pending = st; storagePermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) } else vm.startExport(st)
    }
    var fps by remember { mutableStateOf(project.canvas.fps.coerceIn(24, 60)) }
    var codec by remember { mutableStateOf(VideoCodec.H264) }
    var autoBitrate by remember { mutableStateOf(true) }
    var mbps by remember { mutableFloatStateOf(12f) }
    val e = ui.export
    PanelBody {
        if (e.running) {
            val p = e.progress
            SectionTitle(stringResource(UiR.string.export_running))
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WavyProgress(p?.fraction ?: 0f)
                Text(
                    if (p?.etaMs != null) stringResource(UiR.string.export_eta, (p.etaMs!! / 1000L).coerceAtLeast(1L).toString()) else stringResource(UiR.string.export_working),
                    style = MaterialTheme.typography.bodyMedium,
                )
                PillButton(stringResource(UiR.string.action_cancel), vm::cancelExport, tone = PillTone.OUTLINED)
            }
            return@PanelBody
        }
        SectionTitle(stringResource(UiR.string.section_format))
        ChipRow(ExportFormat.entries, { it == format }, { stringResource(when (it) { ExportFormat.MP4 -> UiR.string.fmt_mp4; ExportFormat.GIF -> UiR.string.fmt_gif; ExportFormat.PNG_FRAME -> UiR.string.fmt_png_frame; ExportFormat.PNG_SEQUENCE -> UiR.string.fmt_png_sequence; ExportFormat.AUDIO -> UiR.string.fmt_audio }) }, { format = it })
        if (format == ExportFormat.MP4 || format == ExportFormat.PNG_FRAME || format == ExportFormat.PNG_SEQUENCE) {
            SectionTitle(stringResource(UiR.string.section_resolution))
            ChipRow(listOf(720, 1080, 1440, 2160, 0), { it == side }, { qualityLabel(it) }, { side = it; vm.setExportShortSide(it) })
        }
        if (format == ExportFormat.MP4 || format == ExportFormat.PNG_SEQUENCE) {
            SectionTitle(stringResource(UiR.string.prop_fps))
            ChipRow(listOf(24, 25, 30, 50, 60), { it == fps }, { "$it" }, { fps = it })
        }
        if (format == ExportFormat.MP4) {
            SectionTitle(stringResource(UiR.string.section_codec))
            ChipRow(VideoCodec.entries, { it == codec }, { stringResource(if (it == VideoCodec.H264) UiR.string.codec_h264 else UiR.string.codec_hevc) }, { codec = it })
            SwitchRow(stringResource(UiR.string.bitrate_auto), autoBitrate, { autoBitrate = it })
            if (!autoBitrate) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text("${mbps.roundToInt()} Mbps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    ExpressiveSlider(mbps, { mbps = it }, valueRange = 1f..80f)
                }
            }
        }
        val settings = ExportSettings(format = format, codec = codec, outputShortSide = side, fps = fps, bitrate = if (autoBitrate) 0 else (mbps * 1_000_000).toInt(), frameTimeUs = vm.positionUs())
        val (w, h) = settings.outputSize(project.canvas)
        if (format == ExportFormat.MP4) {
            val mb = settings.estimatedBytes(project.canvas, project.durationUs) / 1_000_000L
            Text(stringResource(UiR.string.export_estimate, w, h, mb.coerceAtLeast(1L)), Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        EqualRow { PillButton(stringResource(UiR.string.action_export), { start(settings) }, Modifier.weight(1f), Icons.Rounded.Download, PillTone.FILLED) }
    }
}

/** "720p", "1080p", "2K", "4K" by the short side of the picture; 0 keeps the canvas size. */
@Composable
fun qualityLabel(shortSide: Int): String = when (shortSide) {
    720 -> "720p"; 1080 -> "1080p"; 1440 -> "2K"; 2160 -> "4K"
    else -> stringResource(UiR.string.export_original)
}

// ------------------------------------------------------------------------------------------------ color picker

private val DefaultPalette = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFF44336, 0xFFFF9800, 0xFFFFEB3B, 0xFF4CAF50, 0xFF00BCD4, 0xFF2196F3, 0xFF673AB7, 0xFFE91E63, 0xFF795548, 0xFF9E9E9E,
).map { ArgbColor(it.toInt()) }

@Composable
fun ColorPickerPanel(vm: EditorViewModel, ui: EditorUiState, project: Project, layer: Layer?, pos: TimeUs) {
    val target = ui.colorTarget
    val lt = layer?.let { (pos - vm.absoluteStartOf(it)).coerceIn(0L, it.durationUs) } ?: 0L
    val current: ArgbColor = when (target) {
        ColorTarget.BACKGROUND -> project.canvas.background
        ColorTarget.TEXT_SHADOW -> ((layer?.content as? LayerContent.Text)?.spec?.shadow?.color?.valueAt(lt, ColorSpace)) ?: ArgbColor.BLACK
        ColorTarget.TEXT_BACKGROUND -> ((layer?.content as? LayerContent.Text)?.spec?.background?.color?.valueAt(lt, ColorSpace)) ?: ArgbColor.BLACK
        else -> {
            val fill = layer?.let { FillAccess.fillOf(it, target) }
            when (fill) {
                is FillSpec.Gradient -> fill.gradient.valueAt(lt, GradientSpace).stops.getOrNull(ui.gradientStop)?.color ?: fill.gradient.valueAt(lt, GradientSpace).stops.first().color
                else -> FillAccess.colorOf(fill, lt) ?: ArgbColor.WHITE
            }
        }
    }
    val hsvInit = FloatArray(3).also { AColor.colorToHSV(current.argb, it) }
    var hue by remember(target, ui.selection, ui.gradientStop) { mutableFloatStateOf(hsvInit[0]) }
    var sat by remember(target, ui.selection, ui.gradientStop) { mutableFloatStateOf(hsvInit[1]) }
    var value by remember(target, ui.selection, ui.gradientStop) { mutableFloatStateOf(hsvInit[2]) }
    var alpha by remember(target, ui.selection, ui.gradientStop) { mutableFloatStateOf(current.alpha / 255f) }
    var hex by remember(target, ui.selection, ui.gradientStop) { mutableStateOf("") }
    fun push() {
        val c = AColor.HSVToColor((alpha * 255).roundToInt(), floatArrayOf(hue, sat, value))
        vm.applyColor(target, ArgbColor(c))
    }
    PanelBody {
        // Saturation / value square
        Canvas(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(20.dp))
                .pointerInput(target) {
                    var began = false
                    androidx.compose.foundation.gestures.detectDragGestures(
                        onDragStart = { o -> vm.beginEdit("color"); began = true; sat = (o.x / size.width).coerceIn(0f, 1f); value = 1f - (o.y / size.height).coerceIn(0f, 1f); push() },
                        onDragEnd = { if (began) vm.endEdit(); began = false },
                        onDragCancel = { if (began) vm.endEdit(); began = false },
                        onDrag = { c, _ -> c.consume(); sat = (c.position.x / size.width).coerceIn(0f, 1f); value = 1f - (c.position.y / size.height).coerceIn(0f, 1f); push() },
                    )
                },
        ) {
            val pure = Color(AColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val p = Offset(sat * size.width, (1f - value) * size.height)
            drawCircle(Color.White, 12.dp.toPx(), p, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black.copy(alpha = 0.4f), 13.dp.toPx(), p, style = Stroke(1.dp.toPx()))
        }
        // Hue bar
        Canvas(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth().height(32.dp).clip(RoundedCornerShape(16.dp))
                .pointerInput(target) {
                    var began = false
                    androidx.compose.foundation.gestures.detectDragGestures(
                        onDragStart = { o -> vm.beginEdit("color"); began = true; hue = (o.x / size.width).coerceIn(0f, 1f) * 360f; push() },
                        onDragEnd = { if (began) vm.endEdit(); began = false },
                        onDragCancel = { if (began) vm.endEdit(); began = false },
                        onDrag = { c, _ -> c.consume(); hue = (c.position.x / size.width).coerceIn(0f, 1f) * 360f; push() },
                    )
                },
        ) {
            drawRect(Brush.horizontalGradient((0..6).map { Color(AColor.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
            drawCircle(Color.White, size.height / 2f - 2f, Offset(hue / 360f * size.width, size.height / 2f), style = Stroke(4.dp.toPx()))
        }
        EditSlider(vm, "color_alpha", stringResource(UiR.string.prop_alpha), "${(alpha * 100).roundToInt()}%", alpha * 100f, 0f..100f, { v -> alpha = v / 100f; push() })
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                hex, { hex = it.take(9) }, Modifier.weight(1f), singleLine = true, label = { Text(stringResource(UiR.string.prop_hex)) },
                placeholder = { Text("#RRGGBB") },
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                    runCatching { AColor.parseColor(if (hex.startsWith("#")) hex else "#$hex") }.getOrNull()?.let { c ->
                        val tmp = FloatArray(3); AColor.colorToHSV(c, tmp); hue = tmp[0]; sat = tmp[1]; value = tmp[2]; alpha = AColor.alpha(c) / 255f
                        vm.applyColor(target, ArgbColor(c))
                    }
                }),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            )
            ExpressiveIconButton(Icons.Rounded.Colorize, stringResource(UiR.string.cd_eyedropper), { vm.setEyedropper(!ui.eyedropper) }, selected = ui.eyedropper)
            ExpressiveIconButton(Icons.Rounded.Add, stringResource(UiR.string.cd_save_swatch), { vm.addSwatch(ArgbColor(AColor.HSVToColor((alpha * 255).roundToInt(), floatArrayOf(hue, sat, value)))) })
        }
        if (ui.eyedropper) Text(stringResource(UiR.string.hint_eyedropper), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        if (project.swatches.isNotEmpty()) {
            SectionTitle(stringResource(UiR.string.section_swatches))
            SwatchRow(project.swatches) { c -> applyPicked(vm, target, c, { hue = it[0]; sat = it[1]; value = it[2]; alpha = it[3] }) }
        }
        SectionTitle(stringResource(UiR.string.section_palette))
        SwatchRow(DefaultPalette) { c -> applyPicked(vm, target, c, { hue = it[0]; sat = it[1]; value = it[2]; alpha = it[3] }) }
    }
}

private fun applyPicked(vm: EditorViewModel, target: ColorTarget, c: ArgbColor, set: (FloatArray) -> Unit) {
    val tmp = FloatArray(3)
    AColor.colorToHSV(c.argb, tmp)
    set(floatArrayOf(tmp[0], tmp[1], tmp[2], c.alpha / 255f))
    vm.applyColor(target, c)
}

@Composable
private fun SwatchRow(colors: List<ArgbColor>, onPick: (ArgbColor) -> Unit) {
    for (row in colors.chunked(6)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (c in row) ColorDot(Color(c.argb), false, { onPick(c) }, stringResource(UiR.string.cd_pick_color))
        }
    }
}
