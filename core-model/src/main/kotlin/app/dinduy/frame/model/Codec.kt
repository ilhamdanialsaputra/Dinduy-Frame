package app.dinduy.frame.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Result of reading a project file. Reading never throws. */
sealed interface DecodeResult {
    /** [repair] lists anything that had to be fixed. */
    data class Success(val project: Project, val repair: List<RepairNote>, val migratedFrom: Int?) : DecodeResult

    /** The file was written by a newer app version. */
    data class TooNew(val fileVersion: Int, val appVersion: Int) : DecodeResult

    /** The file is not a valid project (corrupt, truncated, not JSON). */
    data class Corrupt(val reason: String) : DecodeResult
}

/** Reads and writes project JSON with versioning, migration and validation. */
@OptIn(ExperimentalSerializationApi::class)
object ProjectCodec {
    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = false
        prettyPrint = false
        allowSpecialFloatingPointValues = false
        coerceInputValues = true
    }

    fun encode(project: Project): String =
        json.encodeToString(Project.serializer(), project.copy(schemaVersion = Project.CURRENT_SCHEMA_VERSION))

    fun decode(text: String): DecodeResult {
        if (text.isBlank()) return DecodeResult.Corrupt("empty_file")
        val root: JsonObject = try {
            json.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            return DecodeResult.Corrupt("invalid_json")
        }
        val version = ProjectMigrations.readVersion(root)
        if (version > Project.CURRENT_SCHEMA_VERSION) return DecodeResult.TooNew(version, Project.CURRENT_SCHEMA_VERSION)
        val migrated = try {
            ProjectMigrations.migrate(root)
        } catch (e: Exception) {
            return DecodeResult.Corrupt("migration_failed")
        }
        val project = try {
            json.decodeFromJsonElement(Project.serializer(), migrated)
        } catch (e: Exception) {
            return DecodeResult.Corrupt("invalid_structure")
        }
        val repaired = ProjectValidator.repair(project)
        return DecodeResult.Success(repaired.project, repaired.notes, if (version < Project.CURRENT_SCHEMA_VERSION) version else null)
    }
}
