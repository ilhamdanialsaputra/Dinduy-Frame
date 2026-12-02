package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import app.dinduy.frame.model.AudioClip
import app.dinduy.frame.model.AudioPlanner
import app.dinduy.frame.model.FrameEvaluator
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.ResolvedContent
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.frameDurationUs
import app.dinduy.frame.model.snapToFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A rendered preview frame. Two bitmaps alternate so drawing never races the renderer. */
data class FrameImage(val bitmap: Bitmap, val version: Long, val timeUs: TimeUs)

data class PreviewState(
    val positionUs: TimeUs = 0L,
    val isPlaying: Boolean = false,
    val loop: Boolean = false,
    val audioPreparing: Boolean = false,
)

/**
 * Real-time preview: evaluates the model at the playhead and draws it with the same [FrameRenderer] the exporter uses.
 * Rendering runs on one dedicated thread; requests are coalesced so scrubbing never builds a backlog.
 */
class PreviewEngine(
    private val context: Context,
    private val scope: CoroutineScope,
    initialProject: Project,
    private var profile: PerformanceProfile,
) {
    private val renderThread = Executors.newSingleThreadExecutor { Thread(it, "preview-render").apply { priority = Thread.NORM_PRIORITY + 1 } }
    private val renderDispatcher = renderThread.asCoroutineDispatcher()
    private val requests = Channel<Unit>(Channel.CONFLATED)

    private val _state = MutableStateFlow(PreviewState())
    val state: StateFlow<PreviewState> = _state.asStateFlow()
    private val _frame = MutableStateFlow<FrameImage?>(null)
    val frame: StateFlow<FrameImage?> = _frame.asStateFlow()

    @Volatile private var project: Project = initialProject
    @Volatile private var seekPos: TimeUs = 0L
    @Volatile private var playing = false
    @Volatile private var loop = false
    @Volatile private var playStartUs = 0L
    @Volatile private var playStartNano = 0L
    @Volatile private var lastScrubNano = 0L
    private var settleJob: Job? = null

    // Render-thread-only resources.
    private var sources: MediaSources? = null
    private var renderer: FrameRenderer? = null
    private var resourcesProjectId: String? = null
    // Three buffers per quality tier: the one just published and the one before it may still be on screen, so only the third is written.
    // Dua tier (ringan saat main/scrub, tajam saat diam) punya buffer sendiri supaya tidak alokasi ulang tiap pindah tier.
    private val bitmapsLo = arrayOfNulls<Bitmap>(3)
    private val bitmapsHi = arrayOfNulls<Bitmap>(3)
    private var publishedIdx = -1
    private var previousIdx = -1
    private var lastFrameIndex = Long.MIN_VALUE
    @Volatile private var dirty = true
    private var version = 0L

    // Audio.
    private val audioLock = Any()
    private var mixer: AudioMixer? = null
    private val audioOut = AudioOutput()
    private var lastClips: List<AudioClip>? = null
    private var audioJob: Job? = null
    private var ticker: Job? = null
    private var preparer: ClipPreparer? = null
    private var preparerProjectId: String? = null

    init {
        scope.launch(renderDispatcher + SafeHandler) {
            for (r in requests) {
                try { renderOnce() } catch (e: Throwable) { FrameLog.e("preview", "render failed", e) }
            }
        }
        refreshAudio(initialProject)
        requestRender()
    }

    // ------------------------------------------------------------------ public controls

    fun setProject(p: Project) {
        val old = project
        project = p
        if (old.id != p.id) seekPos = 0L
        refreshAudio(p)
        requestRender()
    }

    fun setPerformance(newProfile: PerformanceProfile) {
        profile = newProfile
        requestRender()
    }

    val durationUs: TimeUs get() = project.durationUs

    fun positionUs(): TimeUs = if (playing) clockUs() else seekPos

    fun seekTo(us: TimeUs) {
        val t = us.coerceIn(0L, project.durationUs)
        seekPos = t
        if (playing) restartClock(t)
        _state.update { it.copy(positionUs = t) }
        lastScrubNano = System.nanoTime()
        requestRender()
        scheduleSettle()
    }

    /** Beberapa saat setelah scrub berhenti, render ulang frame dengan resolusi penuh. */
    private fun scheduleSettle() {
        settleJob?.cancel()
        settleJob = scope.launch(Dispatchers.Default + SafeHandler) {
            delay(SETTLE_MS + 30L)
            if (!playing) requestRender()
        }
    }

    fun play() {
        if (playing) return
        var start = seekPos
        if (start >= project.durationUs - frameDurationUs(project.canvas.fps)) start = 0L
        seekPos = start
        playing = true
        restartClock(start)
        _state.update { it.copy(isPlaying = true, positionUs = start) }
        ticker?.cancel()
        ticker = scope.launch(Dispatchers.Default + SafeHandler) {
            while (isActive && playing) {
                requests.trySend(Unit)
                delay((frameDurationUs(project.canvas.fps) / 2000L).coerceIn(4L, 16L))
            }
        }
    }

    fun pause() {
        if (!playing) return
        val t = clockUs()
        playing = false
        ticker?.cancel()
        synchronized(audioLock) { audioOut.stop() }
        seekPos = t.coerceIn(0L, project.durationUs)
        lastScrubNano = 0L
        _state.update { it.copy(isPlaying = false, positionUs = seekPos) }
        requestRender()
    }

    fun togglePlay() { if (playing) pause() else play() }

    fun setLoop(enabled: Boolean) {
        loop = enabled
        _state.update { it.copy(loop = enabled) }
    }

    /** Moves the playhead by whole frames (pauses playback). */
    fun stepFrames(count: Int) {
        pause()
        val fps = project.canvas.fps
        seekTo(snapToFrame(seekPos + count * frameDurationUs(fps), fps))
    }

    fun requestRender() { dirty = true; requests.trySend(Unit) }

    /** Frees cached bitmaps and decoders. */
    fun trimMemory(aggressive: Boolean) {
        scope.launch(renderDispatcher + SafeHandler) { renderer?.trimMemory(aggressive) }
    }

    fun release() {
        playing = false
        ticker?.cancel()
        audioJob?.cancel()
        synchronized(audioLock) { audioOut.stop(); mixer?.close(); mixer = null }
        requests.close()
        scope.launch(renderDispatcher + SafeHandler) {
            renderer?.release()
            sources?.close()
            renderThread.shutdown()
        }
    }

    // ------------------------------------------------------------------ clock

    private fun clockUs(): TimeUs {
        val raw = if (audioOut.isActive) audioOut.positionUs()
        else playStartUs + (System.nanoTime() - playStartNano) / 1000L
        return raw.coerceAtLeast(0L)
    }

    private fun restartClock(fromUs: TimeUs) {
        playStartUs = fromUs
        playStartNano = System.nanoTime()
        synchronized(audioLock) {
            audioOut.stop()
            val m = mixer
            if (playing && m != null && !m.isEmpty) audioOut.start(m, fromUs, project.durationUs) { }
        }
    }

    // ------------------------------------------------------------------ audio preparation

    private fun refreshAudio(p: Project) {
        val clips = AudioPlanner.plan(p)
        if (clips == lastClips && preparerProjectId == p.id) return
        lastClips = clips
        audioJob?.cancel()
        if (preparer == null || preparerProjectId != p.id) {
            preparer = ClipPreparer(context, UriResolver.forProject(context, p.id))
            preparerProjectId = p.id
        }
        val prep = preparer!!
        audioJob = scope.launch(Dispatchers.Default + SafeHandler) {
            _state.update { it.copy(audioPreparing = clips.isNotEmpty()) }
            try {
                val prepared = ArrayList<PreparedClip>()
                for (c in clips) {
                    if (!isActive) return@launch
                    try {
                        prep.prepare(c) { !isActive }?.let { prepared += it }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        // One unreadable audio track must not break playback of everything else (or crash the app).
                        FrameLog.e("audio", "clip skipped", e)
                    }
                }
                if (!isActive) return@launch
                val fresh = AudioMixer(prepared)
                synchronized(audioLock) {
                    audioOut.stop()
                    val old = mixer
                    mixer = fresh
                    old?.close()
                    if (playing && !fresh.isEmpty) {
                        val now = clockUs()
                        playStartUs = now
                        playStartNano = System.nanoTime()
                        audioOut.start(fresh, now, project.durationUs) { }
                    }
                }
            } finally {
                _state.update { it.copy(audioPreparing = false) }
            }
        }
    }

    // ------------------------------------------------------------------ rendering (render thread only)

    private fun ensureResources(p: Project) {
        if (renderer != null && resourcesProjectId == p.id) return
        renderer?.release()
        sources?.close()
        val resolver = UriResolver.forProject(context, p.id)
        val s = MediaSources(context, profile.isLowEnd, resolver, ProxyStore(context, p.id), prefetch = true)
        sources = s
        renderer = FrameRenderer(context, s, BitmapPool(profile.bitmapPoolBytes), resolver)
        resourcesProjectId = p.id
    }

    private fun renderOnce() {
        val p = project
        ensureResources(p)
        val r = renderer ?: return
        var t = if (playing) clockUs() else seekPos
        if (playing && t >= p.durationUs) {
            if (loop) {
                t = 0L
                seekPos = 0L
                restartClock(0L)
            } else {
                playing = false
                ticker?.cancel()
                synchronized(audioLock) { audioOut.stop() }
                t = p.durationUs
                seekPos = t
                _state.update { it.copy(isPlaying = false) }
            }
        }
        val canvas = p.canvas
        val frameTime = t.coerceIn(0L, max(0L, p.durationUs - 1))
        val frameIndex = frameTime / max(1L, frameDurationUs(canvas.fps))
        // While playing, do not redraw the same video frame twice.
        if (playing && !dirty && frameIndex == lastFrameIndex) return
        dirty = false
        lastFrameIndex = frameIndex
        // Sedang main atau baru saja di-scrub: render ringan. Diam: render tajam.
        val interactive = playing || (System.nanoTime() - lastScrubNano) < SETTLE_MS * 1_000_000L
        val side = if (interactive) profile.interactiveMaxSide else profile.previewMaxSide
        val scale = minOf(1f, side.toFloat() / max(canvas.width, canvas.height))
        val bw = max(2, (canvas.width * scale).roundToInt())
        val bh = max(2, (canvas.height * scale).roundToInt())
        val bitmaps = if (interactive) bitmapsLo else bitmapsHi
        var idx = 0
        while (idx == publishedIdx || idx == previousIdx) idx++
        var bmp = bitmaps[idx]
        if (bmp == null || bmp.width != bw || bmp.height != bh) {
            // Not recycled on purpose: an older frame of this size may still be queued for drawing.
            bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bitmaps[idx] = bmp
        }
        val desc = FrameEvaluator.evaluate(p, frameTime)
        val src = sources
        if (src != null) {
            // Playback tidak pernah menunggu decoder; saat diam/scrub boleh menunggu sebentar supaya frame tepat.
            src.beginPass(if (playing) 0L else if (interactive) 45L else 350L)
            // Semua layer video diberi tahu SEKARANG, jadi decoder mereka bekerja paralel (bukan satu per satu).
            for (item in desc.items) {
                val c = (item.content as? ResolvedContent.Media)?.content as? LayerContent.Video ?: continue
                src.hintVideo(c, item.sourceTimeUs, mediaSideFor(item, scale, 1f), item.layer.id)
            }
            // Siapkan potongan yang akan muncul < 0,7 detik lagi supaya pergantian klip tanpa jeda.
            if (playing && frameIndex % 8L == 0L) {
                val ahead = FrameEvaluator.evaluate(p, min(max(0L, p.durationUs - 1), frameTime + 700_000L))
                for (item in ahead.items) {
                    val c = (item.content as? ResolvedContent.Media)?.content as? LayerContent.Video ?: continue
                    src.prewarmVideo(c, item.sourceTimeUs, mediaSideFor(item, scale, 1f), item.layer.id)
                }
            }
        }
        r.render(desc, bmp!!, scale)
        previousIdx = publishedIdx
        publishedIdx = idx
        version++
        _frame.value = FrameImage(bmp, version, t)
        if (playing) _state.update { it.copy(positionUs = t) }
    }

    private companion object {
        /** Lama menunggu setelah scrub terakhir sebelum frame dirender tajam. */
        const val SETTLE_MS = 160L
    }
}
