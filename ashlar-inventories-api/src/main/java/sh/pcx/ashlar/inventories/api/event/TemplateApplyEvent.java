package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import sh.pcx.ashlar.inventories.api.InventoryGroup;

/** A template's items are about to be given to the player. */
public class TemplateApplyEvent extends CancellableInventoriesPlayerEvent {

    /** What brought it about. */
    public enum Reason {
        /** Their first time in the group. */
        FIRST_ENTRY,
        /** They entered the group. */
        ENTRY,
        /** Staff applied it. */
        MANUAL,
        /** Anything else. */
        OTHER
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final InventoryGroup group;
    private final String template;
    private final Reason reason;
    private boolean clearFirst;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player   whose inventory it is about
     * @param group    the group it is applied for
     * @param template the template's name
     * @param reason   why it is applied
     * @param clearFirst whether their inventory and ender chest are emptied first
     */
    public TemplateApplyEvent(Player player, InventoryGroup group, String template, Reason reason, boolean clearFirst) {
        super(player);
        this.group = Objects.requireNonNull(group, "group");
        this.template = Objects.requireNonNull(template, "template");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.clearFirst = clearFirst;
    }

    /**
     * The group it is applied for.
     *
     * @return the group
     */
    public InventoryGroup getGroup() {
        return group;
    }

    /**
     * The template's name.
     *
     * @return the name
     */
    public String getTemplate() {
        return template;
    }

    /**
     * Why it is applied.
     *
     * @return the reason
     */
    public Reason getReason() {
        return reason;
    }

    /**
     * Whether their inventory and ender chest are emptied first. Emptied items are gone.
     *
     * @return true when they are
     */
    public boolean isClearFirst() {
        return clearFirst;
    }

    /**
     * Decides whether their inventory and ender chest are emptied first.
     *
     * @param clearFirst true to empty them
     */
    public void setClearFirst(boolean clearFirst) {
        this.clearFirst = clearFirst;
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
