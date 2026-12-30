package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventorySnapshot;

/**
 * The stored inventory of a player is about to be changed while they do not carry it: an import, a merge, a
 * bulk operation, a staff member in the editor. Always asynchronous, whether the player is online or not. Cancelled, the record stays as
 * it is and the operation counts it as refused.
 */
public class PlayerDataModifyEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String group;
    private final Optional<InventorySnapshot> before;
    private final Optional<InventorySnapshot> after;
    private final String modifiedBy;
    private boolean cancelled;
    private String cancelReason = "";

    /**
     * Made by Ashlar Inventories.
     *
     * @param playerId   whose record it is
     * @param group      the group it belongs to
     * @param before     what is stored now
     * @param after      what would be stored
     * @param modifiedBy what changes it, for display: a staff member, an import
     */
    public PlayerDataModifyEvent(UUID playerId, String group, Optional<InventorySnapshot> before,
                                 Optional<InventorySnapshot> after, String modifiedBy) {
        super(true);
        this.playerId = Objects.requireNonNull(playerId, "playerId");
        this.group = Objects.requireNonNull(group, "group");
        this.before = Objects.requireNonNull(before, "before");
        this.after = Objects.requireNonNull(after, "after");
        this.modifiedBy = Objects.requireNonNull(modifiedBy, "modifiedBy");
    }

    /**
     * Whose record it is.
     *
     * @return the player's UUID
     */
    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * The group it belongs to.
     *
     * @return the group's name
     */
    public String getGroup() {
        return group;
    }

    /**
     * What is stored now.
     *
     * @return a copy, or empty when there is nothing
     */
    public Optional<InventorySnapshot> getBefore() {
        return before;
    }

    /**
     * What would be stored.
     *
     * @return a copy, or empty when the record is deleted
     */
    public Optional<InventorySnapshot> getAfter() {
        return after;
    }

    /**
     * What changes it, for display: a staff member, an import.
     *
     * @return a name
     */
    public String getModifiedBy() {
        return modifiedBy;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    /**
     * Says why you cancelled; it does not cancel. Shown to the staff who asked for the change.
     *
     * @param plain plain text, no formatting
     */
    public void setCancelReason(String plain) {
        cancelReason = Objects.requireNonNull(plain, "plain");
    }

    /**
     * Why it was cancelled.
     *
     * @return plain text; empty when nobody said
     */
    public Optional<String> getCancelReason() {
        return cancelReason.isBlank() ? Optional.empty() : Optional.of(cancelReason);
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
