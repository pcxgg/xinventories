/**
 * The public API of Ashlar Inventories. Everything in this package and in
 * {@code sh.pcx.ashlar.inventories.api.event} is stable within a major version; every other package,
 * table, file and plugin message of Ashlar Inventories is internal.
 *
 * <p>Start at {@link sh.pcx.ashlar.inventories.api.AshlarInventoriesApi}.
 *
 * <p>No method returns null: a single value that may be absent is an {@code Optional}, a collection is
 * empty. Parameters are never null. Lists, sets and maps are unmodifiable copies, and the item stacks in
 * them are copies as well. Do not implement the interfaces: methods are added in minor versions.
 *
 * <p>The first words of each method's documentation say where it may be called:
 * <ul>
 *   <li><b>Any thread</b>: it does not block; a future does the rest.</li>
 *   <li><b>Cached, any thread</b>: answered from memory, on any thread.</li>
 *   <li><b>Owner thread</b>: the thread that owns the player: the main thread, on Folia their region's.</li>
 * </ul>
 * Futures complete on a background thread of Ashlar Inventories. Move to your own thread with your
 * scheduler, and never wait for one on a server thread.
 *
 * <p>"There is nothing" (an empty answer), "the storage is down"
 * ({@link sh.pcx.ashlar.inventories.api.StorageUnavailableException}) and "not running"
 * ({@link sh.pcx.ashlar.inventories.api.NotRunningException}) stay three different answers. Never treat the
 * second as the first: a player's items are there, they just cannot be read now.
 *
 * <p>Enums may gain constants in a minor version: give a {@code switch} a {@code default}.
 */
package sh.pcx.ashlar.inventories.api;
