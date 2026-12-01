package app.dinduy.frame.projects

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
internal fun rememberThumb(vm: ProjectsViewModel, meta: ProjectMeta, thumbVersion: Int): ImageBitmap? {
    val thumb by produceState<ImageBitmap?>(null, meta.id, meta.modifiedAtMs, thumbVersion) {
        value = withContext(Dispatchers.IO) { loadThumb(vm.thumbnailFile(meta.id)) }
    }
    return thumb
}

private fun loadThumb(f: File): ImageBitmap? = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() else null

internal fun formatDuration(us: Long): String {
    val s = us / 1_000_000L
    return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/** Project thumbnail on a tonal backdrop. [crop] fills the box, otherwise the whole frame is shown. */
@Composable
internal fun ThumbBox(thumb: ImageBitmap?, modifier: Modifier = Modifier, crop: Boolean = false, inset: Dp = 0.dp) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.background(cs.surfaceContainerHighest), contentAlignment = Alignment.Center) {
        if (thumb != null) {
            Image(
                thumb, null,
                Modifier.fillMaxSize().padding(inset).let { if (crop) it else it.clip(RoundedCornerShape(12.dp)) },
                contentScale = if (crop) ContentScale.Crop else ContentScale.Fit,
            )
        } else {
            Icon(Icons.Rounded.Movie, null, Modifier.size(40.dp), tint = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ProjectMenu(expanded: Boolean, onDismiss: () -> Unit, meta: ProjectMeta, actions: ProjectActions) {
    DropdownMenu(expanded, onDismiss) {
        DropdownMenuItem({ Text(stringResource(UiR.string.action_rename)) }, { onDismiss(); actions.rename(meta) })
        DropdownMenuItem({ Text(stringResource(UiR.string.action_duplicate)) }, { onDismiss(); actions.duplicate(meta) })
        DropdownMenuItem({ Text(stringResource(UiR.string.action_save_project_file)) }, { onDismiss(); actions.export(meta) })
        DropdownMenuItem({ Text(stringResource(UiR.string.action_delete)) }, { onDismiss(); actions.delete(meta) })
    }
}
