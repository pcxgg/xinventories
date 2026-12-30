package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/**
 * The player's temporary group is about to end because its time is up. Cancelled, it goes on for one more
 * minute.
 */
public class TemporaryGroupExpireEvent extends CancellableInventoriesPlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String group;
    private final String originalGroup;
    private final String assignedBy;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player        whose inventory it is about
     * @param group         the temporary group's name
     * @param originalGroup the group they go back to
     * @param assignedBy    who asked for it, for display
     */
    public TemporaryGroupExpireEvent(Player player, String group, String originalGroup, String assignedBy) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.originalGroup = Objects.requireNonNull(originalGroup, "originalGroup");
        this.assignedBy = Objects.requireNonNull(assignedBy, "assignedBy");
    }

    /**
     * The temporary group's name.
     *
     * @return the name
     */
    public String getGroup() {
        return group;
    }

    /**
     * The group they go back to.
     *
     * @return the name
     */
    public String getOriginalGroup() {
        return originalGroup;
    }

    /**
     * Who asked for it, for display.
     *
     * @return a name
     */
    public String getAssignedBy() {
        return assignedBy;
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
