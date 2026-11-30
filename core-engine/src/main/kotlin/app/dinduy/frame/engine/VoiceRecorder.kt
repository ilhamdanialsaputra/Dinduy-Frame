package app.dinduy.frame.engine

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records a voice-over to an AAC .m4a file in the project's media folder. Caller must hold RECORD_AUDIO. */
class VoiceRecorder(private val context: Context, private val projectId: String) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** Starts recording. Returns false (and cleans up) if the microphone or storage is unavailable. */
    @Suppress("DEPRECATION")
    fun start(): Boolean {
        if (recorder != null) return true
        val dir = ProjectMediaStore(context).mediaDir(projectId)
        if (dir.usableSpace < 32L * 1024 * 1024) return false
        val f = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(128_000)
            r.setAudioChannels(1)
            r.setOutputFile(f.path)
            r.prepare()
            r.start()
            recorder = r
            file = f
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            FrameLog.e("voice", "start failed", e)
            runCatching { r.release() }
            f.delete()
            false
        }
    }

    /** Current input level 0..1 for a live meter. */
    fun level(): Float = try { (recorder?.maxAmplitude ?: 0) / 32767f } catch (e: Exception) { 0f }

    /** Elapsed recording time in microseconds. */
    fun elapsedUs(): Long = if (recorder == null) 0L else (System.currentTimeMillis() - startedAt) * 1000L

    /** Stops and returns the recorded file with its `pm://` reference, or null if nothing usable was recorded. */
    fun stop(): Pair<String, File>? {
        val r = recorder ?: return null
        val f = file
        recorder = null
        file = null
        val ok = try { r.stop(); true } catch (e: RuntimeException) { false }
        runCatching { r.release() }
        if (!ok || f == null || !f.exists() || f.length() < 512) { f?.delete(); return null }
        return (UriResolver.PROJECT_SCHEME + f.name) to f
    }

    /** Stops and deletes the recording. */
    fun cancel() {
        val f = file
        stop()
        f?.delete()
    }
}
