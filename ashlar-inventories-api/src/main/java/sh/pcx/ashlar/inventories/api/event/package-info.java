/**
 * What happens to players' inventories, as Bukkit events.
 *
 * <p>Except {@link sh.pcx.ashlar.inventories.api.event.PlayerDataModifyEvent}, each is a synchronous event
 * fired on the thread that owns the player (the main thread, on Folia their region's), so a listener may
 * touch that player and nobody else. The cancellable ones fire before anything has changed: cancelled, the
 * player keeps exactly what they have. The others tell what is done or about to be done and cannot be
 * stopped. Snapshots are copies; changing one changes nothing.
 *
 * <p>Ashlar Inventories makes these events. Their constructors are public for tests and may change.
 */
package sh.pcx.ashlar.inventories.api.event;
