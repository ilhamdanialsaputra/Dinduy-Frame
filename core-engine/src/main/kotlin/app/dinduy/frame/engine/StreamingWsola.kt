package app.dinduy.frame.engine

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Pitch-preserving time stretch (WSOLA) for interleaved stereo shorts, streaming so long clips need little memory.
 * [speed] > 1 plays faster (shorter output). Feed blocks with [write], then call [finish]; output arrives in [sink].
 */
class StreamingWsola(private val speed: Float, private val sink: (ShortArray, Int) -> Unit) {
    private val frameLen = 1764
    private val hop = frameLen / 2
    private val tol = 441
    private val window = FloatArray(frameLen) { (0.5 - 0.5 * cos(2.0 * PI * it / frameLen)).toFloat() }

    private var inL = FloatArray(1 shl 16)
    private var inR = FloatArray(1 shl 16)
    private var inStart = 0L          // absolute frame index of inL[0]
    private var inLen = 0             // frames currently buffered
    private var analysisPos = 0.0     // ideal absolute input position of the next segment
    private var prevPos = -1L         // absolute input position of the previous segment
    private val accL = FloatArray(frameLen)
    private val accR = FloatArray(frameLen)
    private var finished = false

    fun write(block: ShortArray, frames: Int) {
        ensureCapacity(inLen + frames)
        for (i in 0 until frames) {
            inL[inLen + i] = block[i * 2] / 32768f
            inR[inLen + i] = block[i * 2 + 1] / 32768f
        }
        inLen += frames
        process(final = false)
        compact()
    }

    fun finish() {
        if (finished) return
        finished = true
        process(final = true)
        // Emit what is left in the accumulator.
        emit(frameLen)
    }

    private fun ensureCapacity(n: Int) {
        if (n <= inL.size) return
        val cap = maxOf(n, inL.size * 2)
        inL = inL.copyOf(cap)
        inR = inR.copyOf(cap)
    }

    private fun compact() {
        val keepFrom = (if (prevPos < 0) analysisPos.toLong() else minOf(prevPos + hop, analysisPos.toLong() - tol)) - 1
        val drop = (keepFrom - inStart).toInt()
        if (drop > 1 shl 15) {
            System.arraycopy(inL, drop, inL, 0, inLen - drop)
            System.arraycopy(inR, drop, inR, 0, inLen - drop)
            inLen -= drop
            inStart += drop
        }
    }

    private fun at(buf: FloatArray, absolute: Long): Float {
        val i = (absolute - inStart).toInt()
        return if (i < 0 || i >= inLen) 0f else buf[i]
    }

    private fun process(final: Boolean) {
        while (true) {
            val ideal = analysisPos.roundToInt().toLong()
            val needEnd = ideal + tol + frameLen
            val available = inStart + inLen
            if (!final && available < needEnd) return
            if (final && ideal >= available) return
            val pos: Long = if (prevPos < 0) ideal.coerceAtLeast(0L) else bestOffset(ideal)
            for (i in 0 until frameLen) {
                val w = window[i]
                accL[i] += w * at(inL, pos + i)
                accR[i] += w * at(inR, pos + i)
            }
            prevPos = pos
            emit(hop)
            analysisPos += hop * speed.toDouble()
        }
    }

    private fun bestOffset(ideal: Long): Long {
        val natural = prevPos + hop
        var best = ideal
        var bestScore = -Float.MAX_VALUE
        var d = -tol
        while (d <= tol) {
            val cand = ideal + d
            if (cand >= 0) {
                var score = 0f
                var i = 0
                while (i < hop) {
                    score += (at(inL, cand + i) + at(inR, cand + i)) * (at(inL, natural + i) + at(inR, natural + i))
                    i += 4
                }
                if (score > bestScore) { bestScore = score; best = cand }
            }
            d += 4
        }
        return best
    }

    /** Emits [n] finished frames from the front of the accumulator and shifts it. */
    private fun emit(n: Int) {
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            out[i * 2] = (accL[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (accR[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        System.arraycopy(accL, n, accL, 0, frameLen - n)
        System.arraycopy(accR, n, accR, 0, frameLen - n)
        java.util.Arrays.fill(accL, frameLen - n, frameLen, 0f)
        java.util.Arrays.fill(accR, frameLen - n, frameLen, 0f)
        sink(out, n)
    }

}
