package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import sh.pcx.ashlar.inventories.api.InventoryGroup;

/**
 * An item the player carries is not allowed in a group they leave or enter. Cancelled, the item stays and
 * the switch goes on; {@link #setResult} decides otherwise.
 */
public class ItemRestrictionEvent extends CancellableInventoriesPlayerEvent {

    /** When it is checked. */
    public enum Action {
        /** They enter the group. */
        ENTERING,
        /** They leave the group. */
        EXITING
    }

    /** What happens to the item. */
    public enum Result {
        /** It stays. */
        ALLOW,
        /** It is taken away, the way the group's settings say (removed, dropped or kept in the vault). */
        REMOVE,
        /** The whole switch does not happen. */
        PREVENT
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryGroup group;
    private final ItemStack item;
    private final int slot;
    private final String pattern;
    private final Action action;
    private Result result;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player  whose inventory it is about
     * @param group   the group that restricts it
     * @param item    the item
     * @param slot    where it is: 0 to 35 the inventory, 36 to 39 the armour, 40 the off hand
     * @param pattern the rule of the group it matched
     * @param action  whether they leave or enter the group
     * @param result  what the group's settings say
     */
    public ItemRestrictionEvent(Player player, InventoryGroup group, ItemStack item, int slot, String pattern,
                                Action action, Result result) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.item = item.clone();
        this.slot = slot;
        this.pattern = Objects.requireNonNull(pattern, "pattern");
        this.action = Objects.requireNonNull(action, "action");
        this.result = Objects.requireNonNull(result, "result");
    }

    /**
     * The group that restricts it.
     *
     * @return the group
     */
    public InventoryGroup getGroup() {
        return group;
    }

    /**
     * The item.
     *
     * @return a copy
     */
    public ItemStack getItem() {
        return item.clone();
    }

    /**
     * Where it is: 0 to 35 the inventory, 36 to 39 the armour, 40 the off hand.
     *
     * @return the slot; -1 when not known
     */
    public int getSlot() {
        return slot;
    }

    /**
     * The rule of the group it matched.
     *
     * @return the rule
     */
    public String getPattern() {
        return pattern;
    }

    /**
     * Whether they leave or enter the group.
     *
     * @return the action
     */
    public Action getAction() {
        return action;
    }

    /**
     * What happens to the item.
     *
     * @return the result
     */
    public Result getResult() {
        return result;
    }

    /**
     * Decides what happens to the item.
     *
     * @param result the new result
     */
    public void setResult(Result result) {
        this.result = Objects.requireNonNull(result, "result");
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
