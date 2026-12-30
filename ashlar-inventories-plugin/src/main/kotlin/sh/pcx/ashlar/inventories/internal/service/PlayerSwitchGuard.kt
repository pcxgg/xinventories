package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.CompletableDeferred
import sh.pcx.mortar.core.queue.PlayerQueue
import sh.pcx.mortar.core.queue.QueueThreads
import sh.pcx.mortar.core.queue.QueueTimer
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * Orders the inventory operations of each player (join load, world and gamemode switches, quit
 * save) one after another, on a [PlayerQueue] of their own, and tells whether one is in flight.
 *
 * Without it a second switch could start while the first was suspended on storage, and both
 * would read and write the same player and records in an interleaved order (A->B->A quickly: the
 * B->A save could capture the A inventory that had not been replaced yet and store it as B).
 *
 * [withLock] counts the caller as in flight from the moment it is called, before it suspends to
 * wait for its turn, and a turn nobody else holds is taken without suspending. A Bukkit event
 * handler that launches the operation on the main-thread dispatcher therefore marks the player
 * busy within the event itself, so the interaction guard (see SwitchGuardListener) blocks drops,
 * clicks and pickups from that tick on.
 *
 * Mortar's shared queue (`mortar.players()`) is not used: it ends an operation that takes longer
 * than its timeout, wherever it is, and refuses new ones as soon as the plugin stops. A switch
 * that was cut between saving one inventory and applying the next would leave the player with the
 * wrong one, and an outage may hold a switch for minutes; quits are saved while the plugin stops.
 *
 * Not reentrant: an operation must not call another guarded operation for the same player.
 */
class PlayerSwitchGuard {

    // Steps only hand the turn over (nothing of the operation runs in them), so they run inline.
    private val queue: PlayerQueue = PlayerQueue.builder(NoServerSteps)
        .name("Ashlar Inventories switches")
        .workers(Runnable::run)
        .timer(NoTimeouts)
        .maxQueuedPerPlayer(Int.MAX_VALUE)
        .build()

    /** True while an operation for [uuid] runs or waits for its turn. */
    fun isBusy(uuid: UUID): Boolean = queue.isBusy(uuid)

    /** Number of operations for [uuid] running or waiting (for tests and diagnostics). */
    fun inFlight(uuid: UUID): Int = queue.busy().firstOrNull { it.player() == uuid }?.let { 1 + it.waiting().size } ?: 0

    /** The players with an operation running or waiting (the plugin's disable waits for them). */
    fun busyPlayers(): Set<UUID> = queue.busy().mapTo(HashSet()) { it.player() }

    /** Runs [block] after every earlier operation for [uuid] has finished. */
    suspend fun <T> withLock(uuid: UUID, block: suspend () -> T): T {
        val turn = CompletableDeferred<Unit>()
        val finished = CompletableFuture<Void?>()
        val waiting = queue.queue(uuid, "inventory operation") { steps ->
            steps.thenAwait<Void?> {
                turn.complete(Unit)
                finished
            }
        }
        try {
            turn.await()
            return block()
        } finally {
            // Cancelled while it waited: the operation leaves the line, and its turn ends at once if it just came.
            if (!turn.isCompleted) waiting.cancel()
            finished.complete(null)
        }
    }

    /** The operations themselves choose their threads (coroutine dispatchers); the queue needs none. */
    private object NoServerSteps : QueueThreads {
        override fun server(task: Runnable) = error("no server steps are queued here")
        override fun player(player: UUID, task: Runnable, gone: Runnable) = error("no player steps are queued here")
        override fun isServerThread() = false
        override fun online(player: UUID) = false
        override fun ownsServer() = false
        override fun ownsPlayer(player: UUID) = false
    }

    private object NoTimeouts : QueueTimer {
        override fun nanos(): Long = System.nanoTime()
        override fun after(delay: Duration, task: Runnable) = QueueTimer.Cancellable { }
    }
}
