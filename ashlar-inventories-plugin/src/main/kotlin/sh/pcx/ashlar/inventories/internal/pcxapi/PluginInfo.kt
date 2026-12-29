package sh.pcx.ashlar.inventories.internal.pcxapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The PCX service's answer to `GET /v1/plugins/<id>`: the latest release, announcements, Minecraft
 * compatibility, versions to avoid and the recent changelog. Fields the plugin does not know are
 * ignored; a list the answer leaves out is empty. Immutable; any thread.
 *
 * @property name the plugin's display name
 * @property latest the newest release
 * @property latestUrl where to read about it and download it, null when the answer has none
 * @property latestNotes one line about it, null when the answer has none
 * @property announcements the announcements inside their time window (not yet filtered by version)
 * @property minecraft Minecraft version or range to the lowest plugin version supporting it
 * @property compatibilityNotes free text about compatibility, null when there is none
 * @property unsafe plugin versions to avoid
 * @property changelog the last releases, newest first
 */
data class PluginInfo(
    val name: String?,
    val latest: String,
    val latestUrl: String?,
    val latestNotes: String?,
    val announcements: List<Announcement>,
    val minecraft: Map<String, String>,
    val compatibilityNotes: String?,
    val unsafe: List<Unsafe>,
    val changelog: List<Release>
) {

    /** How loud an announcement is. */
    enum class Level {
        INFO, WARNING, CRITICAL;

        companion object {
            fun of(text: String?): Level = when (text) {
                "critical" -> CRITICAL
                "warning" -> WARNING
                else -> INFO
            }
        }
    }

    /**
     * A message for the admins of servers running a range of versions.
     *
     * @property minVersion lowest version it is for, null for no lower bound
     * @property maxVersion highest version it is for, null for no upper bound
     */
    data class Announcement(
        val id: String,
        val level: Level,
        val text: String,
        val url: String?,
        val minVersion: String?,
        val maxVersion: String?
    ) {
        /** Whether it is meant for a server running [version]. */
        fun appliesTo(version: String): Boolean =
            (minVersion == null || Versions.compare(version, minVersion) >= 0) &&
                (maxVersion == null || Versions.compare(version, maxVersion) <= 0)
    }

    /**
     * A range of plugin versions with a known problem.
     *
     * @property fixedIn the first version without it, null while there is no fix
     */
    data class Unsafe(val range: String, val reason: String?, val fixedIn: String?)

    /** One release in the changelog. */
    data class Release(val version: String, val date: String?, val notes: List<String>)

    /** Whether [latest] is newer than [running]. */
    fun newerThan(running: String): Boolean = Versions.compare(running, latest) < 0

    /** The announcements meant for a server running [version]. */
    fun announcementsFor(version: String): List<Announcement> = announcements.filter { it.appliesTo(version) }

    /**
     * The lowest plugin version that supports [minecraft], when the compatibility table covers it.
     * With several matching keys, the highest of their versions.
     */
    fun requiredFor(minecraft: String): String? {
        var required: String? = null
        for ((key, value) in this.minecraft) {
            if (Versions.minecraftMatches(minecraft, key) && (required == null || Versions.compare(value, required) > 0)) {
                required = value
            }
        }
        return required
    }

    /** The first unsafe range [version] is in, if any. */
    fun unsafeFor(version: String): Unsafe? = unsafe.firstOrNull { Versions.inRange(version, it.range) }

    companion object {

        /**
         * Reads an answer.
         *
         * @throws IllegalArgumentException when it is not JSON or has no `latest`
         */
        fun parse(json: String): PluginInfo {
            val root = try {
                Json.parseToJsonElement(json)
            } catch (e: Exception) {
                throw IllegalArgumentException("not JSON: ${e.message}", e)
            } as? JsonObject ?: throw IllegalArgumentException("not a JSON object")
            val latest = text(root["latest"]) ?: throw IllegalArgumentException("no \"latest\" version")

            val announcements = objects(root["announcements"]).mapNotNull { a ->
                val id = text(a["id"])
                val body = text(a["text"])
                if (id == null || body == null) null
                else Announcement(
                    id, Level.of(text(a["level"])), body, text(a["url"]),
                    text(a["min_version"]), text(a["max_version"])
                )
            }

            val minecraft = linkedMapOf<String, String>()
            var compatibilityNotes: String? = null
            (root["compatibility"] as? JsonObject)?.let { compatibility ->
                (compatibility["minecraft"] as? JsonObject)?.forEach { (key, value) ->
                    text(value)?.let { minecraft[key] = it }
                }
                compatibilityNotes = text(compatibility["notes"])
            }

            val unsafe = objects(root["unsafe_versions"]).mapNotNull { u ->
                text(u["range"])?.let { Unsafe(it, text(u["reason"]), text(u["fixed_in"])) }
            }

            val changelog = objects(root["changelog"]).mapNotNull { r ->
                val version = text(r["version"]) ?: return@mapNotNull null
                val notes = (r["notes"] as? JsonArray)?.mapNotNull { text(it) } ?: emptyList()
                Release(version, text(r["date"]), notes)
            }

            return PluginInfo(
                text(root["name"]), latest, text(root["latest_url"]), text(root["latest_notes"]),
                announcements, minecraft, compatibilityNotes, unsafe, changelog
            )
        }

        private fun objects(value: JsonElement?): List<JsonObject> =
            (value as? JsonArray)?.filterIsInstance<JsonObject>() ?: emptyList()

        /** A non-blank string, trimmed, or null. */
        private fun text(value: JsonElement?): String? {
            val primitive = value as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            return primitive.content.takeIf { it.isNotBlank() }?.trim()
        }
    }
}
