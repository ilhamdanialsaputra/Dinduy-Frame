package app.dinduy.frame.projects

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.dinduy.frame.engine.AppSettings
import app.dinduy.frame.engine.CrashRecovery
import app.dinduy.frame.engine.CrashReport
import app.dinduy.frame.engine.ExportCoordinator
import app.dinduy.frame.engine.ProjectImportResult
import app.dinduy.frame.engine.ProjectMeta
import app.dinduy.frame.engine.ProjectRepository
import app.dinduy.frame.engine.ProjectThumbnailer
import app.dinduy.frame.engine.LoadOutcome
import app.dinduy.frame.engine.SaveResult
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.model.Project
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProjectsUi(
    val loading: Boolean = true,
    val items: List<ProjectMeta> = emptyList(),
    val messageRes: Int? = null,
    val crash: CrashReport? = null,
    val unfinishedProject: String? = null,
    val exportInterrupted: Boolean = false,
    val thumbVersion: Int = 0,
)

/** State and actions of the project list screen. */
class ProjectsViewModel(private val app: Application, val settings: AppSettings) : AndroidViewModel(app) {
    private val repo = ProjectRepository(app)
    private val crash = CrashRecovery.get(app)
    private val _ui = MutableStateFlow(ProjectsUi())
    val ui: StateFlow<ProjectsUi> = _ui.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            val items = repo.list()
            _ui.update {
                it.copy(
                    loading = false, items = items, crash = crash.pendingCrash(), unfinishedProject = crash.unfinishedSession()?.takeIf { id -> items.any { m -> m.id == id } },
                    exportInterrupted = ExportCoordinator.state.value.interrupted,
                )
            }
            generateThumbnails(items)
        }
    }

    private fun generateThumbnails(items: List<ProjectMeta>) {
        viewModelScope.launch(Dispatchers.IO) {
            for (m in items) {
                val f = repo.thumbnailFile(m.id)
                if (f.exists() && f.lastModified() >= m.modifiedAtMs - 2000) continue
                val loaded = repo.load(m.id) as? LoadOutcome.Loaded ?: continue
                if (ProjectThumbnailer.generate(app, loaded.project, f)) _ui.update { it.copy(thumbVersion = it.thumbVersion + 1) }
            }
        }
    }

    fun thumbnailFile(id: String) = repo.thumbnailFile(id)

    fun createBlank(name: String, preset: CanvasPreset, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val p = Project(name = name.ifBlank { app.getString(UiR.string.project_untitled) }, canvas = preset.toCanvas())
            if (repo.save(p) == SaveResult.Ok) onCreated(p.id) else _ui.update { it.copy(messageRes = UiR.string.error_save_failed) }
        }
    }

    fun createFromTemplate(id: TemplateId, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val name = app.getString(
                when (id) { TemplateId.HELLO_MOTION -> UiR.string.template_hello; TemplateId.COUNTDOWN -> UiR.string.template_countdown; TemplateId.COLOR_LOOP -> UiR.string.template_loop },
            )
            val texts = mapOf(
                "hello_title" to app.getString(UiR.string.template_hello_title), "hello_sub" to app.getString(UiR.string.template_hello_sub),
                "countdown_go" to app.getString(UiR.string.template_countdown_go),
            )
            val p = Templates.create(id, name, texts)
            if (repo.save(p) == SaveResult.Ok) onCreated(p.id) else _ui.update { it.copy(messageRes = UiR.string.error_save_failed) }
        }
    }

    fun rename(id: String, name: String) { viewModelScope.launch { repo.rename(id, name); refresh() } }

    fun duplicate(id: String, name: String) {
        viewModelScope.launch {
            val m = repo.duplicate(id, name)
            if (m == null) _ui.update { it.copy(messageRes = UiR.string.error_duplicate_failed) }
            refresh()
        }
    }

    fun delete(id: String) { viewModelScope.launch { repo.delete(id); refresh() } }

    fun exportFile(id: String, target: Uri) {
        viewModelScope.launch {
            val ok = app.contentResolver.openOutputStream(target)?.use { repo.exportProjectFile(id, it) } ?: false
            _ui.update { it.copy(messageRes = if (ok) UiR.string.msg_project_file_saved else UiR.string.error_project_file_save) }
        }
    }

    fun importFile(source: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(source)?.use { repo.importProjectFile(it) } }
            _ui.update {
                it.copy(
                    messageRes = when (result) {
                        is ProjectImportResult.Ok -> UiR.string.msg_project_imported
                        ProjectImportResult.NotAProject -> UiR.string.error_not_a_project
                        ProjectImportResult.TooNew -> UiR.string.error_project_too_new
                        is ProjectImportResult.NoSpace -> UiR.string.error_storage_full_import
                        else -> UiR.string.error_project_file_open
                    },
                )
            }
            refresh()
        }
    }

    fun dismissMessage() { _ui.update { it.copy(messageRes = null) } }

    fun dismissRecovery() {
        crash.clearCrash()
        crash.markSessionClosed()
        ExportCoordinator.consumeOutcome()
        _ui.update { it.copy(crash = null, unfinishedProject = null, exportInterrupted = false) }
    }

    fun crashReportText(): String? = crash.reportText()
}
