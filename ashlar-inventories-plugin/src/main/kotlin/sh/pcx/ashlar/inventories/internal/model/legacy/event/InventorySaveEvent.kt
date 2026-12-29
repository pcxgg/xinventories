package sh.pcx.ashlar.inventories.internal.model.legacy.event

import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

/**
 * Called when an inventory is saved, on the player's thread (the main thread, or the player's
 * region on Folia). It is never asynchronous.
 *
 * @param async ignored. It used to mark the event asynchronous, but Spigot's PlayerEvent does not
 *   allow that, and the event is now always fired on the player's thread.
 */
class InventorySaveEvent(
    player: Player,
    val group: InventoryGroup,
    val snapshot: PlayerInventorySnapshot,
    @Suppress("UNUSED_PARAMETER") async: Boolean = false
) : PlayerEvent(player) {

    companion object {
        @JvmStatic
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }

    override fun getHandlers(): HandlerList = handlerList
}
