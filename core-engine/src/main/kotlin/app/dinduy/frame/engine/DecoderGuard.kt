package app.dinduy.frame.engine

import android.content.Context
import java.io.File

/**
 * A fuse against native decoder crashes. A native abort inside a codec cannot be caught, and because the editor and the
 * project list render video frames as soon as the app opens, one bad decoder used to crash the app on EVERY launch until
 * the data was cleared. Before a decoder starts we drop a marker file; after it has produced a few good frames (or was
 * closed cleanly) the marker is removed. If a marker is still there at the next start, the previous run died inside that
 * decoder, so that decoder path is switched off: MediaCodec first, then MediaMetadataRetriever, then plain placeholders.
 * The switch resets by itself after an app update.
 */
object DecoderGuard {
    const val CODEC = "codec"
    const val RETRIEVER = "retriever"

    @Volatile private var dir: File? = null
    @Volatile var codecDisabled = false
        private set
    @Volatile var retrieverDisabled = false
        private set

    @Synchronized
    fun init(context: Context) {
        if (dir != null) return
        val app = context.applicationContext
        val d = File(app.filesDir, "guard").also { it.mkdirs() }
        dir = d
        val version = runCatching {
            @Suppress("DEPRECATION")
            app.packageManager.getPackageInfo(app.packageName, 0).versionCode.toString()
        }.getOrDefault("0")
        val stamp = File(d, "version")
        if (!stamp.exists() || runCatching { stamp.readText() }.getOrNull() != version) {
            d.listFiles()?.forEach { it.delete() }
            runCatching { stamp.writeText(version) }
        }
        for (kind in listOf(CODEC, RETRIEVER)) {
            val active = File(d, "${kind}_active")
            if (active.exists()) {
                FrameLog.e("guard", "previous run died inside the $kind decoder; switching it off")
                runCatching { File(d, "${kind}_off").createNewFile() }
                active.delete()
            }
        }
        codecDisabled = File(d, "${CODEC}_off").exists()
        retrieverDisabled = File(d, "${RETRIEVER}_off").exists()
    }

    fun begin(kind: String) { runCatching { dir?.let { File(it, "${kind}_active").createNewFile() } } }
    fun end(kind: String) { runCatching { dir?.let { File(it, "${kind}_active").delete() } } }

    /** Switch a path off for this run (used when a decoder reports it cannot work at all). */
    fun disableNow(kind: String) {
        if (kind == CODEC) codecDisabled = true else retrieverDisabled = true
    }
}
