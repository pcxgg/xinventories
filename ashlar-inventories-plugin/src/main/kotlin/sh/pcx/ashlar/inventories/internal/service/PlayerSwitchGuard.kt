package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Orders the inventory operations of each player (join load, world and gamemode switches, quit
 * save) one after another, and tells whether one is in flight.
 *
 * Without it a second switch could start while the first was suspended on storage, and both
 * would read and write the same player and records in an interleaved order (A->B->A quickly: the
 * B->A save could capture the A inventory that had not been replaced yet and store it as B).
 *
 * [withLock] counts the caller as in flight from the moment it is called, before it suspends to
 * wait for its turn. A Bukkit event handler that launches the operation on the main-thread
 * dispatcher therefore marks the player busy within the event itself, so the interaction guard
 * (see SwitchGuardListener) blocks drops, clicks and pickups from that tick on.
 *
 * Not reentrant: an operation must not call another guarded operation for the same player.
 */
class PlayerSwitchGuard {

    private class Lane {
        val mutex = Mutex()
        var inFlight = 0 // guarded by the map's per-key lock (compute)
    }

    private val lanes = ConcurrentHashMap<UUID, Lane>()

    /** True while an operation for [uuid] runs or waits for its turn. */
    fun isBusy(uuid: UUID): Boolean = lanes.containsKey(uuid)

    /** Number of operations for [uuid] running or waiting (for tests and diagnostics). */
    fun inFlight(uuid: UUID): Int = lanes[uuid]?.inFlight ?: 0

    /** The players with an operation running or waiting (the plugin's disable waits for them). */
    fun busyPlayers(): Set<UUID> = lanes.keys.toSet()

    /** Runs [block] after every earlier operation for [uuid] has finished. */
    suspend fun <T> withLock(uuid: UUID, block: suspend () -> T): T {
        val lane = lanes.compute(uuid) { _, existing -> (existing ?: Lane()).also { it.inFlight++ } }!!
        try {
            return lane.mutex.withLock { block() }
        } finally {
            // The last one out removes the lane; the next operation starts a fresh one.
            lanes.computeIfPresent(uuid) { _, current ->
                current.inFlight--
                if (current.inFlight == 0) null else current
            }
        }
    }
}
