package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryGroup;

/**
 * The player's old inventory is stored and the new group's is about to be put in place. It cannot be
 * stopped any more; use {@link InventorySwitchEvent} for that.
 */
public class GroupChangeEvent extends InventoriesPlayerEvent {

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

    private final Optional<InventoryGroup> from;
    private final InventoryGroup to;
    private final Reason reason;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player whose inventory it is about
     * @param from   the group they leave
     * @param to     the group they get
     * @param reason why their group changes
     */
    public GroupChangeEvent(Player player, Optional<InventoryGroup> from, InventoryGroup to, Reason reason) {
        super(player);
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * The group they leave.
     *
     * @return the old group, or empty
     */
    public Optional<InventoryGroup> getFrom() {
        return from;
    }

    /**
     * The group they get.
     *
     * @return the new group
     */
    public InventoryGroup getTo() {
        return to;
    }

    /**
     * Why their group changes.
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
