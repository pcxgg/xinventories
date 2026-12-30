package sh.pcx.ashlar.inventories.api.event;

import java.time.Instant;
import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/** The player is about to be put in a group for a time. */
public class TemporaryGroupAssignEvent extends CancellableInventoriesPlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final String group;
    private final String originalGroup;
    private final Instant expiresAt;
    private final String assignedBy;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player        whose inventory it is about
     * @param group         the temporary group's name
     * @param originalGroup the group they go back to
     * @param expiresAt     when it ends
     * @param assignedBy    who asked for it, for display
     */
    public TemporaryGroupAssignEvent(Player player, String group, String originalGroup, Instant expiresAt,
                                     String assignedBy) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.originalGroup = Objects.requireNonNull(originalGroup, "originalGroup");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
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
     * When it ends.
     *
     * @return the moment
     */
    public Instant getExpiresAt() {
        return expiresAt;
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
