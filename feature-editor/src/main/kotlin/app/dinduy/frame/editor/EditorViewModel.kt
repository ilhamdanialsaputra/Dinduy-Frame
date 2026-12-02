package app.dinduy.frame.editor

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.dinduy.frame.engine.AppSettings
import app.dinduy.frame.engine.Autosaver
import app.dinduy.frame.engine.CrashRecovery
import app.dinduy.frame.engine.ExportCoordinator
import app.dinduy.frame.engine.ExportSettings
import app.dinduy.frame.engine.FontProvider
import app.dinduy.frame.engine.FrameLog
import app.dinduy.frame.engine.ImportResult
import app.dinduy.frame.engine.LayerFactory
import app.dinduy.frame.engine.LoadOutcome
import app.dinduy.frame.engine.MediaInfo
import app.dinduy.frame.engine.MediaKind
import app.dinduy.frame.engine.MediaProbe
import app.dinduy.frame.engine.PerformanceProfile
import app.dinduy.frame.engine.PreviewEngine
import app.dinduy.frame.engine.ProbeFailure
import app.dinduy.frame.engine.ProbeResult
import app.dinduy.frame.engine.ProjectMediaStore
import app.dinduy.frame.engine.ProjectRepository
import app.dinduy.frame.engine.SafeHandler
import app.dinduy.frame.engine.SaveResult
import app.dinduy.frame.engine.TextRenderer
import app.dinduy.frame.engine.ThumbnailProvider
import app.dinduy.frame.engine.UriResolver
import app.dinduy.frame.engine.VoiceRecorder
import app.dinduy.frame.engine.WaveformExtractor
import app.dinduy.frame.model.ArgbColor
import app.dinduy.frame.model.AudioRole
import app.dinduy.frame.model.CanvasPreset
import app.dinduy.frame.model.CanvasSpec
import app.dinduy.frame.model.Commands
import app.dinduy.frame.model.Easing
import app.dinduy.frame.model.KEY_TOLERANCE_US
import app.dinduy.frame.model.Layer
import app.dinduy.frame.model.LayerContent
import app.dinduy.frame.model.LayerProperties
import app.dinduy.frame.model.Marker
import app.dinduy.frame.model.MotionRecorder
import app.dinduy.frame.model.MotionSample
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.ProjectHistory
import app.dinduy.frame.model.ProjectOps
import app.dinduy.frame.model.PropKey
import app.dinduy.frame.model.QuickAnimate
import app.dinduy.frame.model.QuickAnimation
import app.dinduy.frame.model.ShapeKind
import app.dinduy.frame.model.TimeUs
import app.dinduy.frame.model.Vec2
import app.dinduy.frame.model.constant
import app.dinduy.frame.model.frameDurationUs
import app.dinduy.frame.model.resolve
import app.dinduy.frame.model.snapToFrame
import app.dinduy.frame.timeline.TimelineActions
import app.dinduy.frame.timeline.TimelineMedia
import app.dinduy.frame.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min

/**
 * Brain of the editor screen. Owns the undo history, the preview engine, autosave and every user action.
 * Every change to the project is a [app.dinduy.frame.model.Command]; gestures are wrapped in begin/commit
 * so one drag is one undo step.
 */
class EditorViewModel(
    private val appCtx: Application,
    private val saved: SavedStateHandle,
    val projectId: String,
    val settings: AppSettings,
) : AndroidViewModel(appCtx) {

    private val repo = ProjectRepository(appCtx)
    private val mediaStore = ProjectMediaStore(appCtx)
    private val probe = MediaProbe(appCtx)
    private val crash = CrashRecovery.get(appCtx)
    private val resolver = UriResolver.forProject(appCtx, projectId)

    val history = ProjectHistory(Project(name = ""))
    private val _ui = MutableStateFlow(
        EditorUiState(
            selection = saved.get<ArrayList<String>>(KEY_SELECTION)?.toSet() ?: emptySet(),
            panel = saved.get<String>(KEY_PANEL)?.let { runCatching { Panel.valueOf(it) }.getOrNull() } ?: Panel.NONE,
        ),
    )
    val ui: StateFlow<EditorUiState> = _ui.asStateFlow()

    private val _preview = MutableStateFlow<PreviewEngine?>(null)
    val preview: StateFlow<PreviewEngine?> = _preview.asStateFlow()

    private var autosaver: Autosaver? = null
    private var thumbs: ThumbnailProvider? = null
    private var waves: WaveformExtractor? = null
    private var voice: VoiceRecorder? = null
    private var suggestionJob: Job? = null
    private var voiceJob: Job? = null
    private var voiceStartUs = 0L
    private var keyframeClip: app.dinduy.frame.model.KeyframeClip? = null
    private val measurer by lazy { TextRenderer(FontProvider(appCtx, resolver)) }

    val project: StateFlow<Project> get() = history.project
    val timelineMedia: TimelineMedia = MediaBridge()

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            ExportCoordinator.state.collect { s ->
                _ui.update { u ->
                    val out = s.outcome
                    u.copy(
                        export = ExportUiState(
                            running = s.running, progress = s.progress,
                            resultName = (out as? app.dinduy.frame.engine.ExportOutcome.Success)?.displayName,
                            resultUri = (out as? app.dinduy.frame.engine.ExportOutcome.Success)?.uri?.toString(),
                            resultMime = (out as? app.dinduy.frame.engine.ExportOutcome.Success)?.mimeType,
                            errorRes = (out as? app.dinduy.frame.engine.ExportOutcome.Failure)?.let { exportErrorRes(it.error) },
                        ),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ loading

    private suspend fun load() {
        when (val r = repo.load(projectId)) {
            is LoadOutcome.Loaded -> {
                history.reset(r.project)
                _ui.update { it.copy(repairedCount = r.repairs.size, recoveredFrom = if (r.source.name == "CURRENT") null else r.source.name) }
                startSession(r.project)
            }
            is LoadOutcome.Failed -> {
                val emergency = crash.emergencySnapshot(projectId)
                if (emergency != null) {
                    history.reset(emergency)
                    _ui.update { it.copy(recoveredFrom = "EMERGENCY") }
                    startSession(emergency)
                } else _ui.update { it.copy(phase = EditorPhase.FAILED, failure = r.reason) }
            }
        }
    }

    private fun startSession(p: Project) {
        crash.markSessionOpen(projectId)
        crash.track(p)
        val profile = PerformanceProfile.resolve(appCtx, settings.values.value.performanceMode)
        val engine = PreviewEngine(appCtx, viewModelScope, p, profile)
        saved.get<Long>(KEY_POSITION)?.let { engine.seekTo(it) }
        _preview.value = engine
        thumbs = ThumbnailProvider(appCtx, resolver)
        waves = WaveformExtractor(appCtx, resolver)
        val saver = Autosaver(viewModelScope, repo, history.project, onResult = ::onSaveResult)
        saver.markSaved(p)
        saver.start()
        autosaver = saver
        _ui.update { it.copy(phase = EditorPhase.READY) }
        ensureProxies(p)
        viewModelScope.launch {
            history.project.collect { proj ->
                engine.setProject(proj)
                crash.track(proj)
                val valid = _ui.value.selection.filter { proj.findLayer(it) != null }.toSet()
                if (valid.size != _ui.value.selection.size) _ui.update { it.copy(selection = valid) }
            }
        }
        viewModelScope.launch {
            history.stackVersion.collect { _ui.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) } }
        }
        viewModelScope.launch {
            settings.values.collect { v -> engine.setPerformance(PerformanceProfile.resolve(appCtx, v.performanceMode)) }
        }
        // Keep the playhead in saved state for process death.
        viewModelScope.launch {
            while (isActive) { saved[KEY_POSITION] = engine.positionUs(); delay(1500) }
        }
    }

    private fun onSaveResult(r: SaveResult) {
        when (r) {
            SaveResult.Ok -> Unit
            is SaveResult.NoSpace -> toast(UiR.string.error_storage_full_save, actionRes = UiR.string.action_retry) { viewModelScope.launch { autosaver?.flush() } }
            is SaveResult.Failed -> toast(UiR.string.error_save_failed, actionRes = UiR.string.action_retry) { viewModelScope.launch { autosaver?.flush() } }
        }
    }

    fun flushNow() { viewModelScope.launch { autosaver?.flush() } }

    /** Called when the user leaves the editor. Saves synchronously and marks the session as cleanly closed. */
    fun closeEditor() {
        runBlocking(Dispatchers.IO) { autosaver?.flush() }
        crash.markSessionClosed()
        crash.track(null)
    }

    override fun onCleared() {
        runCatching { runBlocking(Dispatchers.IO) { autosaver?.flush() } }
        crash.markSessionClosed()
        crash.track(null)
        voice?.cancel()
        _preview.value?.release()
        thumbs?.close()
        super.onCleared()
    }

    // ------------------------------------------------------------------ small helpers

    private val current: Project get() = history.current
    private val engine: PreviewEngine? get() = _preview.value

    fun positionUs(): TimeUs = engine?.positionUs() ?: 0L

    private fun fps() = current.canvas.fps

    fun toast(textRes: Int, args: List<Any> = emptyList(), actionRes: Int? = null, action: (() -> Unit)? = null) {
        _ui.update { it.copy(message = UiMessage(textRes, args, actionRes, action)) }
    }

    fun dismissMessage() { _ui.update { it.copy(message = null) } }

    private fun containerStartOf(p: Project, id: String): TimeUs {
        fun walk(list: List<Layer>, base: TimeUs): TimeUs? {
            for (l in list) {
                if (l.id == id) return base
                (l.content as? LayerContent.Group)?.let { g -> walk(g.children, base + l.startUs)?.let { return it } }
            }
            return null
        }
        return walk(p.layers, 0L) ?: 0L
    }

    /** Project time at which the layer's own time 0 occurs. */
    fun absoluteStartOf(layer: Layer): TimeUs = containerStartOf(current, layer.id) + layer.startUs

    val selectedLayers: List<Layer> get() = _ui.value.selection.mapNotNull { current.findLayer(it) }

    val primaryLayer: Layer? get() = selectedLayers.firstOrNull()

    // ------------------------------------------------------------------ selection and panels

    fun select(id: String, additive: Boolean = false) {
        _ui.update {
            val sel = if (additive) (if (id in it.selection) it.selection - id else it.selection + id) else setOf(id)
            it.copy(selection = sel, keyframeSelection = emptySet())
        }
        saved[KEY_SELECTION] = ArrayList(_ui.value.selection)
    }

    fun clearSelection() {
        _ui.update { it.copy(selection = emptySet(), keyframeSelection = emptySet(), panel = if (it.panel == Panel.NONE || it.panel == Panel.ADD || it.panel == Panel.LAYERS || it.panel == Panel.PROJECT || it.panel == Panel.EXPORT) it.panel else Panel.NONE) }
        saved[KEY_SELECTION] = ArrayList<String>()
    }

    fun selectAll() { _ui.update { it.copy(selection = current.layers.map { l -> l.id }.toSet()) } }

    fun setMultiSelect(on: Boolean) { _ui.update { it.copy(multiSelect = on) } }

    fun openPanel(p: Panel) { _ui.update { it.copy(panel = p) }; saved[KEY_PANEL] = p.name }

    fun closePanel() = openPanel(Panel.NONE)

    fun openColorPicker(target: ColorTarget) { _ui.update { it.copy(panel = Panel.COLOR, colorTarget = target) } }

    fun toggleGroupRows(id: String) { _ui.update { it.copy(expandedGroups = if (id in it.expandedGroups) it.expandedGroups - id else it.expandedGroups + id) } }

    fun toggleMotionRows(id: String) { _ui.update { it.copy(expandedMotion = if (id in it.expandedMotion) it.expandedMotion - id else it.expandedMotion + id) } }

    fun setPeek(on: Boolean) { _ui.update { it.copy(peekTimeline = on) } }

    fun setOnion(on: Boolean) { _ui.update { it.copy(showOnion = on) } }

    fun setCanvasView(zoom: Float, pan: Vec2) { _ui.update { it.copy(canvasZoom = zoom, canvasPan = pan) } }

    fun resetCanvasView() = setCanvasView(1f, Vec2.ZERO)

    // ------------------------------------------------------------------ transport

    fun seekTo(us: TimeUs) {
        val e = engine ?: return
        e.seekTo(snapToFrame(us.coerceIn(0L, current.durationUs), fps()))
    }

    fun togglePlay() { engine?.togglePlay() }

    fun stepFrames(n: Int) { engine?.stepFrames(n) }

    fun seekToStart() = seekTo(0L)

    fun seekToEnd() = seekTo(current.durationUs)

    /** Jumps to the previous or next Motion point of the selected layer (or any layer edge when nothing is selected). */
    fun seekToKeyframe(next: Boolean) {
        val layer = primaryLayer
        val base = layer?.let { absoluteStartOf(it) } ?: 0L
        val times = if (layer != null) layer.keyframeTimes().map { base + it } else emptyList()
        val pos = positionUs()
        val target = if (next) times.firstOrNull { it > pos + 1000 } else times.lastOrNull { it < pos - 1000 }
        if (target != null) seekTo(target) else toast(UiR.string.msg_no_more_motion_points)
    }

    // ------------------------------------------------------------------ undo / redo

    fun undo() { history.undo(); announceUndo(true) }
    fun redo() { history.redo(); announceUndo(false) }
    private fun announceUndo(undo: Boolean) { _ui.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) } }

    // ------------------------------------------------------------------ generic edit plumbing

    fun beginEdit(label: String) { history.beginGesture(label) }
    fun endEdit() { history.commitGesture() }

    /** Applies [f] to the selected layers (or [ids]). [f] receives the layer and the playhead in LAYER-LOCAL time. */
    fun editLayers(label: String, ids: Set<String> = _ui.value.selection, f: (Layer, TimeUs) -> Layer) {
        if (ids.isEmpty()) return
        val p = current
        val t = positionUs()
        val offsets = ids.associateWith { containerStartOf(p, it) }
        val cmd = Commands.UpdateLayers(ids, label) { l -> f(l, t - (offsets[l.id] ?: 0L) - l.startUs) }
        if (history.inGesture) history.updateFromStart(cmd) else history.execute(cmd)
        // An edit that changed nothing on a layer whose property is animated but has no point at the playhead was ignored on
        // purpose (no automatic Motion points). Tell the person how to proceed, at most once every couple of seconds.
        if (current == p) maybeHintLocked(p, ids, t, offsets)
    }

    private var lastLockedHintMs = 0L

    private fun maybeHintLocked(p: Project, ids: Set<String>, t: TimeUs, offsets: Map<String, TimeUs>) {
        val locked = ids.mapNotNull { p.findLayer(it) }.any { l ->
            val local = t - (offsets[l.id] ?: 0L) - l.startUs
            LayerProperties.tracks(l).any { tr -> tr.keyframes.none { kotlin.math.abs(it.timeUs - local) <= KEY_TOLERANCE_US } }
        }
        val now = System.currentTimeMillis()
        if (!locked || now - lastLockedHintMs < 2500) return
        lastLockedHintMs = now
        toast(UiR.string.msg_motion_locked, emptyList(), UiR.string.action_add_point) { toggleKeyframeHere(forceAdd = true) }
    }

    /** Edits never create Motion points by themselves any more: points come only from the + buttons. */
    val forceKey: Boolean get() = false

    fun run(command: app.dinduy.frame.model.Command) { history.execute(command) }

    // ------------------------------------------------------------------ proxy (Media3 Transformer)

    private val proxyStore by lazy { app.dinduy.frame.engine.ProxyStore(appCtx, projectId) }

    /** Membuat proxy ringan di latar belakang supaya preview video besar tetap mulus. Gagal = tetap pakai video asli. */
    private fun scheduleProxy(uri: String, file: java.io.File, info: app.dinduy.frame.engine.MediaInfo) {
        viewModelScope.launch {
            toast(UiR.string.proxy_creating)
            proxyStore.generate(uri, file, info.width, info.height, info.durationUs)
        }
    }

    /** Proyek lama / video yang belum punya proxy dibuatkan satu per satu di latar belakang saat editor dibuka. */
    private fun ensureProxies(p: Project) {
        viewModelScope.launch {
            val tried = HashSet<String>()
            for (l in p.allLayers()) {
                val c = l.content as? LayerContent.Video ?: continue
                if (maxOf(c.sourceWidth, c.sourceHeight) <= 1280) continue
                if (!c.uri.startsWith(UriResolver.PROJECT_SCHEME) || !tried.add(c.uri)) continue
                if (proxyStore.lookup(c.uri) != null) continue
                val f = java.io.File(mediaStore.mediaDir(projectId), java.io.File(c.uri.removePrefix(UriResolver.PROJECT_SCHEME)).name)
                if (f.exists()) proxyStore.generate(c.uri, f, c.sourceWidth, c.sourceHeight, c.sourceDurationUs)
            }
        }
    }

    // ------------------------------------------------------------------ AI offline (ONNX Runtime)

    private val ai by lazy { app.dinduy.frame.engine.AiCutout(appCtx) }

    /** Menghapus latar gambar dengan model ONNX lokal. [onNeedModel] dipanggil bila model belum ada (UI membuka pemilih file). */
    fun cutoutBackground(layerId: String, onNeedModel: () -> Unit) {
        val layer = current.findLayer(layerId) ?: return
        val content = layer.content as? LayerContent.Image ?: return
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { ai.hasModel() }) { onNeedModel(); return@launch }
            toast(UiR.string.ai_cutout_busy)
            val newUri = withContext(Dispatchers.Default + SafeHandler) {
                try { ai.cutoutToProject(content.uri, resolver, mediaStore.mediaDir(projectId)) } catch (t: Throwable) {
                    FrameLog.e("ai", "cutout failed", t)
                    null
                }
            }
            if (newUri == null) { toast(UiR.string.ai_cutout_fail); return@launch }
            editLayers("ai_cutout", setOf(layerId)) { l, _ ->
                val c = l.content
                if (c is LayerContent.Image) l.copy(content = c.copy(uri = newUri)) else l
            }
            toast(UiR.string.ai_cutout_done)
            flushNow()
        }
    }

    fun importAiModel(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { ai.importModel(uri) }
            toast(if (ok) UiR.string.ai_cutout_done else UiR.string.ai_cutout_fail)
        }
    }

    // ------------------------------------------------------------------ importing

    fun importMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            var failed = 0
            var cursor = positionUs()
            var firstNew: String? = null
            val newIds = ArrayList<String>()
            for ((i, u) in uris.withIndex()) {
                _ui.update { it.copy(importing = ImportProgress(i, uris.size, 0f)) }
                val probed = withContext(Dispatchers.IO) { probe.probe(u) }
                if (probed is ProbeResult.Failed) { failed++; reportProbeFailure(probed.reason); continue }
                val info = (probed as ProbeResult.Ok).info
                val imported = withContext(Dispatchers.IO) {
                    mediaStore.importUri(projectId, u, isCancelled = { !isActive }) { f -> _ui.update { s -> s.copy(importing = ImportProgress(i, uris.size, f)) } }
                }
                when (imported) {
                    is ImportResult.Ok -> {
                        var canvas = current.canvas
                        val firstVisual = current.layers.none { it.content.isVisual } && info.kind != MediaKind.AUDIO && newIds.isEmpty()
                        val cmds = ArrayList<app.dinduy.frame.model.Command>()
                        if (firstVisual) {
                            canvas = bestCanvas(info, canvas)
                            if (canvas != current.canvas) cmds += Commands.SetCanvas(canvas)
                        }
                        val layer = LayerFactory.fromMedia(canvas, imported.uri, info, cursor)
                        cmds += Commands.AddLayer(layer)
                        history.execute(Commands.Batch("import", cmds))
                        newIds += layer.id
                        if (info.kind == MediaKind.VIDEO && maxOf(info.width, info.height) > 1280) scheduleProxy(imported.uri, imported.file, info)
                        if (firstNew == null) firstNew = layer.id
                        cursor = layer.endUs
                    }
                    is ImportResult.NotEnoughSpace -> { failed++; toast(UiR.string.error_storage_full_import); break }
                    ImportResult.Cancelled -> break
                    is ImportResult.Failed -> { failed++; toast(UiR.string.error_import_failed, actionRes = UiR.string.action_retry) { importMedia(listOf(u)) } }
                }
            }
            _ui.update { it.copy(importing = null) }
            if (newIds.isNotEmpty()) {
                _ui.update { it.copy(selection = newIds.toSet()) }
                val visual = newIds.mapNotNull { current.findLayer(it) }.filter { it.content.isVisual }
                if (visual.isNotEmpty()) suggest(SuggestionKind.FIT_TO_CANVAS, visual.map { it.id }.toSet())
                flushNow()
            }
            if (failed > 0 && newIds.isEmpty()) Unit
        }
    }

    private fun reportProbeFailure(reason: ProbeFailure) {
        toast(
            when (reason) {
                ProbeFailure.UNREADABLE -> UiR.string.error_file_unreadable
                ProbeFailure.UNSUPPORTED -> UiR.string.error_file_unsupported
                ProbeFailure.EMPTY -> UiR.string.error_file_empty
                ProbeFailure.NO_PERMISSION -> UiR.string.error_file_permission
            },
        )
    }

    private fun bestCanvas(info: MediaInfo, now: CanvasSpec): CanvasSpec {
        if (info.width <= 0 || info.height <= 0) return now
        val aspect = info.width.toFloat() / info.height
        val preset = CanvasPreset.entries.minByOrNull { abs(it.width.toFloat() / it.height - aspect) } ?: return now
        return preset.toCanvas(fps = now.fps, background = now.background)
    }

    // ------------------------------------------------------------------ adding layers

    private fun placeAtPlayhead(layer: Layer): Layer = layer.copy(startUs = positionUs())

    fun addShape(kind: ShapeKind) {
        val l = LayerFactory.shape(current.canvas, kind, positionUs())
        history.execute(Commands.AddLayer(l))
        _ui.update { it.copy(selection = setOf(l.id), panel = Panel.NONE) }
    }

    fun addText(text: String) {
        val base = LayerFactory.text(current.canvas, null, text, positionUs())
        val l = refitText(base)
        history.execute(Commands.AddLayer(l))
        _ui.update { it.copy(selection = setOf(l.id), panel = Panel.TEXT) }
    }

    fun addAdjustment() {
        val dur = maxOf(3_000_000L, current.durationUs - positionUs())
        val l = LayerFactory.adjustment(current.canvas, positionUs(), dur)
        history.execute(Commands.AddLayer(l))
        _ui.update { it.copy(selection = setOf(l.id), panel = Panel.EFFECTS) }
    }

    /** Re-measures a text layer's box after its text, font or width changed. */
    fun refitText(layer: Layer): Layer {
        val c = layer.content as? LayerContent.Text ?: return layer
        val h = measurer.measureHeight(c.spec.resolve(0L), layer.size.x)
        return if (h == layer.size.y) layer else layer.copy(size = Vec2(layer.size.x, h))
    }

    fun editText(label: String = "edit_text", f: (app.dinduy.frame.model.TextSpec) -> app.dinduy.frame.model.TextSpec) {
        editLayers(label) { l, _ ->
            val c = l.content as? LayerContent.Text ?: return@editLayers l
            val updated = l.copy(content = LayerContent.Text(f(c.spec)))
            refitText(updated).let { r -> if (c.spec.text != (r.content as LayerContent.Text).spec.text) r.copy(name = (r.content as LayerContent.Text).spec.text.take(24).ifBlank { r.name }) else r }
        }
    }

    // ------------------------------------------------------------------ structural edits

    fun deleteSelection(ripple: Boolean = false) {
        val ids = _ui.value.selection
        if (ids.isEmpty()) return
        history.execute(if (ripple) Commands.RippleDelete(ids) else Commands.RemoveLayers(ids))
        _ui.update { it.copy(selection = emptySet()) }
        toast(UiR.string.msg_layers_deleted, listOf(ids.size), UiR.string.action_undo) { undo() }
    }

    fun duplicateSelection() {
        val ids = _ui.value.selection
        if (ids.isEmpty()) return
        val before = current.allLayers().map { it.id }.toSet()
        history.execute(Commands.Duplicate(ids))
        val added = current.allLayers().map { it.id }.filter { it !in before }.toSet()
        if (added.isNotEmpty()) _ui.update { it.copy(selection = added) }
    }

    /** Splits the selected layers (or every layer under the playhead when nothing is selected) at the playhead. */
    fun splitAtPlayhead() {
        val t = positionUs()
        val p = current
        val targets = if (_ui.value.selection.isNotEmpty()) selectedLayers else p.layers.filter { it.isActiveAt(t) && it.content.isVisual }.takeLast(1) + p.layers.filter { it.isActiveAt(t) && !it.content.isVisual }
        val usable = targets.filter { val local = t - containerStartOf(p, it.id) - it.startUs; local > Layer.MIN_LAYER_US && it.durationUs - local > Layer.MIN_LAYER_US && !it.locked }
        if (usable.isEmpty()) { toast(UiR.string.msg_nothing_to_split); return }
        val cmds = usable.map { Commands.SplitLayer(it.id, t - containerStartOf(p, it.id)) }
        val beforeIds = p.allLayers().map { it.id }.toSet()
        history.execute(Commands.Batch("split", cmds))
        val rights = current.allLayers().map { it.id }.filter { it !in beforeIds }.toSet()
    }

    fun groupSelection() {
        val ids = _ui.value.selection
        if (ids.isEmpty()) return
        val (proj, gid) = ProjectOps.groupLayers(current, ids, appCtx.getString(UiR.string.layer_group_default))
        if (gid == null) { toast(UiR.string.msg_cannot_group); return }
        history.execute(Commands.Replace(proj, "group"))
        _ui.update { it.copy(selection = setOf(gid)) }
    }

    fun ungroupSelection() {
        val g = primaryLayer ?: return
        if (g.content !is LayerContent.Group) return
        val (proj, ids) = ProjectOps.ungroup(current, g.id)
        history.execute(Commands.Replace(proj, "ungroup"))
        _ui.update { it.copy(selection = ids.toSet()) }
    }

    fun reorder(delta: Int) { primaryLayer?.let { history.execute(Commands.Reorder(it.id, delta)) } }
    fun bringToFront() { primaryLayer?.let { history.execute(Commands.BringToFront(it.id)) } }
    fun sendToBack() { primaryLayer?.let { history.execute(Commands.SendToBack(it.id)) } }

    fun toggleLock() { val ids = _ui.value.selection; val lock = selectedLayers.any { !it.locked }; editLayers("lock", ids) { l, _ -> l.copy(locked = lock) } }
    fun toggleHidden() { val hide = selectedLayers.any { !it.hidden }; editLayers("hide") { l, _ -> l.copy(hidden = hide) } }
    fun toggleSolo() { val solo = selectedLayers.any { !it.solo }; editLayers("solo") { l, _ -> l.copy(solo = solo) } }
    fun rename(id: String, name: String) { editLayers("rename", setOf(id)) { l, _ -> l.copy(name = name.ifBlank { l.name }) } }
    fun setParent(id: String, parentId: String?) { history.execute(Commands.SetParent(id, parentId, positionUs())) }

    fun toggleLockOf(id: String) { editLayers("lock", setOf(id)) { l, _ -> l.copy(locked = !l.locked) } }
    fun toggleHiddenOf(id: String) { editLayers("hide", setOf(id)) { l, _ -> l.copy(hidden = !l.hidden) } }
    fun toggleSoloOf(id: String) { editLayers("solo", setOf(id)) { l, _ -> l.copy(solo = !l.solo) } }
    fun duplicateOf(id: String) { _ui.update { it.copy(selection = setOf(id)) }; duplicateSelection() }
    fun deleteOf(id: String) { _ui.update { it.copy(selection = setOf(id)) }; deleteSelection() }
    fun moveOf(id: String, delta: Int) { history.execute(Commands.Reorder(id, delta)) }

    // ------------------------------------------------------------------ time and speed

    fun setSpeed(speed: Float) { primaryLayer?.let { history.execute(Commands.SetSpeed(it.id, speed)) } }
    fun setReverse(on: Boolean) { primaryLayer?.let { history.execute(Commands.SetReverse(it.id, on)) } }
    fun setLoop(on: Boolean) { primaryLayer?.let { history.execute(Commands.SetLoop(it.id, on)) } }

    fun freezeFrame() {
        val l = primaryLayer ?: return
        val t = positionUs() - containerStartOf(current, l.id)
        history.execute(Commands.FreezeFrame(l.id, t, 2_000_000L))
    }

    fun extractAudio() {
        val l = primaryLayer ?: return
        val c = l.content as? LayerContent.Video ?: return
        if (!c.hasAudio) { toast(UiR.string.msg_video_has_no_audio); return }
        val audio = LayerFactory.extractedAudio(l, c)
        history.execute(Commands.Batch("extract_audio", listOf(
            Commands.UpdateLayer(l.id, "mute") { it.copy(content = c.copy(audio = c.audio.copy(muted = true))) },
            Commands.AddLayer(audio, null, null),
        )))
    }

    // ------------------------------------------------------------------ motion

    /**
     * The big "+" (diamond) button: adds a Motion point at the playhead for every standard property of each selected layer
     * (position, size, rotation, transparency, and volume for sound), or removes them when they are already there.
     * [forceAdd] never removes (used by the "Add point" action of the hint).
     */
    fun toggleKeyframeHere(forceAdd: Boolean = false) {
        val ids = _ui.value.selection
        if (ids.isEmpty()) { toast(UiR.string.msg_select_layer_first); return }
        editLayers("motion_point") { l, local ->
            val t = local.coerceIn(0L, l.durationUs)
            if (forceAdd) LayerProperties.standardKeys(l).fold(l) { acc, k -> LayerProperties.addKeyframe(acc, k, t) }
            else LayerProperties.toggleStandardKeyframes(l, t)
        }
    }

    fun addMotionPoint() = toggleKeyframeHere(forceAdd = true)

    /** Mutes or unmutes the selected clips that have sound (the pin on the left of the timeline). */
    fun toggleMuteSelection() {
        val layers = selectedLayers.filter { it.content.hasSound }
        if (layers.isEmpty()) { toast(UiR.string.msg_select_layer_first); return }
        val mute = layers.any { l -> when (val c = l.content) { is LayerContent.Video -> !c.audio.muted; is LayerContent.Audio -> !c.audio.muted; else -> false } }
        editLayers("mute", layers.map { it.id }.toSet()) { l, _ ->
            when (val c = l.content) {
                is LayerContent.Video -> l.copy(content = c.copy(audio = c.audio.copy(muted = mute)))
                is LayerContent.Audio -> l.copy(content = c.copy(audio = c.audio.copy(muted = mute)))
                else -> l
            }
        }
    }

    /** The "+" diamond next to one property: add or remove that property's point at the playhead. */
    fun toggleKeyframe(key: PropKey, effectId: String? = null) {
        editLayers("motion_point") { l, local -> LayerProperties.toggleKeyframe(l, key, local.coerceIn(0L, l.durationUs), effectId) }
    }

    // ---- curve of the segment (the gap between two points) under the playhead, like CapCut / Alight Motion ----

    private fun segmentOf(l: Layer, local: TimeUs): Pair<TimeUs, TimeUs>? {
        val ts = l.keyframeTimes().distinct().sorted()
        val start = ts.lastOrNull { it <= local + KEY_TOLERANCE_US } ?: return null
        val end = ts.firstOrNull { it > start + KEY_TOLERANCE_US } ?: return null
        return start to end
    }

    /** True when the playhead is inside a gap that has a point on both sides. */
    fun hasSegmentAtPlayhead(positionUs: TimeUs = positionUs()): Boolean {
        val l = primaryLayer ?: return false
        return segmentOf(l, positionUs - absoluteStartOf(l)) != null
    }

    /** The curve of that gap (taken from the first property that has a point where the gap starts). */
    fun segmentEasing(positionUs: TimeUs = positionUs()): Easing? {
        val l = primaryLayer ?: return null
        val (start, _) = segmentOf(l, positionUs - absoluteStartOf(l)) ?: return null
        return LayerProperties.tracks(l).flatMap { it.keyframes }.firstOrNull { kotlin.math.abs(it.timeUs - start) <= KEY_TOLERANCE_US }?.easing
    }

    /** Sets the curve of the gap under the playhead for EVERY animated property of the layer (position, size, opacity, volume...). */
    fun setSegmentEasing(easing: Easing) {
        val l = primaryLayer ?: return
        val (start, _) = segmentOf(l, positionUs() - absoluteStartOf(l)) ?: return
        val ids = LayerProperties.tracks(l).flatMap { t -> t.keyframes.filter { kotlin.math.abs(it.timeUs - start) <= KEY_TOLERANCE_US }.map { it.id } }.toSet()
        if (ids.isEmpty()) return
        editLayers("curve", setOf(l.id)) { layer, _ -> LayerProperties.setEasing(layer, ids, easing) }
    }

    /** State of a property's points at the playhead for the primary layer (drives the diamond icons). */
    fun keyStatus(key: PropKey, effectId: String? = null, positionUs: TimeUs = positionUs()): LayerProperties.KeyStatus {
        val l = primaryLayer ?: return LayerProperties.KeyStatus.NONE
        return LayerProperties.statusOf(l, key, positionUs - absoluteStartOf(l), effectId)
    }

    /** Status of the whole "standard" set for the primary layer: HERE if any standard property has a point at the playhead. */
    fun standardKeyStatus(positionUs: TimeUs = positionUs()): LayerProperties.KeyStatus {
        val l = primaryLayer ?: return LayerProperties.KeyStatus.NONE
        val local = positionUs - absoluteStartOf(l)
        val keys = LayerProperties.standardKeys(l)
        return when {
            keys.any { LayerProperties.statusOf(l, it, local) == LayerProperties.KeyStatus.HERE } -> LayerProperties.KeyStatus.HERE
            keys.any { LayerProperties.statusOf(l, it, local) == LayerProperties.KeyStatus.ANIMATED } -> LayerProperties.KeyStatus.ANIMATED
            else -> LayerProperties.KeyStatus.NONE
        }
    }

    fun quickAnimate(a: QuickAnimation) {
        val canvas = current.canvas
        editLayers("quick_animate") { l, _ -> QuickAnimate.apply(l, a, canvas) }
    }

    fun clearAnimation() { editLayers("clear_animation") { l, local -> LayerProperties.flattenAll(l, local.coerceIn(0L, l.durationUs)) } }

    fun setKeyframeEasing(easing: Easing) {
        val ids = _ui.value.keyframeSelection
        val layer = primaryLayer ?: return
        if (ids.isEmpty()) return
        editLayers("motion_style", setOf(layer.id)) { l, _ -> LayerProperties.setEasing(l, ids, easing) }
    }

    fun deleteSelectedKeyframes() {
        val ids = _ui.value.keyframeSelection
        val layer = primaryLayer ?: return
        if (ids.isEmpty()) return
        editLayers("delete_motion_points", setOf(layer.id)) { l, _ -> LayerProperties.deleteKeyframes(l, ids) }
        _ui.update { it.copy(keyframeSelection = emptySet()) }
    }

    fun copyKeyframes() {
        val layer = primaryLayer ?: return
        keyframeClip = LayerProperties.copyKeyframes(layer, _ui.value.keyframeSelection)
        if (keyframeClip == null) toast(UiR.string.msg_select_motion_points)
    }

    fun pasteKeyframes() {
        val clip = keyframeClip ?: run { toast(UiR.string.msg_nothing_to_paste); return }
        editLayers("paste_motion_points") { l, local -> LayerProperties.pasteKeyframes(l, clip, local.coerceAtLeast(0L)) }
    }

    /** First selected keyframe's easing, for showing the current Motion style. */
    fun selectedKeyframeEasing(): Easing? {
        val layer = primaryLayer ?: return null
        val ids = _ui.value.keyframeSelection
        return app.dinduy.frame.model.LayerProperties.tracks(layer).flatMap { it.keyframes }.firstOrNull { it.id in ids }?.easing
    }

    fun selectKeyframe(layerId: String, id: String, additive: Boolean) {
        _ui.update {
            val ks = if (additive) (if (id in it.keyframeSelection) it.keyframeSelection - id else it.keyframeSelection + id) else setOf(id)
            it.copy(keyframeSelection = ks, selection = setOf(layerId))
        }
    }

    // ------------------------------------------------------------------ Record Motion

    private val recorded = ArrayList<MotionSample>()
    private var recordStartLayer: Layer? = null

    fun startRecordMotion() {
        val layer = primaryLayer ?: run { toast(UiR.string.msg_select_layer_first); return }
        if (layer.locked) { toast(UiR.string.msg_layer_locked); return }
        val e = engine ?: return
        recorded.clear()
        val local = positionUs() - absoluteStartOf(layer)
        recordStartLayer = layer
        recorded += MotionSample(
            positionUs(),
            layer.transform.position.valueAt(local, app.dinduy.frame.model.Vec2Space),
            layer.transform.scale.valueAt(local, app.dinduy.frame.model.Vec2Space),
            layer.transform.rotation.valueAt(local, app.dinduy.frame.model.FloatSpace),
        )
        history.beginGesture("record_motion")
        _ui.update { it.copy(recordMotion = RecordMotionState(true, layer.id, positionUs()), panel = Panel.NONE) }
        e.play()
    }

    /** Called by the canvas for every pointer update while recording. Null channels were not touched. */
    fun recordSample(position: Vec2?, scale: Vec2?, rotation: Float?) {
        val st = _ui.value.recordMotion
        val start = recordStartLayer ?: return
        if (!st.active) return
        recorded += MotionSample(positionUs(), position, scale, rotation)
        val abs = containerStartOf(current, start.id) + start.startUs
        val snapshot = recorded.toList()
        history.updateFromStart(Commands.UpdateLayer(start.id, "record_motion") { MotionRecorder.apply(start, snapshot, abs, 0.25f) })
    }

    fun stopRecordMotion() {
        val st = _ui.value.recordMotion
        if (!st.active) return
        engine?.pause()
        val start = recordStartLayer
        if (start != null && recorded.size >= 2) {
            val abs = containerStartOf(current, start.id) + start.startUs
            val tol = min(current.canvas.width, current.canvas.height) * 0.004f
            val snapshot = recorded.toList()
            history.updateFromStart(Commands.UpdateLayer(start.id, "record_motion") { MotionRecorder.apply(start, snapshot, abs, tol) })
        }
        history.commitGesture()
        recorded.clear()
        recordStartLayer = null
        _ui.update { it.copy(recordMotion = RecordMotionState(), panel = Panel.MOTION) }
        toast(UiR.string.msg_motion_recorded, actionRes = UiR.string.action_undo) { undo() }
    }

    // ------------------------------------------------------------------ voice-over

    fun startVoiceOver() {
        if (voice?.isRecording == true) return
        val v = VoiceRecorder(appCtx, projectId)
        if (!v.start()) { toast(UiR.string.error_mic_unavailable); return }
        voice = v
        voiceStartUs = positionUs()
        _ui.update { it.copy(voiceRecording = true, panel = Panel.NONE) }
        engine?.play()
        voiceJob = viewModelScope.launch { while (isActive) { _ui.update { s -> s.copy(voiceLevel = v.level()) }; delay(60) } }
    }

    fun stopVoiceOver() {
        val v = voice ?: return
        voiceJob?.cancel()
        engine?.pause()
        val result = v.stop()
        voice = null
        _ui.update { it.copy(voiceRecording = false, voiceLevel = 0f) }
        if (result == null) { toast(UiR.string.error_voice_empty); return }
        val (ref, file) = result
        viewModelScope.launch {
            val probed = withContext(Dispatchers.IO) { probe.probe(Uri.fromFile(file)) }
            if (probed is ProbeResult.Ok) {
                val layer = LayerFactory.audio(ref, probed.info.durationUs, appCtx.getString(UiR.string.layer_voice_over), AudioRole.VOICE_OVER, voiceStartUs, current.topTrack + 1)
                history.execute(Commands.AddLayer(layer))
                _ui.update { it.copy(selection = setOf(layer.id)) }
            } else toast(UiR.string.error_voice_empty)
        }
    }

    fun cancelVoiceOver() { voiceJob?.cancel(); voice?.cancel(); voice = null; engine?.pause(); _ui.update { it.copy(voiceRecording = false, voiceLevel = 0f) } }

    // ------------------------------------------------------------------ project settings, markers, swatches

    fun setCanvas(canvas: CanvasSpec) { history.execute(Commands.SetCanvas(canvas)) }

    fun setBackground(color: ArgbColor) { setCanvas(current.canvas.copy(background = color)) }

    fun addMarker() { history.execute(Commands.AddMarker(Marker(positionUs()))) }

    fun addSwatch(c: ArgbColor) { history.execute(Commands.AddSwatch(c)) }

    fun renameProject(name: String) { history.execute(Commands.Rename(name)) }

    // ------------------------------------------------------------------ smart suggestions

    private fun suggest(kind: SuggestionKind, ids: Set<String>) {
        suggestionJob?.cancel()
        _ui.update { it.copy(suggestion = Suggestion(kind, ids, System.nanoTime())) }
        suggestionJob = viewModelScope.launch { delay(7000); _ui.update { s -> s.copy(suggestion = null) } }
    }

    fun dismissSuggestion() { suggestionJob?.cancel(); _ui.update { it.copy(suggestion = null) } }

    fun applySuggestion() {
        val s = _ui.value.suggestion ?: return
        dismissSuggestion()
        val canvas = current.canvas
        when (s.kind) {
            SuggestionKind.FIT_TO_CANVAS -> editLayers("fit_to_canvas", s.layerIds) { l, _ ->
                val k = min(canvas.width / l.size.x, canvas.height / l.size.y)
                l.copy(transform = l.transform.copy(scale = constant(Vec2(k, k)), position = constant(canvas.center), rotation = constant(0f)))
            }
            SuggestionKind.ADD_FADE -> {
                val layers = s.layerIds.mapNotNull { current.findLayer(it) }.sortedBy { it.startUs }
                if (layers.size >= 2) {
                    val left = layers.first().id
                    val right = layers.last().id
                    editLayers("add_fade", setOf(left)) { l, _ -> QuickAnimate.apply(l, QuickAnimation.FADE_OUT, canvas, 300_000L) }
                    editLayers("add_fade", setOf(right)) { l, _ -> QuickAnimate.apply(l, QuickAnimation.FADE_IN, canvas, 300_000L) }
                }
            }
            SuggestionKind.ANIMATE_IN -> editLayers("animate_in", s.layerIds) { l, _ -> QuickAnimate.apply(l, QuickAnimation.POP_IN, canvas) }
            SuggestionKind.ADD_MUSIC_FADE -> editLayers("fade", s.layerIds) { l, _ ->
                val c = l.content
                if (c is LayerContent.Audio) l.copy(content = c.copy(audio = c.audio.copy(fadeInUs = 500_000L, fadeOutUs = 1_000_000L))) else l
            }
            SuggestionKind.SPLIT_AGAIN -> splitAtPlayhead()
        }
    }

    // ------------------------------------------------------------------ Thumb Dial

    private var dialStartPos = 0L

    fun openDial(open: Boolean) { _ui.update { it.copy(dial = it.dial.copy(open = open)) } }

    fun setDialChannel(c: DialChannel) { _ui.update { it.copy(dial = it.dial.copy(channel = c)) } }

    fun dialBegin() { dialStartPos = positionUs(); history.beginGesture("dial") }

    fun dialEnd() { history.commitGesture() }

    /** [steps] is the total number of detents turned since [dialBegin]. */
    fun dialApply(channel: DialChannel, steps: Float) {
        val canvas = current.canvas
        when (channel) {
            DialChannel.TIME -> seekTo(dialStartPos + (steps * frameDurationUs(canvas.fps)).toLong())
            else -> editLayers("dial") { l, local ->
                val t = l.transform
                when (channel) {
                    DialChannel.OPACITY -> l.copy(transform = t.copy(opacity = t.opacity.editedAt(local, (t.opacity.valueAt(local, app.dinduy.frame.model.FloatSpace) + steps * 0.01f).coerceIn(0f, 1f), forceKey)))
                    DialChannel.ROTATION -> l.copy(transform = t.copy(rotation = t.rotation.editedAt(local, t.rotation.valueAt(local, app.dinduy.frame.model.FloatSpace) + steps, forceKey)))
                    DialChannel.SCALE -> {
                        val s = t.scale.valueAt(local, app.dinduy.frame.model.Vec2Space)
                        val f = (1f + steps * 0.01f).coerceAtLeast(0.01f)
                        l.copy(transform = t.copy(scale = t.scale.editedAt(local, Vec2(s.x * f, s.y * f), forceKey)))
                    }
                    DialChannel.X -> { val p = t.position.valueAt(local, app.dinduy.frame.model.Vec2Space); l.copy(transform = t.copy(position = t.position.editedAt(local, Vec2(p.x + steps, p.y), forceKey))) }
                    DialChannel.Y -> { val p = t.position.valueAt(local, app.dinduy.frame.model.Vec2Space); l.copy(transform = t.copy(position = t.position.editedAt(local, Vec2(p.x, p.y + steps), forceKey))) }
                    DialChannel.TIME -> l
                }
            }
        }
    }

    // ------------------------------------------------------------------ export

    fun startExport(s: ExportSettings) {
        viewModelScope.launch {
            autosaver?.flush()
            if (!ExportCoordinator.submit(appCtx, current, s)) toast(UiR.string.msg_export_already_running)
        }
    }

    fun setExportShortSide(v: Int) { settings.update { it.copy(exportShortSide = v) } }

    fun cancelExport() { ExportCoordinator.cancel() }

    fun consumeExportResult() { ExportCoordinator.consumeOutcome() }

    private fun exportErrorRes(e: app.dinduy.frame.engine.ExportError): Int = when (e) {
        app.dinduy.frame.engine.ExportError.NO_SPACE -> UiR.string.error_export_no_space
        app.dinduy.frame.engine.ExportError.ENCODER_FAILED -> UiR.string.error_export_encoder
        app.dinduy.frame.engine.ExportError.VALIDATION_FAILED -> UiR.string.error_export_validation
        app.dinduy.frame.engine.ExportError.NO_AUDIO -> UiR.string.error_export_no_audio
        app.dinduy.frame.engine.ExportError.SAVE_FAILED -> UiR.string.error_export_save
        app.dinduy.frame.engine.ExportError.NO_PERMISSION -> UiR.string.error_export_permission
        app.dinduy.frame.engine.ExportError.UNKNOWN -> UiR.string.error_export_unknown
    }

    fun crashReportText(): String? = crash.reportText()

    /** Copies a font file into the project and applies it to the selected text layers. */
    fun importFont(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { mediaStore.importUri(projectId, uri) }
            if (res is ImportResult.Ok) {
                val name = res.file.name.substringBeforeLast('.').take(24)
                editText("font") { it.copy(font = app.dinduy.frame.model.FontRef.File(res.uri, name)) }
            } else toast(UiR.string.error_import_failed)
        }
    }

    // ------------------------------------------------------------------ colors

    fun setEyedropper(on: Boolean) { _ui.update { it.copy(eyedropper = on) } }

    fun selectGradientStop(i: Int) { _ui.update { it.copy(gradientStop = i) } }

    /** Applies [color] to whatever the color picker is editing. */
    fun applyColor(target: ColorTarget, color: ArgbColor) {
        val stop = _ui.value.gradientStop
        val key = forceKey
        when (target) {
            ColorTarget.BACKGROUND -> setBackground(color)
            ColorTarget.TEXT_SHADOW -> editText { s -> s.copy(shadow = (s.shadow ?: app.dinduy.frame.model.ShadowSpec()).let { sh -> sh.copy(color = constant(color)) }) }
            ColorTarget.TEXT_BACKGROUND -> editText { s -> s.copy(background = (s.background ?: app.dinduy.frame.model.TextBackgroundSpec()).copy(color = constant(color))) }
            else -> editLayers("color") { l, local ->
                val lt = local.coerceIn(0L, l.durationUs)
                FillAccess.withFill(l, target, FillAccess.withColor(FillAccess.fillOf(l, target), color, stop, lt, key))
            }
        }
    }

    /** Samples the preview image at a canvas point (eyedropper). */
    fun sampleColor(canvasX: Float, canvasY: Float, target: ColorTarget) {
        val img = engine?.frame?.value ?: return
        val c = current.canvas
        val bmp = img.bitmap
        val x = (canvasX / c.width * bmp.width).toInt().coerceIn(0, bmp.width - 1)
        val y = (canvasY / c.height * bmp.height).toInt().coerceIn(0, bmp.height - 1)
        val argb = bmp.getPixel(x, y)
        applyColor(target, ArgbColor(argb or (0xFF shl 24)))
        _ui.update { it.copy(eyedropper = false) }
    }

    fun setFillKind(target: ColorTarget, kind: String) {
        editLayers("fill_type") { l, local -> FillAccess.withFill(l, target, FillAccess.converted(FillAccess.fillOf(l, target), kind, local.coerceIn(0L, l.durationUs))) }
    }

    fun editGradient(f: (app.dinduy.frame.model.GradientValue) -> app.dinduy.frame.model.GradientValue) {
        val target = _ui.value.colorTarget
        val key = forceKey
        editLayers("gradient") { l, local ->
            val fill = FillAccess.fillOf(l, target) as? app.dinduy.frame.model.FillSpec.Gradient ?: return@editLayers l
            val lt = local.coerceIn(0L, l.durationUs)
            val g = fill.gradient.valueAt(lt, app.dinduy.frame.model.GradientSpace)
            FillAccess.withFill(l, target, app.dinduy.frame.model.FillSpec.Gradient(fill.gradient.editedAt(lt, f(g), key)))
        }
    }

    // ------------------------------------------------------------------ timeline actions

    val timelineActions = object : TimelineActions {
        override fun onSeek(timeUs: TimeUs) = seekTo(timeUs)
        override fun onSelectLayer(id: String, additive: Boolean) = select(id, additive)
        override fun onClearSelection() = clearSelection()
        override fun onBeginEdit(label: String) = beginEdit(label)
        override fun onEndEdit() = endEdit()
        override fun onMoveLayers(ids: Set<String>, deltaUs: TimeUs, laneDelta: Int) {
            history.updateFromStart(Commands.MoveLayers(ids, deltaUs, laneDelta))
        }
        override fun onTrimStart(id: String, newStartUs: TimeUs) { history.updateFromStart(Commands.TrimStart(id, newStartUs)) }
        override fun onTrimEnd(id: String, newEndUs: TimeUs) { history.updateFromStart(Commands.TrimEnd(id, newEndUs)) }
        override fun onSelectKeyframe(layerId: String, keyframeId: String, additive: Boolean) = selectKeyframe(layerId, keyframeId, additive)
        override fun onMoveKeyframes(layerId: String, ids: Set<String>, deltaUs: TimeUs) {
            history.updateFromStart(Commands.UpdateLayer(layerId, "move_motion_points") { LayerProperties.moveKeyframes(it, ids, deltaUs) })
        }
        override fun onMoveMarker(markerId: String, timeUs: TimeUs) { history.updateFromStart(Commands.MoveMarker(markerId, timeUs)) }
        override fun onToggleMotionRows(layerId: String) = toggleMotionRows(layerId)
        override fun onToggleGroup(layerId: String) = toggleGroupRows(layerId)
    }

    // ------------------------------------------------------------------ timeline media (thumbnails, waveforms)

    private inner class MediaBridge : TimelineMedia {
        private var versionState by mutableIntStateOf(0)
        private val images = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
        private val pending = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
        private val waveforms = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

        override val version: Int get() = versionState

        private fun bump() { viewModelScope.launch(Dispatchers.Main) { versionState += 1 } }

        override fun thumbnail(layer: Layer, sourceTimeUs: TimeUs): ImageBitmap? {
            val c = layer.content
            val uri = when (c) {
                is LayerContent.Video -> c.uri
                is LayerContent.Image -> c.uri
                is LayerContent.AnimatedImage -> c.uri
                else -> return null
            }
            val key = "$uri:${sourceTimeUs / 500_000L}"
            images[key]?.let { return it }
            if (pending.add(key)) {
                viewModelScope.launch(Dispatchers.IO + SafeHandler) {
                    try {
                        val bmp = runCatching { thumbs?.forContent(c, sourceTimeUs, 96) }.getOrNull()
                        if (bmp != null) {
                            if (images.size > 400) images.clear()
                            images[key] = bmp.asImageBitmap()
                            bump()
                        }
                    } finally {
                        pending.remove(key)
                    }
                }
            }
            return null
        }

        override fun waveform(layer: Layer): FloatArray? {
            val c = layer.content as? LayerContent.Audio ?: return null
            waveforms[c.uri]?.let { return it }
            if (pending.add("w:${c.uri}")) {
                viewModelScope.launch(Dispatchers.IO + SafeHandler) {
                    try {
                        val peaks = runCatching { waves?.peaks(c.uri, c.sourceDurationUs) }.getOrNull()
                        if (peaks != null) { waveforms[c.uri] = peaks; bump() }
                    } finally {
                        pending.remove("w:${c.uri}")
                    }
                }
            }
            return null
        }
    }

    private companion object {
        const val KEY_SELECTION = "selection"
        const val KEY_PANEL = "panel"
        const val KEY_POSITION = "position"
    }
}
