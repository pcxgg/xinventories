package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryGroup;
import sh.pcx.ashlar.inventories.api.InventorySnapshot;

/**
 * The player is about to be given another group's inventory. Nothing is stored or exchanged yet. Cancelled,
 * they keep what they carry, in whatever world they are, until the next time their group is worked out.
 */
public class InventorySwitchEvent extends CancellableInventoriesPlayerEvent {

    /** What brought it about. */
    public enum Reason {
        /** They came into a world of another group. */
        WORLD_CHANGE,
        /** They entered or left a region a group is bound to. */
        REGION,
        /** A group's conditions came true or stopped being true for them. */
        CONDITION,
        /** A command. */
        COMMAND,
        /** A plugin, through this API or a temporary group. */
        PLUGIN,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryGroup from;
    private final InventoryGroup to;
    private final InventorySnapshot current;
    private final Reason reason;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player  whose inventory it is about
     * @param from    the group whose inventory they carry
     * @param to      the group whose inventory they would get
     * @param current what they carry now
     * @param reason  why they are switched
     */
    public InventorySwitchEvent(Player player, InventoryGroup from, InventoryGroup to, InventorySnapshot
                                current, Reason reason) {
        super(player);
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.current = Objects.requireNonNull(current, "current");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * The group whose inventory they carry.
     *
     * @return the old group
     */
    public InventoryGroup getFrom() {
        return from;
    }

    /**
     * The group whose inventory they would get.
     *
     * @return the new group
     */
    public InventoryGroup getTo() {
        return to;
    }

    /**
     * What they carry now.
     *
     * @return a copy
     */
    public InventorySnapshot getCurrent() {
        return current;
    }

    /**
     * Why they are switched.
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
