package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryLock;

/** The lock on the player's inventory is gone. */
public class InventoryUnlockEvent extends InventoriesPlayerEvent {

    /** What brought it about. */
    public enum Reason {
        /** Staff unlocked it. */
        MANUAL,
        /** Its time was up. */
        EXPIRED,
        /** A plugin unlocked it. */
        PLUGIN,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryLock lock;
    private final Reason reason;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player whose inventory it is about
     * @param lock   the lock there was
     * @param reason what ended it
     */
    public InventoryUnlockEvent(Player player, InventoryLock lock, Reason reason) {
        super(player);
        this.lock = Objects.requireNonNull(lock, "lock");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * The lock there was.
     *
     * @return the lock
     */
    public InventoryLock getLock() {
        return lock;
    }

    /**
     * What ended it.
     *
     * @return the reason
     */
    public Reason getReason() {
        return reason;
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
