package app.dinduy.frame.engine

import android.content.Context
import android.content.Intent
import android.os.Build
import app.dinduy.frame.model.Project
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** State of the single export job shared by the editor and the foreground service. */
data class ExportJobState(
    val running: Boolean = false,
    val projectName: String = "",
    val format: ExportFormat = ExportFormat.MP4,
    val progress: ExportProgress? = null,
    val outcome: ExportOutcome? = null,
    /** True when the previous export was interrupted (app killed) and never finished. */
    val interrupted: Boolean = false,
)

/**
 * Bridge between UI and the foreground export service. The project is handed over in memory;
 * a small journal file records that an export is running so an interrupted export can be reported on the next launch.
 */
object ExportCoordinator {
    private val _state = MutableStateFlow(ExportJobState())
    val state: StateFlow<ExportJobState> = _state.asStateFlow()

    private var pending: Pair<Project, ExportSettings>? = null
    private var cancelHook: (() -> Unit)? = null
    const val SERVICE_CLASS = "app.dinduy.frame.ExportService"

    private fun journal(context: Context) = File(context.filesDir, "recovery/export_running.txt")

    /** Call once at app start: detects an export that was killed midway. */
    fun checkInterrupted(context: Context) {
        val j = journal(context)
        if (j.exists()) {
            val name = runCatching { j.readText() }.getOrDefault("")
            j.delete()
            _state.value = ExportJobState(interrupted = true, projectName = name)
        }
    }

    /** Starts exporting [project]. Returns false if an export is already running. */
    fun submit(context: Context, project: Project, settings: ExportSettings): Boolean {
        if (_state.value.running) return false
        pending = project to settings
        _state.value = ExportJobState(running = true, projectName = project.name, format = settings.format)
        runCatching {
            journal(context).also { it.parentFile?.mkdirs() }.writeText(project.name)
        }
        val intent = Intent().setClassName(context, SERVICE_CLASS)
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        } catch (e: Exception) {
            // The system refused to start the service (background restrictions etc.): report it instead of crashing.
            FrameLog.e("export", "service start refused", e)
            pending = null
            runCatching { journal(context).delete() }
            _state.value = ExportJobState(outcome = ExportOutcome.Failure(ExportError.UNKNOWN))
        }
        return true
    }

    /** Called by the service to receive its work. */
    fun takePending(): Pair<Project, ExportSettings>? = pending.also { pending = null }

    fun setCancelHook(hook: (() -> Unit)?) { cancelHook = hook }

    fun cancel() { cancelHook?.invoke() }

    fun report(progress: ExportProgress) { _state.value = _state.value.copy(progress = progress) }

    fun finish(context: Context, outcome: ExportOutcome) {
        runCatching { journal(context).delete() }
        cancelHook = null
        _state.value = _state.value.copy(running = false, outcome = outcome, progress = null)
    }

    /** The UI calls this after showing the result so it is not shown twice. */
    fun consumeOutcome() { _state.value = _state.value.copy(outcome = null, interrupted = false) }
}
