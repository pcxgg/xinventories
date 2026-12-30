package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryGroup;
import sh.pcx.ashlar.inventories.api.InventorySnapshot;

/**
 * The player's stored inventory of a group is about to be put in place outside a switch: as they join, or
 * when staff load it. Cancelled, it is not, and they keep what they carry.
 */
public class InventoryLoadEvent extends CancellableInventoriesPlayerEvent {

    /** What brought it about. */
    public enum Reason {
        /** They joined. */
        JOIN,
        /** Their gamemode changed in a group that separates gamemodes. */
        GAMEMODE_CHANGE,
        /** They changed worlds. */
        WORLD_CHANGE,
        /** A command. */
        COMMAND,
        /** A plugin. */
        PLUGIN,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryGroup group;
    private final InventorySnapshot snapshot;
    private final Reason reason;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player   whose inventory it is about
     * @param group    the group it belongs to
     * @param snapshot what would be put in place
     * @param reason   why it is loaded
     */
    public InventoryLoadEvent(Player player, InventoryGroup group, InventorySnapshot snapshot, Reason reason) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * The group it belongs to.
     *
     * @return the group
     */
    public InventoryGroup getGroup() {
        return group;
    }

    /**
     * What would be put in place.
     *
     * @return a copy
     */
    public InventorySnapshot getSnapshot() {
        return snapshot;
    }

    /**
     * Why it is loaded.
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
