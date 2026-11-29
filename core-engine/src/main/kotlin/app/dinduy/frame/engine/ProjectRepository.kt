package app.dinduy.frame.engine

import android.content.Context
import app.dinduy.frame.model.DecodeResult
import app.dinduy.frame.model.Project
import app.dinduy.frame.model.ProjectCodec
import app.dinduy.frame.model.RepairNote
import app.dinduy.frame.model.newId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Light summary shown in the project list (stored beside the project so listing never decodes whole projects). */
@Serializable
data class ProjectMeta(
    val id: String,
    val name: String,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val layerCount: Int,
)

sealed interface SaveResult {
    data object Ok : SaveResult
    data class NoSpace(val neededBytes: Long) : SaveResult
    data class Failed(val reason: String) : SaveResult
}

/** Where a loaded project came from. Anything but CURRENT means the newest file was damaged and we recovered. */
enum class LoadSource { CURRENT, TEMP, BACKUP, VERSION }

enum class LoadFailure { MISSING, CORRUPT, TOO_NEW }

sealed interface LoadOutcome {
    data class Loaded(val project: Project, val repairs: List<RepairNote>, val source: LoadSource) : LoadOutcome
    data class Failed(val reason: LoadFailure) : LoadOutcome
}

sealed interface ProjectImportResult {
    data class Ok(val meta: ProjectMeta) : ProjectImportResult
    data object NotAProject : ProjectImportResult
    data object TooNew : ProjectImportResult
    data class NoSpace(val neededBytes: Long) : ProjectImportResult
    data class Failed(val reason: String) : ProjectImportResult
}

/**
 * Crash-safe project storage. Layout per project (files/projects/<id>/):
 * project.json (current), project.json.bak (previous save), project.json.tmp (in-flight write),
 * versions/<millis>.json (rolling history), meta.json, thumbnail.jpg and media/.
 * Writes are atomic: write temp, fsync, rotate the old file to .bak, rename temp over current.
 * Loading falls back through tmp, bak and versions so a crash at any moment never loses more than one autosave.
 */
class ProjectRepository(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val root = File(context.filesDir, "projects").also { it.mkdirs() }
    private val mutex = Mutex()
    private val metaJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun projectDir(id: String): File = File(root, safeId(id))
    fun thumbnailFile(id: String): File = File(projectDir(id), "thumbnail.jpg")

    private fun safeId(id: String) = id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.ifEmpty { "invalid" }

    // ------------------------------------------------------------------ list / create / delete

    suspend fun list(): List<ProjectMeta> = withContext(io) {
        mutex.withLock {
            val out = ArrayList<ProjectMeta>()
            root.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
                val meta = readMeta(dir) ?: rebuildMeta(dir)
                if (meta != null) out += meta
            }
            out.sortedByDescending { it.modifiedAtMs }
        }
    }

    suspend fun save(project: Project): SaveResult = withContext(io) { mutex.withLock { saveLocked(project) } }

    private fun saveLocked(input: Project): SaveResult {
        val now = clock()
        val project = input.copy(createdAtMs = if (input.createdAtMs == 0L) now else input.createdAtMs, modifiedAtMs = now)
        val dir = projectDir(project.id)
        return try {
            dir.mkdirs()
            val bytes = ProjectCodec.encode(project).toByteArray(Charsets.UTF_8)
            if (dir.usableSpace < bytes.size * 3L + MIN_FREE_BYTES) return SaveResult.NoSpace(bytes.size.toLong())
            val tmp = File(dir, "project.json.tmp")
            val cur = File(dir, "project.json")
            val bak = File(dir, "project.json.bak")
            FileOutputStream(tmp).use { it.write(bytes); it.flush(); it.fd.sync() }
            if (cur.exists()) {
                bak.delete()
                if (!cur.renameTo(bak)) { tmp.delete(); return SaveResult.Failed("rotate_failed") }
            }
            if (!tmp.renameTo(cur)) {
                if (bak.exists()) bak.renameTo(cur)
                return SaveResult.Failed("rename_failed")
            }
            snapshotVersion(dir, cur, now)
            writeMeta(dir, project)
            SaveResult.Ok
        } catch (e: java.io.IOException) {
            FrameLog.e("repo", "save failed", e)
            if (dir.usableSpace < MIN_FREE_BYTES) SaveResult.NoSpace(0L) else SaveResult.Failed("io_error")
        } catch (e: Exception) {
            FrameLog.e("repo", "save failed", e)
            SaveResult.Failed("unexpected")
        }
    }

    private fun snapshotVersion(dir: File, current: File, now: Long) {
        val vdir = File(dir, "versions").also { it.mkdirs() }
        val files = vdir.listFiles()?.sortedBy { it.name } ?: emptyList()
        val newest = files.lastOrNull()?.name?.removeSuffix(".json")?.toLongOrNull() ?: 0L
        if (now - newest >= VERSION_INTERVAL_MS) {
            current.copyTo(File(vdir, "$now.json"), overwrite = true)
            files.dropLast(MAX_VERSIONS - 1).forEach { it.delete() }
        }
    }

    /** Timestamps (millis) of stored versions, newest first. */
    suspend fun versions(id: String): List<Long> = withContext(io) {
        File(projectDir(id), "versions").listFiles()?.mapNotNull { it.name.removeSuffix(".json").toLongOrNull() }?.sortedDescending() ?: emptyList()
    }

    /** Loads a specific stored version (does not change the current project). */
    suspend fun loadVersion(id: String, timestamp: Long): LoadOutcome = withContext(io) {
        mutex.withLock { decodeFile(File(projectDir(id), "versions/$timestamp.json"), LoadSource.VERSION) ?: LoadOutcome.Failed(LoadFailure.MISSING) }
    }

    suspend fun load(id: String): LoadOutcome = withContext(io) { mutex.withLock { loadLocked(id) } }

    private fun loadLocked(id: String): LoadOutcome {
        val dir = projectDir(id)
        if (!dir.exists()) return LoadOutcome.Failed(LoadFailure.MISSING)
        val candidates = ArrayList<Pair<File, LoadSource>>()
        candidates += File(dir, "project.json") to LoadSource.CURRENT
        candidates += File(dir, "project.json.tmp") to LoadSource.TEMP
        candidates += File(dir, "project.json.bak") to LoadSource.BACKUP
        File(dir, "versions").listFiles()?.sortedByDescending { it.name }?.forEach { candidates += it to LoadSource.VERSION }
        var sawAny = false
        for ((file, source) in candidates) {
            if (!file.exists()) continue
            sawAny = true
            val outcome = decodeFile(file, source) ?: continue
            if (outcome is LoadOutcome.Failed && outcome.reason == LoadFailure.TOO_NEW) return outcome
            if (outcome is LoadOutcome.Loaded) {
                if (source != LoadSource.CURRENT) FrameLog.w("repo", "recovered project from $source")
                return outcome
            }
        }
        return LoadOutcome.Failed(if (sawAny) LoadFailure.CORRUPT else LoadFailure.MISSING)
    }

    private fun decodeFile(file: File, source: LoadSource): LoadOutcome? {
        if (!file.exists()) return null
        val text = try { file.readText(Charsets.UTF_8) } catch (e: Exception) { return null }
        return when (val r = ProjectCodec.decode(text)) {
            is DecodeResult.Success -> LoadOutcome.Loaded(r.project, r.repair, source)
            is DecodeResult.TooNew -> LoadOutcome.Failed(LoadFailure.TOO_NEW)
            is DecodeResult.Corrupt -> null
        }
    }

    suspend fun delete(id: String): Boolean = withContext(io) { mutex.withLock { projectDir(id).deleteRecursively() } }

    suspend fun rename(id: String, newName: String): SaveResult {
        val loaded = load(id) as? LoadOutcome.Loaded ?: return SaveResult.Failed("not_loaded")
        return save(loaded.project.copy(name = newName.trim().ifEmpty { loaded.project.name }))
    }

    /** Copies a project including its media. Returns the new project's meta or null on failure. */
    suspend fun duplicate(id: String, newName: String): ProjectMeta? = withContext(io) {
        mutex.withLock {
            val loaded = loadLocked(id) as? LoadOutcome.Loaded ?: return@withLock null
            val src = projectDir(id)
            val copy = loaded.project.copy(id = newId(), name = newName, createdAtMs = 0L)
            val dst = projectDir(copy.id)
            val needed = src.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            if (src.usableSpace < needed + MIN_FREE_BYTES) return@withLock null
            try {
                File(src, "media").takeIf { it.exists() }?.copyRecursively(File(dst, "media"), overwrite = true)
                if (saveLocked(copy) != SaveResult.Ok) { dst.deleteRecursively(); null } else readMeta(dst)
            } catch (e: Exception) {
                dst.deleteRecursively()
                null
            }
        }
    }

    // ------------------------------------------------------------------ meta

    private fun writeMeta(dir: File, p: Project) {
        val meta = ProjectMeta(p.id, p.name, p.createdAtMs, p.modifiedAtMs, p.durationUs, p.canvas.width, p.canvas.height, p.allLayers().size)
        val tmp = File(dir, "meta.json.tmp")
        FileOutputStream(tmp).use { it.write(metaJson.encodeToString(ProjectMeta.serializer(), meta).toByteArray()); it.fd.sync() }
        tmp.renameTo(File(dir, "meta.json"))
    }

    private fun readMeta(dir: File): ProjectMeta? = try {
        val f = File(dir, "meta.json")
        if (f.exists()) metaJson.decodeFromString(ProjectMeta.serializer(), f.readText()) else null
    } catch (e: Exception) { null }

    private fun rebuildMeta(dir: File): ProjectMeta? {
        val loaded = loadLocked(dir.name) as? LoadOutcome.Loaded ?: return null
        writeMeta(dir, loaded.project)
        return readMeta(dir)
    }

    // ------------------------------------------------------------------ project files (zip)

    /** Writes a self-contained `.dframe` archive (project.json + media/) to [out]. */
    suspend fun exportProjectFile(id: String, out: OutputStream): Boolean = withContext(io) {
        mutex.withLock {
            val loaded = loadLocked(id) as? LoadOutcome.Loaded ?: return@withLock false
            try {
                ZipOutputStream(out.buffered()).use { zip ->
                    zip.putNextEntry(ZipEntry("project.json"))
                    zip.write(ProjectCodec.encode(loaded.project).toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                    File(projectDir(id), "media").listFiles()?.filter { it.isFile }?.forEach { f ->
                        zip.putNextEntry(ZipEntry("media/${f.name}"))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                true
            } catch (e: Exception) {
                FrameLog.e("repo", "export project file failed", e)
                false
            }
        }
    }

    /** Imports a `.dframe` archive as a NEW project (fresh id, so it never overwrites anything). */
    suspend fun importProjectFile(input: InputStream, maxBytes: Long = 8L * 1024 * 1024 * 1024): ProjectImportResult = withContext(io) {
        mutex.withLock {
            val staging = File(root, ".import-${newId()}")
            try {
                staging.mkdirs()
                var total = 0L
                var projectText: String? = null
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        val name = e.name
                        if (e.isDirectory) continue
                        val target = when {
                            name == "project.json" -> File(staging, "project.json")
                            name.startsWith("media/") && !name.contains("..") -> File(staging, "media/${File(name).name}")
                            else -> null
                        } ?: continue
                        if (!target.canonicalPath.startsWith(staging.canonicalPath)) continue
                        target.parentFile?.mkdirs()
                        if (staging.usableSpace < MIN_FREE_BYTES) { staging.deleteRecursively(); return@withLock ProjectImportResult.NoSpace(total) }
                        FileOutputStream(target).use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                val n = zip.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > maxBytes) throw java.io.IOException("too_large")
                                out.write(buf, 0, n)
                            }
                        }
                        if (name == "project.json") projectText = target.readText(Charsets.UTF_8)
                    }
                }
                val text = projectText ?: run { staging.deleteRecursively(); return@withLock ProjectImportResult.NotAProject }
                when (val r = ProjectCodec.decode(text)) {
                    is DecodeResult.TooNew -> { staging.deleteRecursively(); ProjectImportResult.TooNew }
                    is DecodeResult.Corrupt -> { staging.deleteRecursively(); ProjectImportResult.NotAProject }
                    is DecodeResult.Success -> {
                        val fresh = r.project.copy(id = newId(), createdAtMs = 0L)
                        val dst = projectDir(fresh.id)
                        if (!staging.renameTo(dst)) throw java.io.IOException("move_failed")
                        File(dst, "project.json").delete()
                        if (saveLocked(fresh) != SaveResult.Ok) { dst.deleteRecursively(); ProjectImportResult.Failed("save_failed") }
                        else ProjectImportResult.Ok(readMeta(dst)!!)
                    }
                }
            } catch (e: Exception) {
                staging.deleteRecursively()
                FrameLog.e("repo", "import project file failed", e)
                if (File(context.filesDir.path).usableSpace < MIN_FREE_BYTES) ProjectImportResult.NoSpace(0L) else ProjectImportResult.Failed("io_error")
            }
        }
    }

    private companion object {
        const val MIN_FREE_BYTES = 8L * 1024 * 1024
        const val VERSION_INTERVAL_MS = 5L * 60 * 1000
        const val MAX_VERSIONS = 15
    }
}
