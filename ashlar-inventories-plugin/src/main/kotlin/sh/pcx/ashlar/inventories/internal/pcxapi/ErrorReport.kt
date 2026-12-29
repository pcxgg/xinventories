package sh.pcx.ashlar.inventories.internal.pcxapi

import kotlinx.serialization.json.JsonPrimitive

/**
 * An opt-in error report for `POST /v1/reports`, built only when an admin asks for one. Every
 * field is cut to the service's limits when the report is made, so what the admin is shown
 * ([preview]) is exactly what [toJson] sends. The config must already have gone through
 * [Secrets.strip]. Immutable; any thread.
 *
 * Build one with [of]; the constructor takes the values as they are.
 *
 * @property error the last error and its stack trace
 * @property config the stripped config, may be empty
 * @property notes what the admin adds, may be empty
 */
class ErrorReport private constructor(
    val plugin: String,
    val pluginVersion: String,
    val platform: String,
    val minecraftVersion: String,
    val javaVersion: String,
    val error: String,
    val config: String,
    val notes: String
) {

    /** The request body. */
    fun toJson(): String {
        val out = StringBuilder("{")
        field(out, "plugin", plugin)
        field(out, "plugin_version", pluginVersion)
        field(out, "platform", platform)
        field(out, "minecraft_version", minecraftVersion)
        field(out, "java_version", javaVersion)
        field(out, "error", error)
        if (config.isNotEmpty()) field(out, "config", config)
        if (notes.isNotEmpty()) field(out, "notes", notes)
        out.setLength(out.length - 1)
        return out.append('}').toString()
    }

    /** Everything that will be sent, as plain text for the admin to read before confirming. */
    fun preview(): String =
        "Plugin:     $plugin $pluginVersion\n" +
            "Platform:   $platform\n" +
            "Minecraft:  $minecraftVersion\n" +
            "Java:       $javaVersion\n" +
            "\n== Error ==\n$error\n" +
            "\n== Config (secrets stripped) ==\n" + (if (config.isEmpty()) "(none)\n" else config) +
            "\n== Notes ==\n" + (notes.ifEmpty { "(none)" }) + "\n"

    companion object {
        const val SHORT_LIMIT = 64
        const val ERROR_LIMIT = 131_072
        const val CONFIG_LIMIT = 98_304
        const val NOTES_LIMIT = 4_000

        /** A report with every field cut to the service's limits. */
        fun of(
            plugin: String?,
            pluginVersion: String?,
            platform: String?,
            minecraftVersion: String?,
            javaVersion: String?,
            error: String?,
            config: String?,
            notes: String?
        ): ErrorReport {
            val errorText = cut(error, ERROR_LIMIT)
            return ErrorReport(
                plugin = cut(plugin, 40),
                pluginVersion = cut(pluginVersion, 40),
                platform = orUnknown(cut(platform, SHORT_LIMIT)),
                minecraftVersion = orUnknown(cut(minecraftVersion, SHORT_LIMIT)),
                javaVersion = orUnknown(cut(javaVersion, SHORT_LIMIT)),
                error = errorText.ifBlank { "No error was recorded since the server started." },
                config = cut(config, CONFIG_LIMIT),
                notes = cut(notes, NOTES_LIMIT)
            )
        }

        private fun field(out: StringBuilder, name: String, value: String) {
            out.append(JsonPrimitive(name).toString()).append(':').append(JsonPrimitive(value).toString()).append(',')
        }

        private fun cut(text: String?, limit: Int): String {
            if (text == null) return ""
            return if (text.length <= limit) text else text.substring(0, limit)
        }

        private fun orUnknown(text: String): String = text.ifBlank { "unknown" }
    }
}
