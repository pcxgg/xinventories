package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import java.util.UUID;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

/**
 * A player's temporary group is over. When they are online it fires on the thread that owns them, else on
 * the main thread (the global one on Folia).
 */
public class TemporaryGroupRemoveEvent extends Event {

    /** What brought it about. */
    public enum Reason {
        /** Its time was up. */
        EXPIRED,
        /** Staff ended it. */
        MANUAL,
        /** A plugin ended it. */
        PLUGIN,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String group;
    private final String originalGroup;
    private final Reason reason;

    /**
     * Made by Ashlar Inventories.
     *
     * @param playerId      whose it was; they may be offline
     * @param group         the temporary group's name
     * @param originalGroup the group they go back to
     * @param reason        what ended it
     */
    public TemporaryGroupRemoveEvent(UUID playerId, String group, String originalGroup, Reason reason) {
        super();
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.group = Objects.requireNonNull(group, "group");
        this.originalGroup = Objects.requireNonNull(originalGroup, "originalGroup");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /**
     * Whose it was; they may be offline.
     *
     * @return the player's UUID
     */
    public UUID getPlayerId() {
        return playerId;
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
