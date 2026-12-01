package app.dinduy.frame.engine

import android.graphics.Bitmap

/**
 * Small reusable-bitmap pool for per-frame offscreen layers. Bounded by total bytes so it never hoards memory.
 * Single-threaded: each renderer owns its own pool.
 */
class BitmapPool(private var maxBytes: Long = 48L * 1024 * 1024) {
    private val free = ArrayList<Bitmap>()
    private var bytes = 0L

    /** Returns a cleared ARGB_8888 bitmap of exactly [w] x [h]. */
    fun obtain(w: Int, h: Int): Bitmap {
        val it = free.iterator()
        while (it.hasNext()) {
            val b = it.next()
            if (b.isRecycled) { it.remove(); continue }
            if (b.width == w && b.height == h) {
                it.remove()
                bytes -= b.allocationByteCount
                b.eraseColor(0)
                return b
            }
        }
        return Bitmap.createBitmap(w.coerceAtLeast(1), h.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    }

    fun release(b: Bitmap) {
        if (b.isRecycled || !b.isMutable) return
        if (b.allocationByteCount > maxBytes) { b.recycle(); return }
        free += b
        bytes += b.allocationByteCount
        while (bytes > maxBytes && free.isNotEmpty()) {
            val old = free.removeAt(0)
            bytes -= old.allocationByteCount
            old.recycle()
        }
    }

    /** Frees everything (call from onTrimMemory). */
    fun clear() {
        free.forEach { if (!it.isRecycled) it.recycle() }
        free.clear()
        bytes = 0L
    }

    /** Shrinks the budget, e.g. in performance mode. */
    fun setBudget(newMaxBytes: Long) {
        maxBytes = newMaxBytes
        while (bytes > maxBytes && free.isNotEmpty()) {
            val old = free.removeAt(0)
            bytes -= old.allocationByteCount
            old.recycle()
        }
    }
}
