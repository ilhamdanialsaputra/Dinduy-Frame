package app.dinduy.frame.model

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** One step that upgrades project JSON from [from] to `from + 1`. */
fun interface ProjectMigration {
    fun migrate(json: JsonObject): JsonObject
}

/**
 * Step-by-step schema migrations. To change the file format: bump [Project.CURRENT_SCHEMA_VERSION], add a
 * migration for the previous version here, and add a test. Old files are always upgraded in memory first.
 */
object ProjectMigrations {
    /** Index = from-version. Version 1 is the first released schema, so the list is empty today. */
    private val steps: Map<Int, ProjectMigration> = emptyMap()

    fun migrate(json: JsonObject, target: Int = Project.CURRENT_SCHEMA_VERSION, registry: Map<Int, ProjectMigration> = steps): JsonObject {
        var current = json
        var version = readVersion(current)
        while (version < target) {
            val step = registry[version] ?: throw MigrationException("No migration from schema $version")
            current = step.migrate(current)
            version += 1
            current = JsonObject(current + ("schemaVersion" to JsonPrimitive(version)))
        }
        return current
    }

    fun readVersion(json: JsonObject): Int = json["schemaVersion"]?.jsonPrimitive?.intOrNull ?: 1

    class MigrationException(message: String) : Exception(message)
}
