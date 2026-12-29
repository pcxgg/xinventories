package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import java.util.UUID

/**
 * Finds players by the name someone typed, without blocking and without inventing anyone.
 *
 * `Bukkit.getOfflinePlayer(String)` is not used anywhere in the plugin (a test enforces it): for a
 * name the server does not know it asks Mojang's API on the calling thread, which stalls the
 * server, and when that fails it returns a made-up offline-mode UUID that commands then locked,
 * edited or exported as if it were a real player.
 *
 * Order: an online player with exactly that name; a player in the server's in-memory cache
 * ([sh.pcx.ashlar.inventories.internal.platform.PlatformBridge.cachedOfflinePlayer]: Paper's user cache;
 * Spigot has none); a player in the plugin's name index ([PlayerNameIndex]: names stored with the
 * records, and everyone who joined since the start); then, where a coroutine can wait, a lookup in
 * storage itself. Nothing found means null. [known] never reads a file or the network, so it is
 * safe on any server thread.
 */
object PlayerLookup {

    /**
     * An online, server-cached or indexed player named [name] (any case); null otherwise. Reads
     * memory only: never the network, never player files.
     */
    fun known(name: String): OfflinePlayer? {
        if (name.isBlank()) return null
        Bukkit.getPlayerExact(name)?.let { return it }
        try {
            ServerPlatform.bridge.cachedOfflinePlayer(name)?.let { return it }
        } catch (e: RuntimeException) {
            Logging.debug { "Cached player lookup for '$name' failed: ${e.message}" }
        }
        return PlayerNameIndex.find(name)?.let { Bukkit.getOfflinePlayer(it) }
    }

    /**
     * The name to show for [player], found by [known] from what was [typed], from memory only: the
     * online player's name, else the spelling in the name index, else [typed]. Not
     * `OfflinePlayer.name`, which on Spigot reads that player's file on the calling thread.
     */
    fun shownName(player: OfflinePlayer, typed: String): String =
        (player as? Player)?.name ?: PlayerNameIndex.spelling(typed) ?: typed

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
