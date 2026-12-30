package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryGroup;
import sh.pcx.ashlar.inventories.api.InventorySnapshot;

/**
 * What the player carries is about to be stored as their inventory of a group. A switch, which stores as
 * well, fires {@link InventorySwitchEvent} instead.
 */
public class InventorySaveEvent extends InventoriesPlayerEvent {

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryGroup group;
    private final InventorySnapshot snapshot;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player   whose inventory it is about
     * @param group    the group it is stored under
     * @param snapshot what is stored
     */
    public InventorySaveEvent(Player player, InventoryGroup group, InventorySnapshot snapshot) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
    }

    /**
     * The group it is stored under.
     *
     * @return the group
     */
    public InventoryGroup getGroup() {
        return group;
    }

    /**
     * What is stored.
     *
     * @return a copy
     */
    public InventorySnapshot getSnapshot() {
        return snapshot;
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
