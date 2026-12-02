package app.dinduy.frame.model

import kotlinx.serialization.Serializable

/**
 * Jenis transisi ala CapCut. Nama enum disimpan di file proyek, jadi JANGAN diganti namanya.
 * Shader GLSL-nya ada di core-engine (GlTransitionShaders), diporting dari koleksi GL Transitions (MIT).
 */
@Serializable
enum class TransitionKind {
    FADE, DIP_TO_BLACK, WIPE_LEFT, WIPE_RIGHT, SLIDE_UP, SLIDE_DOWN, DIRECTIONAL_WIPE, CROSSWARP, CIRCLE_OPEN,
    RADIAL, SIMPLE_ZOOM, CROSS_ZOOM, DREAMY, RIPPLE, PIXELIZE, POLKA_DOTS, LINEAR_BLUR, GLITCH,
}

/**
 * Transisi di awal ([Layer.transitionIn]) atau akhir ([Layer.transitionOut]) sebuah layer.
 * Masuk: gambar di bawah layer berubah menjadi layer. Keluar: layer berubah menjadi gambar di bawahnya.
 */
@Serializable
data class TransitionSpec(
    val kind: TransitionKind,
    val durationUs: TimeUs = DEFAULT_US,
) {
    companion object {
        const val DEFAULT_US: TimeUs = 600_000L
        const val MIN_US: TimeUs = 100_000L
        const val MAX_US: TimeUs = 3_000_000L
    }
}

/** Transisi yang sedang berjalan pada satu frame. [progress] 0..1; [outgoing] true untuk transisi keluar. */
data class ResolvedTransition(val kind: TransitionKind, val progress: Float, val outgoing: Boolean)

/** Menghitung transisi aktif untuk [layer] pada waktu lokal [local]; null kalau tidak sedang bertransisi. */
internal fun resolveTransition(layer: Layer, local: TimeUs): ResolvedTransition? {
    val half = layer.durationUs / 2
    val tin = layer.transitionIn
    if (tin != null) {
        val d = tin.durationUs.coerceIn(0L, half)
        if (d > 0L && local < d) return ResolvedTransition(tin.kind, (local.toFloat() / d).coerceIn(0f, 1f), false)
    }
    val tout = layer.transitionOut
    if (tout != null) {
        val d = tout.durationUs.coerceIn(0L, half)
        val remaining = layer.durationUs - local
        if (d > 0L && remaining < d) return ResolvedTransition(tout.kind, (1f - remaining.toFloat() / d).coerceIn(0f, 1f), true)
    }
    return null
}
