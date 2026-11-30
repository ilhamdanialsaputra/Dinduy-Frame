package app.dinduy.frame.editor

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dinduy.frame.ui.ExpressiveIconButton
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.LoadingBlob
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.ToggleChip
import app.dinduy.frame.ui.WavyProgress
import app.dinduy.frame.ui.rememberHaptics
import app.dinduy.frame.ui.R as UiR
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun SuggestionChip(kind: SuggestionKind, onApply: () -> Unit, onDismiss: () -> Unit) {
    val label = when (kind) {
        SuggestionKind.FIT_TO_CANVAS -> UiR.string.sug_fit_to_canvas
        SuggestionKind.ADD_FADE -> UiR.string.sug_add_fade
        SuggestionKind.ANIMATE_IN -> UiR.string.sug_animate_in
        SuggestionKind.ADD_MUSIC_FADE -> UiR.string.sug_music_fade
        SuggestionKind.SPLIT_AGAIN -> UiR.string.sug_split_again
    }
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.tertiaryContainer, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, Modifier.padding(start = 10.dp).size(20.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            PillButton(stringResource(label), onApply, tone = PillTone.TEXT)
            ExpressiveIconButton(Icons.Rounded.Close, stringResource(UiR.string.action_dismiss), onDismiss, size = 40.dp)
        }
    }
}

@Composable
fun ImportBanner(p: ImportProgress, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp).width(220.dp)) {
            Text(stringResource(UiR.string.msg_importing, p.index + 1, p.total), style = MaterialTheme.typography.labelLarge)
            WavyProgress(p.fraction)
        }
    }
}

@Composable
fun AudioBadge(modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LoadingBlob(size = 20.dp)
            Text(stringResource(UiR.string.msg_preparing_audio), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun RecordBanner(onStop: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.errorContainer, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(UiR.string.msg_recording_motion), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
            ExpressiveIconButton(Icons.Rounded.Stop, stringResource(UiR.string.cd_stop_recording), onStop, contentColor = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
fun VoiceBanner(level: Float, onStop: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.errorContainer, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(UiR.string.msg_recording_voice), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onErrorContainer)
            Box(Modifier.width(60.dp).size(height = 8.dp, width = 60.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.2f))) {
                Box(Modifier.size(height = 8.dp, width = (60 * level.coerceIn(0f, 1f)).dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.error))
            }
            ExpressiveIconButton(Icons.Rounded.Stop, stringResource(UiR.string.cd_stop_recording), onStop, contentColor = MaterialTheme.colorScheme.onErrorContainer)
            ExpressiveIconButton(Icons.Rounded.Close, stringResource(UiR.string.action_cancel), onCancel, contentColor = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
fun ThumbDialButton(vm: EditorViewModel, ui: EditorUiState) {
    ExpressiveIconButton(
        Icons.Rounded.Adjust, stringResource(UiR.string.cd_thumb_dial), { vm.openDial(!ui.dial.open) },
        selected = ui.dial.open, size = 56.dp, containerColor = if (ui.dial.open) null else MaterialTheme.colorScheme.secondaryContainer,
    )
}

private fun channelLabel(c: DialChannel) = when (c) {
    DialChannel.TIME -> UiR.string.dial_time
    DialChannel.OPACITY -> UiR.string.dial_opacity
    DialChannel.ROTATION -> UiR.string.dial_rotation
    DialChannel.SCALE -> UiR.string.dial_scale
    DialChannel.X -> UiR.string.dial_x
    DialChannel.Y -> UiR.string.dial_y
}

/**
 * Thumb Dial: a radial control in the corner where the thumb rests. Pick what to change on the outer chips,
 * then turn the ring with one finger: every notch is one step, with a haptic detent.
 */
@Composable
fun ThumbDial(vm: EditorViewModel, ui: EditorUiState, leftHanded: Boolean) {
    val haptics = rememberHaptics()
    val cs = MaterialTheme.colorScheme
    val channels = DialChannel.entries
    val radius = 118.dp
    val ring = 46.dp
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val ringPx = with(LocalDensity.current) { ring.toPx() }
    var steps by remember { mutableFloatStateOf(0f) }
    var lastNotch by remember { mutableFloatStateOf(0f) }
    val notchDeg = 6f
    Box(Modifier.fillMaxWidth().navigationBarsPadding(), contentAlignment = if (leftHanded) Alignment.BottomStart else Alignment.BottomEnd) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 130.dp).size(radius * 2)) {
            Canvas(
                Modifier.size(radius * 2).pointerInput(ui.dial.channel) {
                    var total = 0f
                    var prev = 0f
                    var active = false
                    detectDragGestures(
                        onDragStart = { o ->
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val d = hypot(o.x - c.x, o.y - c.y)
                            active = d in (radiusPx - ringPx)..radiusPx
                            if (active) { total = 0f; steps = 0f; lastNotch = 0f; prev = atan2(o.y - c.y, o.x - c.x); vm.dialBegin(); haptics.perform(HapticKind.START) }
                        },
                        onDragEnd = { if (active) vm.dialEnd(); active = false },
                        onDragCancel = { if (active) vm.dialEnd(); active = false },
                        onDrag = { change, _ ->
                            if (!active) return@detectDragGestures
                            change.consume()
                            val c = Offset(size.width / 2f, size.height / 2f)
                            val a = atan2(change.position.y - c.y, change.position.x - c.x)
                            var d = a - prev
                            if (d > PI) d -= (2 * PI).toFloat()
                            if (d < -PI) d += (2 * PI).toFloat()
                            prev = a
                            total += Math.toDegrees(d.toDouble()).toFloat()
                            steps = total / notchDeg
                            val notch = Math.floor(steps.toDouble()).toFloat()
                            if (notch != lastNotch) { haptics.perform(HapticKind.DETENT); lastNotch = notch }
                            vm.dialApply(ui.dial.channel, steps)
                        },
                    )
                },
            ) {
                drawCircle(cs.surfaceContainerHigh.copy(alpha = 0.96f), radiusPx, center)
                drawCircle(cs.primaryContainer.copy(alpha = 0.55f), radiusPx - ringPx / 2f, center, style = Stroke(ringPx))
                for (i in 0 until 60) {
                    val ang = Math.toRadians(i * 6.0 + steps * notchDeg)
                    val r1 = radiusPx - 6f
                    val r2 = radiusPx - if (i % 5 == 0) 20f else 13f
                    drawLine(cs.onPrimaryContainer.copy(alpha = if (i % 5 == 0) 0.9f else 0.45f), Offset(center.x + (r1 * cos(ang)).toFloat(), center.y + (r1 * sin(ang)).toFloat()), Offset(center.x + (r2 * cos(ang)).toFloat(), center.y + (r2 * sin(ang)).toFloat()), 2.5f)
                }
            }
            // Channel chips in the middle (two rows of three).
            Column(Modifier.align(Alignment.Center), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                for (row in channels.chunked(3)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in row) ToggleChip(stringResource(channelLabel(c)), ui.dial.channel == c, { haptics.perform(HapticKind.DETENT); vm.setDialChannel(c) })
                    }
                }
                ExpressiveIconButton(Icons.Rounded.Close, stringResource(UiR.string.action_close), { vm.openDial(false) }, size = 44.dp)
            }
        }
    }
}

@Composable
fun ExportResultDialog(vm: EditorViewModel, ui: EditorUiState) {
    val ctx = LocalContext.current
    val e = ui.export
    if (e.resultUri != null) {
        AlertDialog(
            onDismissRequest = vm::consumeExportResult,
            title = { Text(stringResource(UiR.string.export_done_title)) },
            text = { Text(stringResource(UiR.string.export_done_body, e.resultName ?: "")) },
            confirmButton = {
                TextButton({
                    val i = Intent(Intent.ACTION_SEND).setType(e.resultMime ?: "video/mp4").putExtra(Intent.EXTRA_STREAM, android.net.Uri.parse(e.resultUri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    ctx.startActivity(Intent.createChooser(i, null))
                    vm.consumeExportResult()
                }) { Text(stringResource(UiR.string.action_share)) }
            },
            dismissButton = { TextButton(vm::consumeExportResult) { Text(stringResource(UiR.string.action_ok)) } },
        )
    } else if (e.errorRes != null) {
        AlertDialog(
            onDismissRequest = vm::consumeExportResult,
            title = { Text(stringResource(UiR.string.export_failed_title)) },
            text = { Text(stringResource(e.errorRes)) },
            confirmButton = { TextButton({ vm.consumeExportResult(); vm.openPanel(Panel.EXPORT) }) { Text(stringResource(UiR.string.action_retry)) } },
            dismissButton = { TextButton({ vm.consumeExportResult(); vm.flushNow() }) { Text(stringResource(UiR.string.action_save_project)) } },
        )
    }
}
