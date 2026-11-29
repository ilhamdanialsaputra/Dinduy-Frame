package app.dinduy.frame.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Publishes finished exports to the shared gallery/music folders through MediaStore. */
class MediaStoreSaver(private val context: Context) {
    class NoPermission : Exception()

    fun saveVideo(file: File, displayName: String, mime: String = "video/mp4"): Uri =
        save(file, displayName, mime, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_MOVIES, null)

    fun saveImage(file: File, displayName: String, mime: String, subFolder: String? = null): Uri =
        save(file, displayName, mime, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_PICTURES, subFolder)

    fun saveAudio(file: File, displayName: String, mime: String = "audio/mp4"): Uri =
        save(file, displayName, mime, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_MUSIC, null)

    @Suppress("DEPRECATION")
    private fun save(file: File, displayName: String, mime: String, collection: Uri, rootDir: String, sub: String?): Uri {
        val folder = if (sub == null) "DinduyFrame" else "DinduyFrame/$sub"
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "$rootDir/$folder")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(collection, values) ?: throw java.io.IOException("insert failed")
                try {
                    context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
                        ?: throw java.io.IOException("open failed")
                    context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    throw e
                }
                return uri
            }
            val dir = File(Environment.getExternalStoragePublicDirectory(rootDir), folder).also { it.mkdirs() }
            val target = uniqueFile(dir, displayName)
            file.copyTo(target, overwrite = false)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, target.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.DATA, target.absolutePath)
            }
            return context.contentResolver.insert(collection, values) ?: Uri.fromFile(target)
        } catch (e: SecurityException) {
            throw NoPermission()
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        var i = 1
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        while (f.exists()) { f = File(dir, "$base ($i)${if (ext.isEmpty()) "" else ".$ext"}"); i++ }
        return f
    }
}
