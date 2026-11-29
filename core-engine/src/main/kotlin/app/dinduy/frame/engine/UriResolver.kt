package app.dinduy.frame.engine

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * Turns model URI strings into real URIs. Imported media is stored as `pm://<file>` (a file in the
 * project's media folder), so project files stay portable: duplicate, import and restore never rewrite URIs.
 */
fun interface UriResolver {
    fun resolve(uri: String): Uri

    object Identity : UriResolver {
        override fun resolve(uri: String): Uri = Uri.parse(uri)
    }

    companion object {
        const val PROJECT_SCHEME = "pm://"

        /** Resolver for one project's media folder. */
        fun forProject(context: Context, projectId: String): UriResolver {
            val dir = ProjectMediaStore(context).mediaDir(projectId)
            return UriResolver { raw ->
                if (raw.startsWith(PROJECT_SCHEME)) {
                    Uri.fromFile(File(dir, File(raw.removePrefix(PROJECT_SCHEME)).name))
                } else Uri.parse(raw)
            }
        }
    }
}
