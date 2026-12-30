package sh.pcx.ashlar.inventories.internal.api

import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.ExtraPlayerState
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.util.LocationCodec
import java.math.BigDecimal
import java.util.UUID

/**
 * What other plugins may ask, answered once for the Java API and the broker's operations
 * ([sh.pcx.ashlar.inventories.internal.ops]), so the two cannot disagree. A read that fails throws;
 * it never answers "nothing".
 */
internal class PublicReads(private val plugin: PluginContext) {

    private val services get() = plugin.serviceManager

    /** The group whose inventory [uuid] carries; null offline, with a bypass, or when not known. Any thread. */
    fun heldGroup(uuid: UUID): Group? {
        val player = Bukkit.getPlayer(uuid) ?: return null
        if (services.inventoryService.hasBypass(player)) return null
        return services.inventoryService.getCurrentGroup(player)?.let { services.groupService.getGroup(it) ?: Group(name = it) }
    }

    /** Online, but what they carry cannot be counted as a group's inventory now. Any thread. */
    fun isHeld(uuid: UUID): Boolean {
        val player = Bukkit.getPlayer(uuid) ?: return false
        val inventories = services.inventoryService
        if (inventories.hasBypass(player)) return false
        return inventories.getCurrentGroup(player) == null || inventories.isSwitching(uuid) || !services.storageService.isAvailable
    }

    /**
     * The group [uuid] would hold in [world]. Conditions (permissions, placeholders) and regions can
     * only be asked on the player's own thread; where one of them could decide and this is another
     * thread, or they are offline, the answer is null: not known, rather than a guess.
     */
    fun wouldHold(uuid: UUID, world: World): Group? {
        val groups = services.groupService
        if (groups.membership.undecided(world.name)) return heldGroup(uuid)
        val player = Bukkit.getPlayer(uuid)
        if (player != null && plugin.scheduler.isOwnedByCurrentThread(player)) return groups.getGroupForPlayer(player, world.name)
        if (groups.dependsOnPlayer(world.name)) return null
        return groups.getGroupForWorld(world.name)
    }

    /** The world with this key (`minecraft:the_nether`) or name. */
    fun world(keyOrName: String): World? =
        Bukkit.getWorlds().firstOrNull { it.key.toString() == keyOrName } ?: Bukkit.getWorld(keyOrName)

    /** The stored record; null when there is none. Throws when it cannot be read. */
    suspend fun stored(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? {
        services.storageService.requireAvailable()
        return when (val result = services.storageService.loadPlayerDataResult(uuid, group, gameMode)) {
            is LoadResult.Found -> result.data
            LoadResult.Missing -> null
            is LoadResult.Failed -> throw result.error
        }
    }

    /** Null when [group] keeps no balance of its own. Throws when it cannot be read. */
    suspend fun balance(uuid: UUID, group: String): BigDecimal? {
        val economy = services.economyService
        if (!economy.hasGroupEconomy(group)) return null
        val balance = economy.cachedBalance(uuid, group) ?: run {
            // getBalanceAsync answers 0 for a record it cannot read; ask for the record first.
            stored(uuid, group, null)
            economy.getBalanceAsync(uuid, group)
        }
        return BigDecimal.valueOf(balance)
    }

    /** Where [uuid] was last in [group], while its world is loaded. Throws when it cannot be read. */
    suspend fun lastLocation(uuid: UUID, group: String): Location? =
        LocationCodec.decode(stored(uuid, group, null)?.extra?.get(ExtraPlayerState.LOCATION), plugin.plugin.server)

    fun requireOwner(player: Player, method: String, instead: String) {
        check(plugin.scheduler.isOwnedByCurrentThread(player)) {
            "$method was called on ${Thread.currentThread().name}, which does not own ${player.name}; $instead"
        }
    }
}
