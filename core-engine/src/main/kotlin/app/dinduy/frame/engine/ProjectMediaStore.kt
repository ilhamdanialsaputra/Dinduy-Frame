package app.dinduy.frame.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.UUID

sealed interface ImportResult {
    /** [uri] is a portable `pm://<file>` reference (see [UriResolver]); [file] is the copy in app storage. */
    data class Ok(val uri: String, val file: File) : ImportResult
    data class NotEnoughSpace(val neededBytes: Long, val availableBytes: Long) : ImportResult
    data object Cancelled : ImportResult
    data class Failed(val reason: String) : ImportResult
}

/**
 * Copies imported media into app-private storage so projects keep working after permissions are revoked,
 * the source is moved, or the picker grant expires. Layout: files/projects/<id>/media/<random>.<ext>
 */
class ProjectMediaStore(private val context: Context) {

    fun mediaDir(projectId: String): File = File(context.filesDir, "projects/$projectId/media").also { it.mkdirs() }

    /** Free space we always leave untouched so the app can still save projects. */
    private val reserveBytes = 64L * 1024 * 1024

    fun importUri(projectId: String, source: Uri, isCancelled: () -> Boolean = { false }, onProgress: (Float) -> Unit = {}): ImportResult {
        val dir = mediaDir(projectId)
        val size = sizeOf(source)
        val available = dir.usableSpace
        if (size > 0 && size + reserveBytes > available) return ImportResult.NotEnoughSpace(size, available)
        val ext = extensionOf(source)
        val target = File(dir, "${UUID.randomUUID()}$ext")
        val partial = File(dir, "${target.name}.part")
        try {
            val input = context.contentResolver.openInputStream(source) ?: return ImportResult.Failed("cannot_open")
            input.use { ins ->
                partial.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var copied = 0L
                    while (true) {
                        if (isCancelled()) { partial.delete(); return ImportResult.Cancelled }
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        if (size > 0) onProgress((copied.toFloat() / size).coerceIn(0f, 1f))
                    }
                    out.flush()
                    out.fd.sync()
                }
            }
            if (!partial.renameTo(target)) { partial.delete(); return ImportResult.Failed("rename_failed") }
            return ImportResult.Ok(UriResolver.PROJECT_SCHEME + target.name, target)
        } catch (e: SecurityException) {
            partial.delete()
            return ImportResult.Failed("no_permission")
        } catch (e: IOException) {
            partial.delete()
            val full = dir.usableSpace < reserveBytes
            return if (full) ImportResult.NotEnoughSpace(size, dir.usableSpace) else ImportResult.Failed("io_error")
        } catch (e: Exception) {
            FrameLog.e("import", "copy failed", e)
            partial.delete()
            return ImportResult.Failed("io_error")
        }
    }

    /** Deletes media files in the project that no layer references any more. Returns bytes freed. */
    fun deleteUnreferenced(projectId: String, referencedUris: Set<String>): Long {
        val dir = mediaDir(projectId)
        val referencedNames = referencedUris.filter { it.startsWith(UriResolver.PROJECT_SCHEME) }.map { it.removePrefix(UriResolver.PROJECT_SCHEME) }.toSet()
        var freed = 0L
        dir.listFiles()?.forEach { f ->
            if (f.name !in referencedNames) { freed += f.length(); f.delete() }
        }
        return freed
    }

    private fun sizeOf(uri: Uri): Long {
        if (uri.scheme == "file") return uri.path?.let { File(it).length() } ?: -1L
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun extensionOf(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: ""
        val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5)
        return if (ext.isEmpty()) ".bin" else ".$ext"
    }
}
