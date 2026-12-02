package app.dinduy.frame.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import java.io.File
import java.nio.FloatBuffer
import java.util.UUID

/**
 * Hapus latar belakang gambar sepenuhnya offline dengan ONNX Runtime (model salient-object U2-Net / U2-Netp).
 *
 * Model TIDAK dibundel (ukurannya jutaan byte dan lisensinya terpisah). Cara pakai: taruh `u2netp.onnx` di
 * `core-engine/src/main/assets/models/` sebelum build, atau impor sekali dari penyimpanan lewat tombol di aplikasi
 * ([importModel]). Setelah ada, semuanya berjalan tanpa internet.
 */
class AiCutout(private val context: Context) {

    private val modelDir get() = File(context.filesDir, "models").also { it.mkdirs() }

    /** Lokasi model yang siap dipakai, atau null kalau belum ada. Model di assets disalin sekali ke penyimpanan internal. */
    fun modelFile(): File? {
        val dir = modelDir
        dir.listFiles { f -> f.extension == "onnx" && f.length() > 0 }?.firstOrNull()?.let { return it }
        return try {
            val target = File(dir, "u2netp.onnx")
            context.assets.open("models/u2netp.onnx").use { ins -> target.outputStream().use { ins.copyTo(it) } }
            target.takeIf { it.length() > 0 }
        } catch (e: Exception) {
            null
        }
    }

    fun hasModel(): Boolean = modelFile() != null

    /** Menyalin model pilihan pengguna ke penyimpanan internal. */
    fun importModel(source: Uri): Boolean = try {
        val target = File(modelDir, "imported-${UUID.randomUUID()}.onnx")
        val ok = context.contentResolver.openInputStream(source)?.use { ins ->
            target.outputStream().use { ins.copyTo(it) }
            true
        } ?: false
        if (!ok || target.length() < 1024) { target.delete(); false } else true
    } catch (e: Exception) {
        FrameLog.w("ai", "model import failed", e)
        false
    }

    /**
     * Memotong latar gambar [uri] (referensi proyek) dan menyimpannya sebagai PNG baru di [mediaDir].
     * Mengembalikan referensi `pm://...` baru, atau null kalau gagal.
     */
    fun cutoutToProject(uri: String, resolver: UriResolver, mediaDir: File): String? {
        val model = modelFile() ?: return null
        MediaSources(context, true, resolver).use { sources ->
            val src = sources.image(uri, 2048) ?: return null
            val result = cutout(model, src) ?: return null
            val file = File(mediaDir, "${UUID.randomUUID()}.png")
            file.outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
            result.recycle()
            return UriResolver.PROJECT_SCHEME + file.name
        }
    }

    private fun cutout(model: File, src: Bitmap): Bitmap? {
        val s = SIZE
        val small = Bitmap.createScaledBitmap(src, s, s, true)
        val px = IntArray(s * s)
        small.getPixels(px, 0, s, 0, 0, s, s)
        if (small !== src) small.recycle()
        val plane = s * s
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = px[i]
            val r = ((c shr 16) and 0xFF) / 255f
            val g = ((c shr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            data[i] = (r - 0.485f) / 0.229f
            data[plane + i] = (g - 0.456f) / 0.224f
            data[2 * plane + i] = (b - 0.406f) / 0.225f
        }
        val mask = FloatArray(plane)
        val env = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            env.createSession(model.absolutePath, options).use { session ->
                val name = session.inputNames.first()
                OnnxTensor.createTensor(env, FloatBuffer.wrap(data), longArrayOf(1, 3, s.toLong(), s.toLong())).use { input ->
                    session.run(mapOf(name to input)).use { out ->
                        val buf = (out.get(0) as OnnxTensor).floatBuffer
                        if (buf.remaining() < plane) return null
                        buf.get(mask, 0, plane)
                    }
                }
            }
        }
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (v in mask) { if (v < lo) lo = v; if (v > hi) hi = v }
        val range = (hi - lo).coerceAtLeast(1e-6f)
        val alpha = IntArray(plane)
        for (i in 0 until plane) {
            val m = (mask[i] - lo) / range
            val t = ((m - 0.25f) / 0.5f).coerceIn(0f, 1f)
            val a = t * t * (3f - 2f * t)
            alpha[i] = ((a * 255f).toInt().coerceIn(0, 255)) shl 24
        }
        val maskBmp = Bitmap.createBitmap(alpha, s, s, Bitmap.Config.ARGB_8888)
        val scaledMask = Bitmap.createScaledBitmap(maskBmp, src.width, src.height, true)
        if (scaledMask !== maskBmp) maskBmp.recycle()
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawBitmap(src, 0f, 0f, null)
        canvas.drawBitmap(scaledMask, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        scaledMask.recycle()
        return out
    }

    private companion object {
        const val SIZE = 320
    }
}
