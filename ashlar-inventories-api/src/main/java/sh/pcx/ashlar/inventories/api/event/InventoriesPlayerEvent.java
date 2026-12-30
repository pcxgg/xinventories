package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;

/** An event about one online player, on the thread that owns them. */
public abstract class InventoriesPlayerEvent extends Event {

    private final Player player;

    /**
     * Made by Ashlar Inventories.
     *
     * @param player whose inventory it is about
     */
    protected InventoriesPlayerEvent(Player player) {
        this.player = Objects.requireNonNull(player, "player");
    }

    /**
     * Whose inventory it is about.
     *
     * @return the player
     */
    public final Player getPlayer() {
        return player;
    }
}
