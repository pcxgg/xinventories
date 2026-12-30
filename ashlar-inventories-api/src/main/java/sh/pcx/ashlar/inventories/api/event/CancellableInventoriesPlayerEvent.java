package sh.pcx.ashlar.inventories.api.event;

import java.util.Objects;
import java.util.Optional;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;

/** An event about one online player that a listener may refuse, saying why. */
public abstract class CancellableInventoriesPlayerEvent extends InventoriesPlayerEvent implements Cancellable {

    private boolean cancelled;
    private String cancelReason = "";

    /**
     * Made by Ashlar Inventories.
     *
     * @param player whose inventory it is about
     */
    protected CancellableInventoriesPlayerEvent(Player player) {
        super(player);
    }

    @Override
    public final boolean isCancelled() {
        return cancelled;
    }

    @Override
    public final void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    /**
     * Says why you cancelled; it does not cancel. Shown to staff and given to the plugin that asked, where
     * there is one.
     *
     * @param plain plain text, no formatting
     */
    public final void setCancelReason(String plain) {
        cancelReason = Objects.requireNonNull(plain, "plain");
    }

    /**
     * Why it was cancelled.
     *
     * @return plain text; empty when nobody said
     */
    public final Optional<String> getCancelReason() {
        return cancelReason.isBlank() ? Optional.empty() : Optional.of(cancelReason);
    }
}
