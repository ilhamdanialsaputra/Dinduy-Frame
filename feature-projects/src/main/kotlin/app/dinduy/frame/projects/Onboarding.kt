package app.dinduy.frame.projects

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.dinduy.frame.ui.ConnectedToggleGroup
import app.dinduy.frame.ui.FrameLogo
import app.dinduy.frame.ui.FrameMotion
import app.dinduy.frame.ui.FrameShapes
import app.dinduy.frame.ui.HapticKind
import app.dinduy.frame.ui.PillButton
import app.dinduy.frame.ui.PillTone
import app.dinduy.frame.ui.ScrubField
import app.dinduy.frame.ui.animatedShapeTo
import app.dinduy.frame.ui.rememberHaptics
import app.dinduy.frame.ui.R as UiR
import kotlin.math.roundToInt

/**
 * A short interactive tour: you do each thing once (drag, scrub, choose a style) instead of reading about it.
 * [onFinish] receives whether Pro mode and left-handed layout were chosen.
 */
@Composable
fun OnboardingScreen(onFinish: (pro: Boolean, leftHanded: Boolean) -> Unit, onSkip: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    var pro by remember { mutableStateOf(false) }
    var left by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val last = 3
    LaunchedEffect(step) { done = step == 0 || step == last }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().padding(24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..last) {
                    val w by androidx.compose.animation.core.animateDpAsState(if (i == step) 28.dp else 10.dp, FrameMotion.spatialFast(), label = "dot")
                    Box(Modifier.height(10.dp).size(w, 10.dp).clip(RoundedCornerShape(5.dp)).background(if (i <= step) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
                }
            }
            PillButton(stringResource(UiR.string.action_skip), onSkip, tone = PillTone.TEXT)
        }
        AnimatedContent(
            step, Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { (slideInHorizontally(FrameMotion.spatial()) { it / 3 } + fadeIn(FrameMotion.effects())) togetherWith (slideOutHorizontally(FrameMotion.spatial()) { -it / 3 } + fadeOut(FrameMotion.effects())) },
            label = "tour",
        ) { s ->
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                when (s) {
                    0 -> {
                        FrameLogo(size = 120.dp)
                        Title(UiR.string.tour_welcome_title); Body(UiR.string.tour_welcome_body)
                    }
                    1 -> {
                        Title(UiR.string.tour_drag_title); Body(UiR.string.tour_drag_body)
                        DragDemo(onDone = { done = true })
                    }
                    2 -> {
                        Title(UiR.string.tour_scrub_title); Body(UiR.string.tour_scrub_body)
                        ScrubDemo(onDone = { done = true })
                    }
                    else -> {
                        Title(UiR.string.tour_style_title); Body(UiR.string.tour_style_body)
                        Column(Modifier.padding(top = 20.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(stringResource(UiR.string.tour_mode), style = MaterialTheme.typography.labelLarge)
                            ConnectedToggleGroup(listOf(stringResource(UiR.string.mode_simple), stringResource(UiR.string.mode_pro)), if (pro) 1 else 0, { pro = it == 1 })
                            Text(stringResource(UiR.string.tour_hand), style = MaterialTheme.typography.labelLarge)
                            ConnectedToggleGroup(listOf(stringResource(UiR.string.hand_right), stringResource(UiR.string.hand_left)), if (left) 1 else 0, { left = it == 1 })
                        }
                    }
                }
            }
        }
        PillButton(
            stringResource(if (step == last) UiR.string.action_start else UiR.string.action_next),
            { if (step == last) onFinish(pro, left) else step++ },
            Modifier.fillMaxWidth(), enabled = done, tone = PillTone.FILLED,
        )
    }
}

@Composable
private fun Title(res: Int) = Text(stringResource(res), Modifier.padding(top = 24.dp), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)

@Composable
private fun Body(res: Int) = Text(stringResource(res), Modifier.padding(top = 10.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

/** Drag the blob onto the target. */
@Composable
private fun DragDemo(onDone: () -> Unit) {
    val haptics = rememberHaptics()
    var offset by remember { mutableStateOf(Offset(-200f, 0f)) }
    var inside by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme
    val targetShape = animatedShapeTo(if (inside) FrameShapes.Cookie else FrameShapes.Circle)
    Box(Modifier.fillMaxWidth().height(200.dp).padding(top = 24.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.offset { IntOffset(240, 0) }.size(84.dp).clip(targetShape).background(if (inside) cs.tertiary else cs.tertiaryContainer))
        Box(
            Modifier.offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }.size(64.dp).clip(RoundedCornerShape(50)).background(cs.primary)
                .pointerInput(Unit) {
                    detectDragGestures(onDragStart = { haptics.perform(HapticKind.START) }, onDragEnd = { haptics.perform(HapticKind.END) }) { c, d ->
                        c.consume()
                        offset += d
                        val near = (offset - Offset(240f, 0f)).getDistance() < 70f
                        if (near && !inside) { inside = true; haptics.perform(HapticKind.SNAP); onDone() } else if (!near) inside = false
                    }
                },
        )
    }
}

@Composable
private fun ScrubDemo(onDone: () -> Unit) {
    var v by remember { mutableFloatStateOf(50f) }
    Box(Modifier.padding(top = 24.dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
        ScrubField(stringResource(UiR.string.prop_size), v, { v = it; if (v >= 80f || v <= 20f) onDone() }, Modifier.size(width = 180.dp, height = 72.dp), "%", 1f, 0, 0f..200f)
    }
}
