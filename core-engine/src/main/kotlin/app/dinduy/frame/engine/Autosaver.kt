package app.dinduy.frame.engine

import app.dinduy.frame.model.Project
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves the project shortly after every change (debounced) and on demand ([flush]).
 * Call [flush] when the app goes to the background and after important actions.
 */
@OptIn(FlowPreview::class)
class Autosaver(
    private val scope: CoroutineScope,
    private val repository: ProjectRepository,
    private val source: StateFlow<Project>,
    private val debounceMs: Long = 1200L,
    private val onResult: (SaveResult) -> Unit = {},
) {
    private var job: Job? = null
    private val lock = Mutex()
    private var lastSaved: Project? = null

    /** Marks [project] as already on disk so the first collection does not rewrite it. */
    fun markSaved(project: Project) { lastSaved = project }

    fun start() {
        if (job != null) return
        job = scope.launch {
            source.debounce(debounceMs).collect { saveIfChanged(it) }
        }
    }

    /** Saves right now if anything changed since the last save. */
    suspend fun flush() = saveIfChanged(source.value)

    fun stop() { job?.cancel(); job = null }

    private suspend fun saveIfChanged(p: Project) = lock.withLock {
        val last = lastSaved
        if (last != null && (last === p || last == p)) return@withLock
        val result = repository.save(p)
        if (result == SaveResult.Ok) lastSaved = p
        onResult(result)
    }
}
