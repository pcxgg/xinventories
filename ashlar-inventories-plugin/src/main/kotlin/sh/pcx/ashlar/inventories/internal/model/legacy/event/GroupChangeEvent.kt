package sh.pcx.ashlar.inventories.internal.model.legacy.event

import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import org.bukkit.entity.Player
import org.bukkit.event.HandlerList
import org.bukkit.event.player.PlayerEvent

/**
 * Called when a player's group changes.
 */
class GroupChangeEvent(
    player: Player,
    val oldGroup: InventoryGroup?,
    val newGroup: InventoryGroup,
    val reason: ChangeReason
) : PlayerEvent(player) {

    enum class ChangeReason {
        WORLD_CHANGE,
        ASSIGNMENT_CHANGE,
        GROUP_DELETED,
        MANUAL,

        /** Entered or left a WorldGuard region a group is bound to. */
        REGION,

        /** A conditional group's conditions changed while the player stayed in one world. */
        CONDITION
    }

    companion object {
        @JvmStatic
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }

    override fun getHandlers(): HandlerList = handlerList
}
