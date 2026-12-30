package sh.pcx.ashlar.inventories.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** A lock on a player's whole inventory: they cannot move, drop or pick up items while it holds. */
public interface InventoryLock {

    /**
     * Any thread. Whose inventory it is.
     *
     * @return the player's UUID
     */
    UUID playerId();

    /**
     * Any thread. The player who locked it.
     *
     * @return their UUID; empty for the console and for plugins
     */
    Optional<UUID> lockedBy();

    /**
     * Any thread. When it was locked.
     *
     * @return the moment
     */
    Instant lockedAt();

    /**
     * Any thread. When it ends by itself.
     *
     * @return the moment, or empty when it holds until someone unlocks it
     */
    Optional<Instant> expiresAt();

    /**
     * Any thread. The reason shown to the player.
     *
     * @return plain text, or empty
     */
    Optional<String> reason();
}
