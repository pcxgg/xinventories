package sh.pcx.ashlar.inventories.internal.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What a server wrote for a player before it gave up their network lock: the version of every
 * record (slot key `<group>_<GAMEMODE|DEFAULT>`) it saved while it held them. The next server
 * reads it after taking the lock and will not load anything older (StorageService.expectVersions).
 */
@Serializable
data class HandoffRecord(
    val serverId: String,
    val timestamp: Long,
    val versions: Map<String, Long>
) {
    fun encode(): String = json.encodeToString(serializer(), this)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(text: String): HandoffRecord = json.decodeFromString(serializer(), text)
    }
}
