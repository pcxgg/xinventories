package sh.pcx.ashlar.inventories.api;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.plugin.Plugin;

/**
 * The entry point of Ashlar Inventories' API. Ashlar Inventories implements it; do not implement it
 * yourself, methods are added in minor versions.
 *
 * <pre>
 * // now or when Ashlar Inventories starts, and again after its reload
 * AshlarInventoriesApi.whenAvailable(this, api -&gt; this.inventories = api);
 * </pre>
 *
 * The events are in {@code sh.pcx.ashlar.inventories.api.event}.
 */
public interface AshlarInventoriesApi {

    /** The version of this API, as the classes you compile against have it. */
    String API_VERSION = "2.0.0";

    /**
     * Any thread. The running Ashlar Inventories.
     *
     * @return the API; hold it no longer than you need, a reload of the plugin replaces it
     * @throws NotRunningException when Ashlar Inventories is not installed or not running
     */
    static AshlarInventoriesApi get() {
        return find().orElseThrow(() -> new NotRunningException("Ashlar Inventories is "
                + (Bukkit.getPluginManager().getPlugin("Ashlar-Inventories") == null
                        ? "not installed" : "installed but not running")));
    }

    /**
     * Any thread. The running Ashlar Inventories, if there is one.
     *
     * @return the API, or empty when it is not installed or not running
     */
    static Optional<AshlarInventoriesApi> find() {
        return Optional.ofNullable(Bukkit.getServicesManager().load(AshlarInventoriesApi.class));
    }

    /**
     * Main thread (the global thread on Folia). Runs {@code action} now when Ashlar Inventories runs, and
     * each time it starts from now on, until {@code plugin} is disabled. Soft-depend on
     * {@code Ashlar-Inventories} so that its classes are there.
     *
     * @param plugin your plugin
     * @param action gets the API; the earlier one is of no use from then on
     */
    static void whenAvailable(Plugin plugin, Consumer<? super AshlarInventoriesApi> action) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(action, "action");
        Bukkit.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void on(ServiceRegisterEvent event) {
                if (event.getProvider().getService() == AshlarInventoriesApi.class) {
                    action.accept((AshlarInventoriesApi) event.getProvider().getProvider());
                }
            }
        }, plugin);
        find().ifPresent(action);
    }

    /**
     * Any thread. The version of this API the running Ashlar Inventories implements. Check it before you
     * call a method newer than the oldest version you support.
     *
     * @return the version, such as {@code 2.0.0}
     */
    String apiVersion();

    // ---- groups (read-only: they are the server owner's, in groups.yml) ------------------------------

    /**
     * Cached, any thread. Every group.
     *
     * @return the groups
     */
    List<InventoryGroup> groups();

    /**
     * Cached, any thread. One group.
     *
     * @param name its name, as in {@code groups.yml}
     * @return the group, or empty when there is none of that name
     */
    Optional<InventoryGroup> group(String name);

    /**
     * Cached, any thread. The group a world belongs to by {@code groups.yml} alone. Regions and conditions
     * can put a player in another one: {@link #groupFor}.
     *
     * @param world a world
     * @return its group; the default group when none names it
     */
    InventoryGroup groupOf(World world);

    /**
     * Owner thread. The group whose inventory {@code player} would get in {@code world}, with their
     * permissions, placeholders and the schedule taken into account; in the world they are in, also the
     * region they stand in.
     *
     * @param player an online player
     * @param world  a world
     * @return the group
     * @throws IllegalStateException on another thread
     */
    InventoryGroup groupFor(Player player, World world);

    /**
     * Cached, any thread. The group whose inventory the player carries now. During a switch it is the old
     * one until the items are exchanged.
     *
     * @param player a player's UUID
     * @return the group; empty when they are not online, have a bypass, or it is not known ({@link #isHeld})
     */
    Optional<InventoryGroup> currentGroup(UUID player);

    /**
     * Cached, any thread. Whether the player is online but what they carry cannot be counted as any group's
     * inventory now: they are joining or being switched, their record could not be read, or the storage is
     * down. Give and take no items meanwhile.
     *
     * @param player a player's UUID
     * @return true while it is so; false for a player who is not online
     */
    boolean isHeld(UUID player);

    // ---- inventories ---------------------------------------------------------------------------------

    /**
     * Owner thread. What an online player carries now.
     *
     * @param player an online player
     * @return the snapshot; empty while they hold no group's inventory (a bypass, or {@link #isHeld})
     * @throws IllegalStateException on another thread
     */
    Optional<InventorySnapshot> currentSnapshot(Player player);

    /**
     * Any thread. The stored inventory of a player in a group, the most recently saved one when the group
     * keeps one for each gamemode. For the group an online player holds, that is their last save, not what
     * they carry now.
     *
     * @param player a player's UUID
     * @param group  the group's name
     * @return the snapshot, or empty when nothing is stored; fails with {@link StorageUnavailableException}
     */
    CompletableFuture<Optional<InventorySnapshot>> snapshot(UUID player, String group);

    /**
     * Any thread. As {@link #snapshot(UUID, String)}, for one gamemode of a group that separates them.
     *
     * @param player   a player's UUID
     * @param group    the group's name
     * @param gameMode the gamemode
     * @return the snapshot, or empty when nothing is stored; fails with {@link StorageUnavailableException}
     */
    CompletableFuture<Optional<InventorySnapshot>> snapshot(UUID player, String group, GameMode gameMode);

    /**
     * Any thread. The groups a player has a stored inventory in, removed groups included.
     *
     * @param player a player's UUID
     * @return group names; fails with {@link StorageUnavailableException}
     */
    CompletableFuture<Set<String>> storedGroups(UUID player);

    /**
     * Any thread. Stores what the player carries and gives them their inventory of {@code group}, as one
     * step no other switch, join or quit can come between. When anything is unclear it does nothing and
     * says so. It lasts until the player changes worlds, regions or conditions as usual.
     *
     * @param caller your plugin; the audit log names it
     * @param player a player's UUID
     * @param group  the group's name
     * @return what came of it; fails with {@link StorageUnavailableException} when the storage is down
     */
    CompletableFuture<SwitchResult> switchInventory(Plugin caller, UUID player, String group);

    // ---- locks ---------------------------------------------------------------------------------------

    /**
     * Cached, any thread. The lock on a player's inventory.
     *
     * @param player a player's UUID
     * @return the lock, or empty
     */
    Optional<InventoryLock> lockOf(UUID player);

    /**
     * Cached, any thread. Every lock.
     *
     * @return the locks
     */
    List<InventoryLock> locks();

    /**
     * Owner thread. Locks a player's inventory until someone unlocks it. For a player who is not online, any
     * thread will do.
     *
     * @param caller your plugin; the audit log names it
     * @param player a player's UUID
     * @param reason plain text shown to them; may be empty
     * @return the lock; empty when a plugin refused it or locking is turned off
     * @throws IllegalStateException on another server thread; use {@link #lockAsync(Plugin, UUID, String)}
     */
    Optional<InventoryLock> lock(Plugin caller, UUID player, String reason);

    /**
     * Owner thread. As {@link #lock(Plugin, UUID, String)}, for a time.
     *
     * @param caller   your plugin; the audit log names it
     * @param player   a player's UUID
     * @param reason   plain text shown to them; may be empty
     * @param duration how long, more than zero
     * @return the lock; empty when a plugin refused it or locking is turned off
     * @throws IllegalStateException on another server thread; use {@link #lockAsync(Plugin, UUID, String, Duration)}
     */
    Optional<InventoryLock> lock(Plugin caller, UUID player, String reason, Duration duration);

    /**
     * Any thread. As {@link #lock(Plugin, UUID, String)}.
     *
     * @param caller your plugin; the audit log names it
     * @param player a player's UUID
     * @param reason plain text shown to them; may be empty
     * @return the lock; empty when a plugin refused it or locking is turned off
     */
    CompletableFuture<Optional<InventoryLock>> lockAsync(Plugin caller, UUID player, String reason);

    /**
     * Any thread. As {@link #lock(Plugin, UUID, String, Duration)}.
     *
     * @param caller   your plugin; the audit log names it
     * @param player   a player's UUID
     * @param reason   plain text shown to them; may be empty
     * @param duration how long, more than zero
     * @return the lock; empty when a plugin refused it or locking is turned off
     */
    CompletableFuture<Optional<InventoryLock>> lockAsync(Plugin caller, UUID player, String reason, Duration duration);

    /**
     * Any thread. Removes a lock, whoever set it.
     *
     * @param caller your plugin; the audit log names it
     * @param player a player's UUID
     * @return whether there was one
     */
    boolean unlock(Plugin caller, UUID player);

    // ---- balances and names --------------------------------------------------------------------------

    /**
     * Any thread. A player's balance in a group, where the server keeps one for each group. Take and give
     * money through Vault, never through this API.
     *
     * @param player a player's UUID
     * @param group  the group's name
     * @return the balance; empty when balances are not kept by group or there is no such group; fails with
     *         {@link StorageUnavailableException}
     */
    CompletableFuture<Optional<BigDecimal>> balance(UUID player, String group);

    /**
     * Cached, any thread. The UUID of a player who is online or has a stored inventory.
     *
     * @param name a player's name, in any case
     * @return their UUID, or empty when nobody of that name is known; the network is never asked
     */
    Optional<UUID> lookup(String name);
}
