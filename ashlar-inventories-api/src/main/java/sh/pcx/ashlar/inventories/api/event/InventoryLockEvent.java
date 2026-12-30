package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryLock;

/** The player's inventory is about to be locked. A player who is not online is locked without it. */
public class InventoryLockEvent extends CancellableInventoriesPlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryLock lock;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player whose inventory it is about
     * @param lock   the lock
     */
    public InventoryLockEvent(Player player, InventoryLock lock) {
        super(player);
        this.lock = Objects.requireNonNull(lock, "lock");
    }

    /**
     * The lock.
     *
     * @return the lock
     */
    public InventoryLock getLock() {
        return lock;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    /**
     * For Bukkit.
     *
     * @return the listeners
     */
    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
