package sh.pcx.xinventories.internal.util

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.platform.ServerPlatform
import java.util.UUID

/**
 * Finds players by the name someone typed, without blocking and without inventing anyone.
 *
 * `Bukkit.getOfflinePlayer(String)` is not used anywhere in the plugin (a test enforces it): for a
 * name the server does not know it asks Mojang's API on the calling thread, which stalls the
 * server, and when that fails it returns a made-up offline-mode UUID that commands then locked,
 * edited or exported as if it were a real player.
 *
 * Order: an online player with exactly that name; a player the server already knows
 * ([sh.pcx.xinventories.internal.platform.PlatformBridge.cachedOfflinePlayer]: Paper's user cache,
 * the saved players on Spigot); then, where a coroutine can wait, the plugin's own records (the
 * player name saved with each inventory). Nothing found means null.
 */
object PlayerLookup {

    /** An online or server-known player named [name] (any case); null otherwise. Never blocks on the network. */
    fun known(name: String): OfflinePlayer? {
        if (name.isBlank()) return null
        Bukkit.getPlayerExact(name)?.let { return it }
        return try {
            ServerPlatform.bridge.cachedOfflinePlayer(name)
        } catch (e: RuntimeException) {
            Logging.debug { "Cached player lookup for '$name' failed: ${e.message}" }
            null
        }
    }

    /**
     * [known], then the plugin's stored records (read off the calling thread). The player found
     * in storage is returned by UUID, so it may have no name on this server.
     */
    suspend fun find(plugin: PluginContext, name: String): OfflinePlayer? {
        known(name)?.let { return it }
        if (name.isBlank()) return null
        val uuid = plugin.serviceManager.storageService.findPlayerUuid(name) ?: return null
        return Bukkit.getOfflinePlayer(uuid)
    }

    /** [nameOrUuid] as a UUID when it is one, otherwise the UUID of the player [find] finds. */
    suspend fun findUuid(plugin: PluginContext, nameOrUuid: String): UUID? =
        parseUuid(nameOrUuid) ?: find(plugin, nameOrUuid)?.uniqueId

    /** [nameOrUuid] as a UUID when it is one, otherwise that of a [known] player. */
    fun knownUuid(nameOrUuid: String): UUID? = parseUuid(nameOrUuid) ?: known(nameOrUuid)?.uniqueId

    private fun parseUuid(text: String): UUID? =
        if (text.length == 36) runCatching { UUID.fromString(text) }.getOrNull() else null
}
