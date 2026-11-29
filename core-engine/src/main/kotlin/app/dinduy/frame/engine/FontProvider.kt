package app.dinduy.frame.engine

import android.content.Context
import android.graphics.Typeface
import app.dinduy.frame.model.FontRef

/** Fonts that ship inside the app (same OFL/Apache fonts as Dinduy Notes). */
object BundledFonts {
    data class Entry(val id: String, val displayName: String)

    val all = listOf(
        Entry("google_sans_flex", "Google Sans Flex"),
        Entry("roboto_flex", "Roboto Flex"),
        Entry("tinos", "Tinos"),
        Entry("reenie_beanie", "Reenie Beanie"),
    )

    /** System families offered besides the bundled ones. */
    val systemFamilies = listOf("sans-serif", "sans-serif-condensed", "serif", "monospace", "cursive", "casual")
}

/** Resolves and caches [Typeface]s for [FontRef]s. Falls back to the default font instead of failing. */
class FontProvider(private val context: Context, private val resolver: UriResolver = UriResolver.Identity) {
    private val cache = HashMap<String, Typeface>()

    @Synchronized
    fun typeface(ref: FontRef, bold: Boolean, italic: Boolean): Typeface {
        val key = when (ref) {
            is FontRef.Bundled -> "b:${ref.id}:$bold:$italic"
            is FontRef.System -> "s:${ref.family}:$bold:$italic"
            is FontRef.File -> "f:${ref.uri}:$bold:$italic"
        }
        return cache.getOrPut(key) {
            try { load(ref, bold, italic) } catch (e: Exception) {
                FrameLog.w("font", "falling back to default font", e)
                Typeface.create(Typeface.DEFAULT, style(bold, italic))
            }
        }
    }

    private fun style(bold: Boolean, italic: Boolean) = when {
        bold && italic -> Typeface.BOLD_ITALIC
        bold -> Typeface.BOLD
        italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }

    private fun load(ref: FontRef, bold: Boolean, italic: Boolean): Typeface = when (ref) {
        is FontRef.System -> Typeface.create(ref.family, style(bold, italic))
        is FontRef.File -> {
            val path = resolver.resolve(ref.uri).path ?: ref.uri
            Typeface.create(Typeface.createFromFile(path), style(bold, italic))
        }
        is FontRef.Bundled -> when (ref.id) {
            "tinos" -> {
                val variant = when {
                    bold && italic -> "bolditalic"
                    bold -> "bold"
                    italic -> "italic"
                    else -> "regular"
                }
                Typeface.createFromAsset(context.assets, "fonts/tinos_$variant.ttf")
            }
            "reenie_beanie" -> Typeface.create(Typeface.createFromAsset(context.assets, "fonts/reenie_beanie.ttf"), style(bold, italic))
            else -> {
                // Variable fonts: pick the weight axis, add synthetic italic if requested.
                val built = Typeface.Builder(context.assets, "fonts/${ref.id}.ttf")
                    .setFontVariationSettings("'wght' ${if (bold) 700 else 400}")
                    .build() ?: Typeface.createFromAsset(context.assets, "fonts/${ref.id}.ttf")
                if (italic) Typeface.create(built, Typeface.ITALIC) else built
            }
        }
    }
}
