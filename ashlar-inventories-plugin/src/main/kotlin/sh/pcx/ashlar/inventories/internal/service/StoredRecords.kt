package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.api.event.PlayerDataModifyEvent
import sh.pcx.ashlar.inventories.internal.api.toApi
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import java.util.Optional
import java.util.UUID

/**
 * Changes to stored inventories that nobody carries: imports, merges, bulk operations. A record of
 * the group an online player holds is not one of them: their next save would write over the change,
 * and the change over what they carry. Those writes are refused with a [LocalizedException], which
 * the caller shows or counts; nothing is changed then.
 */
class StoredRecords(private val plugin: PluginContext) {

    private val inventoryService get() = plugin.serviceManager.inventoryService

    /**
     * Runs [write] on [uuid]'s record of [group] in the player's turn, so no join, switch or quit
     * comes between its reads and its writes.
     *
     * @throws LocalizedException when they are online holding that group (or it is not known which),
     * or another server has them
     */
    suspend fun <T : Any> change(uuid: UUID, group: String, write: suspend () -> T): T {
        val player = Bukkit.getPlayer(uuid)
        val done = if (player == null) {
            inventoryService.whileOffline(uuid, write)
        } else {
            inventoryService.switchGuard.withLock(uuid) {
                val held = inventoryService.getCurrentGroup(player)
                if (held == null || held == group) null else write()
            }
        }
        return done ?: throw LocalizedException(
            "failure-record-in-use", "the '$group' inventory of $uuid is in use: they are online with it, or on another server",
            "player" to (player?.name ?: plugin.plugin.server.getOfflinePlayer(uuid).name ?: uuid.toString()), "group" to group
        )
    }

    /**
     * Asks the listeners of [PlayerDataModifyEvent] about replacing [before] by [after] (null: no
     * record). [before] is only read when somebody listens. Call inside [change], before the write.
     *
     * @throws LocalizedException when a plugin refused it
     */
    suspend fun announce(uuid: UUID, group: String, by: String, after: PlayerData?, before: suspend () -> PlayerData?) {
        if (PlayerDataModifyEvent.getHandlerList().registeredListeners.isEmpty()) return
        val event = PlayerDataModifyEvent(
            uuid, group, Optional.ofNullable(before()?.toSnapshot()?.toApi()), Optional.ofNullable(after?.toSnapshot()?.toApi()), by
        )
        // Never on a server thread: the record belongs to no thread, and the event says so.
        withContext(Dispatchers.Default) { Bukkit.getPluginManager().callEvent(event) }
        if (event.isCancelled) {
            throw LocalizedException(
                "failure-record-refused", "a plugin refused the change" + event.cancelReason.map { ": $it" }.orElse(""),
                "reason" to event.cancelReason.orElse("-")
            )
        }
    }
}

/**
 * Takes over what an imported or merged record does not have from the one it replaces: balances and
 * the extra state (last location and the like). A save is a whole new record, so they would be lost.
 */
internal fun PlayerData.keepingRestOf(replaced: PlayerData?): PlayerData = apply {
    if (replaced == null) return@apply
    replaced.balances.forEach { (group, balance) -> balances.putIfAbsent(group, balance) }
    replaced.extra.forEach { (key, value) -> extra.putIfAbsent(key, value) }
}
