package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Process
import java.io.Closeable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Sumber frame video ASINKRON untuk preview.
 *
 * Masalah lama: decode berjalan di thread render, per layer, dan tiap frame menunggu latensi codec (beberapa ms) sebelum
 * satu gambar jadi. Dengan beberapa layer video, waktu tunggu itu DITUMPUK, jadi playback patah-patah.
 *
 * Di sini setiap layer punya thread decode sendiri yang selalu berjalan SELANGKAH DI DEPAN playhead dan menyimpan beberapa frame
 * yang sudah dikonversi (ukuran preview, bukan ukuran asli) di ring buffer. Thread render hanya mengambil frame yang sudah
 * siap ([peek]) dan tidak pernah menunggu saat playback. Kalau decoder belum sempat, frame sebelumnya ditampilkan lagi
 * (frame turun, bukan video melambat atau UI membeku). Beberapa layer = beberapa core bekerja paralel.
 *
 * Jendela prefetch mengikuti arah: maju (playback) atau mundur (reverse / scrub ke kiri, decode satu blok ke belakang lalu
 * dilayani dari ring). Loncatan jauh = seek ke keyframe sebelumnya. Mode byte-buffer yang sama dengan [VideoFrameDecoder]
 * (aman di semua chipset), dan jaring pengaman [DecoderGuard] yang sama.
 */
internal class VideoPrefetcher(
    private val context: Context,
    private val uri: Uri,
    /** Identitas sumber (file asli atau proxy); dipakai pemanggil untuk tahu kapan harus mengganti prefetcher. */
    val sourceKey: String,
    private val aheadFrames: Int,
) : Closeable {

    class Frame(val bitmap: Bitmap, val ptsUs: Long)

    private val lock = Object()
    private val extractor = MediaExtractor()
    private var codec: MediaCodec? = null

    @Volatile var failed = false
        private set
    @Volatile private var ready = false
    @Volatile private var closed = false
    @Volatile var lastPass = 0L

    @Volatile private var width = 0
    @Volatile private var height = 0
    @Volatile private var durationUs = 0L
    @Volatile private var frameDurationUs = 33_333L

    // ---- dijaga oleh lock
    private val ring = ArrayList<Frame>()
    private val free = ArrayList<Bitmap>()
    private var held: Frame? = null
    private var wantUs = 0L
    private var reverse = false
    private var side = 0
    private var needSeek = true
    private var gen = 0

    // ---- hanya thread decode
    private var inputDone = false
    private var eosReached = false
    private var decodedUpTo = Long.MIN_VALUE
    private var goodFrames = 0
    private var guardOpen = false

    private var inputStarted = false

    private val thread = Thread({ runLoop() }, "video-prefetch").apply { isDaemon = true }

    init {
        // Dimulai paling akhir, setelah semua field di atas terinisialisasi.
        thread.start()
    }

    // ------------------------------------------------------------------ dipanggil dari thread render

    /** Memberi tahu waktu sumber yang dibutuhkan dan ukuran terpanjang yang diinginkan. Tidak pernah memblokir. */
    fun request(us: Long, rawSide: Int) {
        synchronized(lock) {
            val t = max(0L, us)
            if (t < wantUs) reverse = true else if (t > wantUs) reverse = false
            wantUs = t
            val q = quantize(rawSide)
            if (side == 0 || q > side || q < side * 6 / 10) {
                if (q != side) {
                    side = q
                    needSeek = true
                    gen++
                }
            }
            lock.notifyAll()
        }
    }

    /**
     * Frame yang menutupi [us]. Menunggu paling lama [waitMs] kalau belum ada (0 = tidak menunggu). Kalau tetap tidak ada,
     * mengembalikan frame terdekat / frame terakhir yang ditampilkan, atau null kalau belum ada gambar sama sekali.
     * Bitmap yang dikembalikan aman dipakai sampai [peek] berikutnya pada instance yang sama.
     */
    fun peek(us: Long, waitMs: Long): Frame? {
        val deadline = System.nanoTime() + waitMs * 1_000_000L
        return synchronized(lock) {
            var found: Frame? = null
            while (true) {
                val f = covering(clampTime(us))
                if (f != null) { found = f; break }
                val remainNs = deadline - System.nanoTime()
                if (remainNs <= 0L || closed || failed) break
                try { lock.wait(max(1L, remainNs / 1_000_000L)) } catch (e: InterruptedException) { break }
            }
            if (found != null) {
                hold(found)
            } else {
                val t = clampTime(us)
                val near = nearest(t)
                if (near != null && abs(near.ptsUs - t) <= 6 * frameDurationUs) hold(near) else held
            }
        }
    }

    private fun clampTime(us: Long): Long {
        val d = durationUs
        val t = max(0L, us)
        return if (d > 0L) min(t, d - 1) else t
    }

    private fun covering(t: Long): Frame? {
        var best: Frame? = null
        val fd = frameDurationUs
        for (f in ring) if (f.ptsUs <= t + fd / 2 && (best == null || f.ptsUs > best.ptsUs)) best = f
        return if (best != null && t - best.ptsUs < fd + fd / 2) best else null
    }

    private fun nearest(t: Long): Frame? {
        var best: Frame? = null
        for (f in ring) if (best == null || abs(f.ptsUs - t) < abs(best.ptsUs - t)) best = f
        return best
    }

    private fun hold(f: Frame): Frame {
        val old = held
        held = f
        if (old != null && old !== f && !ring.contains(old)) free.add(old.bitmap)
        return f
    }

    override fun close() {
        closed = true
        synchronized(lock) { lock.notifyAll() }
        if (Thread.currentThread() !== thread) runCatching { thread.join(1500L) }
        synchronized(lock) {
            for (f in ring) runCatching { f.bitmap.recycle() }
            for (b in free) runCatching { b.recycle() }
            held?.let { runCatching { it.bitmap.recycle() } }
            ring.clear()
            free.clear()
            held = null
        }
    }

    private fun quantize(raw: Int): Int {
        val r = raw.coerceAtLeast(64)
        for (b in BUCKETS) if (r <= b) return b
        return BUCKETS.last()
    }

    // ------------------------------------------------------------------ thread decode

    private fun runLoop() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }
        try {
            if (!open()) { failed = true; synchronized(lock) { lock.notifyAll() }; return }
            val info = MediaCodec.BufferInfo()
            val c = codec ?: return
            while (!closed) {
                var seekTo = -1L
                var winLo = 0L
                var winHi = 0L
                var curSide = 0
                var myGen = 0
                var idle = false
                synchronized(lock) {
                    val fd = frameDurationUs
                    val ahead = (if (reverse) aheadFrames * 2 else aheadFrames) * fd
                    val want = if (durationUs > 0L) min(wantUs, durationUs - 1) else wantUs
                    winLo = max(0L, if (reverse) want - ahead else want - fd)
                    winHi = max(winLo, if (reverse) want + fd else want + ahead)
                    if (durationUs > 0L) winHi = min(winHi, durationUs - 1)
                    curSide = side
                    myGen = gen
                    recycleOutside(winLo - fd, winHi + fd)
                    val low = ring.isNotEmpty() && ring[0].ptsUs <= winLo + 2 * fd
                    val high = eosReached || decodedUpTo >= winHi || (ring.isNotEmpty() && ring[ring.size - 1].ptsUs >= winHi - fd)
                    val covered = low && high
                    if (needSeek) {
                        needSeek = false
                        seekTo = winLo
                        dropRing(curSide)
                    } else if (!covered) {
                        val earliest = if (ring.isEmpty()) Long.MAX_VALUE else ring[0].ptsUs
                        if (decodedUpTo != Long.MIN_VALUE && decodedUpTo >= winLo && earliest > winLo + 2 * fd) seekTo = winLo
                        else if (decodedUpTo != Long.MIN_VALUE && winLo - decodedUpTo > SEEK_GAP_US) seekTo = winLo
                    }
                    idle = covered && seekTo < 0
                    if (idle) {
                        try { lock.wait(8L) } catch (e: InterruptedException) { return }
                    }
                }
                if (idle) continue
                if (seekTo >= 0L) {
                    extractor.seekTo(seekTo, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    c.flush()
                    inputDone = false
                    eosReached = false
                    decodedUpTo = Long.MIN_VALUE
                    inputStarted = false
                }
                pump(c, info, winLo, winHi, curSide, myGen)
            }
        } catch (e: Throwable) {
            FrameLog.e("prefetch", "decode loop failed", e)
            failed = true
            synchronized(lock) { lock.notifyAll() }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            codec = null
            runCatching { extractor.release() }
            if (guardOpen) { DecoderGuard.end(DecoderGuard.CODEC); guardOpen = false }
        }
    }

    private fun pump(c: MediaCodec, info: MediaCodec.BufferInfo, winLo: Long, winHi: Long, curSide: Int, myGen: Int) {
        // Isi semua buffer input yang kosong: codec selalu punya kerjaan, latensinya tersembunyi.
        while (!inputDone) {
            val inIndex = c.dequeueInputBuffer(0L)
            if (inIndex < 0) break
            val buf = c.getInputBuffer(inIndex) ?: break
            val size = extractor.readSampleData(buf, 0)
            if (size < 0) {
                c.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
            } else {
                c.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                extractor.advance()
            }
            inputStarted = true
        }
        val index = c.dequeueOutputBuffer(info, 4_000L)
        if (index < 0) {
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER && eosReached) synchronized(lock) { try { lock.wait(8L) } catch (e: InterruptedException) { /* ditutup */ } }
            return
        }
        val pts = info.presentationTimeUs
        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        val fd = frameDurationUs
        val keep = info.size > 0 && pts >= winLo && pts <= winHi + fd
        var bmp: Bitmap? = null
        if (keep) {
            val image = c.getOutputImage(index)
            if (image == null) {
                c.releaseOutputBuffer(index, false)
                throw IllegalStateException("decoder output is not readable as YUV")
            }
            try {
                val (w, h) = scaled(curSide)
                val target = takeBitmap(w, h)
                YuvConverter.toBitmap(image, target)
                bmp = target
            } finally {
                image.close()
            }
        }
        c.releaseOutputBuffer(index, false)
        if (info.size > 0) decodedUpTo = pts
        if (eos) eosReached = true
        if (bmp != null) {
            if (++goodFrames == 3 && guardOpen) { DecoderGuard.end(DecoderGuard.CODEC); guardOpen = false }
            synchronized(lock) {
                if (myGen != gen || closed) {
                    free.add(bmp)
                } else {
                    insertSorted(Frame(bmp, pts))
                    lock.notifyAll()
                }
            }
        } else if (eos) {
            synchronized(lock) { lock.notifyAll() }
        }
    }

    private fun insertSorted(f: Frame) {
        var i = ring.size
        while (i > 0 && ring[i - 1].ptsUs > f.ptsUs) i--
        if (i > 0 && ring[i - 1].ptsUs == f.ptsUs) { free.add(ring[i - 1].bitmap); ring.removeAt(i - 1); i-- }
        ring.add(i, f)
    }

    /** Frame di luar jendela dikembalikan ke daftar bitmap bebas (kecuali yang sedang ditampilkan). */
    private fun recycleOutside(lo: Long, hi: Long) {
        val it = ring.iterator()
        while (it.hasNext()) {
            val f = it.next()
            if (f.ptsUs < lo || f.ptsUs > hi) {
                it.remove()
                if (f !== held) free.add(f.bitmap)
            }
        }
    }

    private fun dropRing(newSide: Int) {
        for (f in ring) if (f !== held) free.add(f.bitmap)
        ring.clear()
        val (w, h) = scaled(newSide)
        val it = free.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (b.width != w || b.height != h) { it.remove(); runCatching { b.recycle() } }
        }
    }

    private fun takeBitmap(w: Int, h: Int): Bitmap {
        synchronized(lock) {
            val it = free.iterator()
            while (it.hasNext()) {
                val b = it.next()
                if (b.width == w && b.height == h && !b.isRecycled) { it.remove(); return b }
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    }

    private fun scaled(maxSide: Int): Pair<Int, Int> {
        val w0 = width
        val h0 = height
        val longest = max(w0, h0)
        if (maxSide <= 0 || longest <= maxSide || longest == 0) return max(2, w0) to max(2, h0)
        val s = maxSide.toFloat() / longest
        return max(2, (w0 * s).toInt()) to max(2, (h0 * s).toInt())
    }

    private fun open(): Boolean {
        try {
            DecoderGuard.init(context)
            if (DecoderGuard.codecDisabled) return false
            extractor.setDataSource(context, uri, null)
            var track = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) { track = i; break }
            }
            if (track < 0) return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return false
            width = format.getInteger(MediaFormat.KEY_WIDTH)
            height = format.getInteger(MediaFormat.KEY_HEIGHT)
            durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                val fps = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                    ?: runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE).toInt() }.getOrNull()
                if (fps != null && fps in 1..240) frameDurationUs = 1_000_000L / fps
            }
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            DecoderGuard.begin(DecoderGuard.CODEC)
            guardOpen = true
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            ready = true
            return true
        } catch (e: Throwable) {
            FrameLog.e("prefetch", "open failed", e)
            return false
        }
    }

    private companion object {
        const val SEEK_GAP_US = 1_500_000L
        val BUCKETS = intArrayOf(256, 384, 512, 640, 768, 1024, 1280, 1536, 2048, 3072, 4096)
    }
}
