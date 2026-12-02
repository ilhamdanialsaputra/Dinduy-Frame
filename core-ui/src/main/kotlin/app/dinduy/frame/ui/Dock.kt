package app.dinduy.frame.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Klik dengan efek pantul: saat ditekan elemen mengecil, saat dilepas membal kembali (spring redaman rendah).
 * Dipakai di semua tombol editor supaya terasa hidup, bukan sekadar ripple.
 */
fun Modifier.bounceClick(enabled: Boolean = true, role: Role? = Role.Button, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.84f else 1f, spring(dampingRatio = 0.36f, stiffness = 520f), label = "bounce")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

/**
 * Satu tombol dock. Hanya ikon; saat [selected] berubah menjadi pil berisi ikon + label (melar dengan spring, sudutnya
 * ikut berubah dari bulat ke persegi lembut). Jadi hanya SATU tulisan yang tampil di dock pada satu waktu.
 * [accent] = tombol utama (terisi warna primer).
 */
@Composable
fun DockItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val bg by animateColorAsState(
        when {
            selected -> cs.primaryContainer
            accent -> cs.primary
            else -> Color.Transparent
        },
        FrameMotion.effects(), label = "dockBg",
    )
    val fg by animateColorAsState(
        when {
            selected -> cs.onPrimaryContainer
            accent -> cs.onPrimary
            else -> cs.onSurfaceVariant
        },
        FrameMotion.effects(), label = "dockFg",
    )
    val radius by animateDpAsState(if (selected) 18.dp else 24.dp, FrameMotion.playful(), label = "dockRadius")
    Row(
        modifier
            .bounceClick(enabled = enabled) { haptics.perform(HapticKind.TICK); onClick() }
            .height(48.dp)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .animateContentSize(FrameMotion.playful())
            .padding(horizontal = 12.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = if (enabled) fg else fg.copy(alpha = 0.38f))
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1)
        }
    }
}
