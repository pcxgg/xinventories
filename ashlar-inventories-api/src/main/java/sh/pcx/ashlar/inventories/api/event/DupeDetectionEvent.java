package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

/**
 * The player's items or switches look like an attempt to duplicate items. Cancelled, nobody is told and
 * nothing is done about it.
 */
public class DupeDetectionEvent extends CancellableInventoriesPlayerEvent {

    /** The kinds. */
    public enum Type {
        /** They changed groups faster than a player can. */
        RAPID_SWITCH,
        /** They came back to far more items than they left. */
        ITEM_ANOMALY,
        /** Their switches follow a suspicious rhythm. */
        TIMING_ANOMALY,
        /** Anything else. */
        OTHER
    }

    /** How sure it is. */
    public enum Severity {
        /** Probably nothing. */
        LOW,
        /** Worth a look. */
        MEDIUM,
        /** Almost certainly an attempt. */
        HIGH
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Type type;
    private final Severity severity;
    private final String details;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player   whose inventory it is about
     * @param type     what was noticed
     * @param severity how sure it is
     * @param details  what exactly, in English
     */
    public DupeDetectionEvent(Player player, Type type, Severity severity, String details) {
        super(player);
        this.type = Objects.requireNonNull(type, "type");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.details = Objects.requireNonNull(details, "details");
    }

    /**
     * What was noticed.
     *
     * @return the kind
     */
    public Type getType() {
        return type;
    }

    /**
     * How sure it is.
     *
     * @return the severity
     */
    public Severity getSeverity() {
        return severity;
    }

    /**
     * What exactly, in English.
     *
     * @return plain text
     */
    public String getDetails() {
        return details;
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
