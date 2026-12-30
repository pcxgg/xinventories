package sh.pcx.ashlar.inventories.api;

import java.util.Optional;

/** What came of a switch asked for with {@link AshlarInventoriesApi#switchInventory}. */
public interface SwitchResult {

    /** The outcomes. In every one but {@link #SWITCHED} the player keeps exactly what they carry. */
    enum Status {
        /** Their old inventory is stored and they carry the other group's now. */
        SWITCHED,
        /** They held that group's inventory already. */
        ALREADY_THERE,
        /** They are not online on this server. */
        NOT_ONLINE,
        /** There is no such group. */
        UNKNOWN_GROUP,
        /** They have a bypass: no group's inventory is theirs. */
        BYPASSED,
        /** Which group's inventory they carry is not known (still joining, or it could not be loaded). */
        HELD,
        /** A plugin or a restriction refused it, or their old inventory could not be stored. */
        REFUSED
    }

    /**
     * Any thread. The outcome.
     *
     * @return the status
     */
    Status status();

    /**
     * Any thread. Whether the player carries the group's inventory now.
     *
     * @return true for {@link Status#SWITCHED} and {@link Status#ALREADY_THERE}
     */
    default boolean holdsGroup() {
        return status() == Status.SWITCHED || status() == Status.ALREADY_THERE;
    }

    /**
     * Any thread. Why another plugin refused, when it said so.
     *
     * @return plain text, or empty
     */
    Optional<String> reason();
}
