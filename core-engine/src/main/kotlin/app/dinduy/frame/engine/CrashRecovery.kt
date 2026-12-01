package app.dinduy.frame.engine

import android.content.Context
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.ProjectCodec
import java.io.File
import java.io.FileOutputStream

/** What we know after the previous run ended badly. */
data class CrashReport(val projectId: String?, val timeMs: Long, val summary: String, val recentLog: List<String>)

/**
 * Crash and kill recovery. Autosave already keeps the project on disk; this adds:
 * - an emergency snapshot written from the uncaught-exception handler (best effort),
 * - a "session open" marker that survives process kills, so the next launch can offer to reopen the project.
 * Nothing sensitive is stored: no file names, no text content in the log.
 */
class CrashRecovery private constructor(context: Context) {
    private val dir = File(context.filesDir, "recovery").also { it.mkdirs() }
    private val sessionFile = File(dir, "session_open.txt")
    private val crashFile = File(dir, "crash.txt")

    companion object {
        @Volatile private var instance: CrashRecovery? = null

        /** One shared instance, so the crash handler and the editor see the same live project. */
        fun get(context: Context): CrashRecovery =
            instance ?: synchronized(this) { instance ?: CrashRecovery(context.applicationContext).also { instance = it } }
    }

    @Volatile private var live: Project? = null

    /** Keep this up to date with the project being edited (a cheap reference assignment). */
    fun track(project: Project?) { live = project }

    fun markSessionOpen(projectId: String) { runCatching { sessionFile.writeText(projectId) } }

    fun markSessionClosed() { runCatching { sessionFile.delete() } }

    /** Project id of a session that never closed cleanly (crash, kill, battery pull), or null. */
    fun unfinishedSession(): String? = runCatching { if (sessionFile.exists()) sessionFile.readText().trim().ifEmpty { null } else null }.getOrNull()

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeEmergency(error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun writeEmergency(error: Throwable) {
        val p = live
        val lines = FrameLog.recent().takeLast(60)
        val body = buildString {
            appendLine(System.currentTimeMillis())
            appendLine(p?.id ?: "")
            appendLine("${error.javaClass.name}: ${error.message?.take(200) ?: ""}")
            error.stackTrace.take(25).forEach { appendLine("  at $it") }
            appendLine("--- log ---")
            lines.forEach { appendLine(it) }
        }
        FileOutputStream(crashFile).use { it.write(body.toByteArray()); it.fd.sync() }
        if (p != null) {
            val target = File(dir, "emergency_${p.id.filter { it.isLetterOrDigit() || it == '-' }}.json")
            FileOutputStream(target).use { it.write(ProjectCodec.encode(p).toByteArray(Charsets.UTF_8)); it.fd.sync() }
        }
    }

    /** The report from a crash during the previous run, if any. */
    fun pendingCrash(): CrashReport? = runCatching {
        if (!crashFile.exists()) return null
        val lines = crashFile.readLines()
        CrashReport(
            projectId = lines.getOrNull(1)?.ifEmpty { null },
            timeMs = lines.getOrNull(0)?.toLongOrNull() ?: 0L,
            summary = lines.getOrNull(2) ?: "",
            recentLog = lines.dropWhile { it != "--- log ---" }.drop(1),
        )
    }.getOrNull()

    /** The emergency snapshot of [projectId], if one was written. */
    fun emergencySnapshot(projectId: String): Project? = runCatching {
        val f = File(dir, "emergency_${projectId.filter { it.isLetterOrDigit() || it == '-' }}.json")
        if (!f.exists()) return null
        (ProjectCodec.decode(f.readText()) as? app.dinduy.frame.model.DecodeResult.Success)?.project
    }.getOrNull()

    /** Full text of the last crash report, for the Report action. */
    fun reportText(): String? = runCatching { if (crashFile.exists()) crashFile.readText() else null }.getOrNull()

    fun clearCrash() {
        runCatching { crashFile.delete() }
        dir.listFiles()?.filter { it.name.startsWith("emergency_") }?.forEach { it.delete() }
    }
}
