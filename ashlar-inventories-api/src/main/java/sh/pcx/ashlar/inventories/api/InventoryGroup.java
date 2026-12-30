package sh.pcx.ashlar.inventories.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** An inventory group as it was when asked for: worlds whose players share one inventory. */
public interface InventoryGroup {

    /**
     * Any thread. The name in {@code groups.yml}, which also names the group's records.
     *
     * @return the name
     */
    String name();

    /**
     * Any thread. The worlds listed by name.
     *
     * @return world names; {@link #worldPatterns()} may match more
     */
    Set<String> worlds();

    /**
     * Any thread. The regular expressions that take in further worlds.
     *
     * @return the patterns, in their order
     */
    List<String> worldPatterns();

    /**
     * Any thread. Which group wins when several match a world: the highest.
     *
     * @return the priority
     */
    int priority();

    /**
     * Any thread. The group this one takes its settings from.
     *
     * @return the parent's name, or empty
     */
    Optional<String> parent();

    /**
     * Any thread. Whether worlds of no other group belong to it.
     *
     * @return true for the default group
     */
    boolean isDefault();
}
