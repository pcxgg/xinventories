package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.CancellationException
import sh.pcx.ashlar.inventories.internal.config.SyncMode as ConfiguredSyncMode
import sh.pcx.ashlar.inventories.internal.model.ConflictStrategy
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * What of the `sync` configuration this version implements. Only Redis sync with
 * last-write-wins saves exists. PLUGIN_MESSAGING was removed from the documented options in 1.3.0
 * but is still parsed, so a config that names it is refused with a clear message instead of
 * falling back to REDIS.
 */
object SyncSupport {

    /** Why sync cannot start in [mode], or null when it is implemented. */
    fun modeError(mode: ConfiguredSyncMode): String? = when (mode) {
        ConfiguredSyncMode.REDIS -> null
        ConfiguredSyncMode.PLUGIN_MESSAGING ->
            "sync.mode PLUGIN_MESSAGING was removed in 1.3.0 (it never worked: plugin messages need a " +
                "player online on both servers, so they cannot carry a handoff); network sync is OFF. " +
                "Use REDIS, optionally with the Ashlar Inventories Velocity companion."
        ConfiguredSyncMode.MYSQL_NOTIFY ->
            "sync.mode MYSQL_NOTIFY is not implemented; network sync is OFF. Only REDIS is supported: " +
                "set sync.mode to REDIS, or sync.enabled to false to silence this."
    }

    /** A warning when [strategy] is configured but not implemented, or null. */
    fun conflictWarning(strategy: ConflictStrategy): String? =
        if (strategy == ConflictStrategy.LAST_WRITE_WINS) {
            null
        } else {
            "sync.conflicts.strategy $strategy is not implemented and merge-rules are ignored: " +
                "saves are last-write-wins (the server that saves a player last wins)."
        }

    /**
     * Runs [start] (the sync service's start-up) and returns what it returns, or null when it
     * throws anything at all: an exception, or a LinkageError such as a missing or mismatched
     * Redis class (a NoClassDefFoundError from a broken library download). Network sync is then
     * OFF with a clear console message and [cleanUp] runs, but the throwable does not reach the
     * plugin's enable, so the rest of Ashlar Inventories keeps running. Cancellation is passed on.
     */
    suspend fun <T : Any> startOrNull(start: suspend () -> T?, cleanUp: suspend () -> Unit = {}): T? =
        try {
            start()
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Throwable) {
            Logging.error(startFailure(e), e)
            try {
                cleanUp()
            } catch (@Suppress("TooGenericExceptionCaught") cleanUpError: Throwable) {
                Logging.debug { "Cleaning up after the failed sync start: $cleanUpError" }
            }
            null
        }

    /**
     * What a server does when network sync says another one saved [uuid]'s record of [group] (null:
     * any): drops its cached copies, the inventories' and the balance's, so neither a load nor an
     * inventory save here works from the older record.
     */
    fun onRemoteChange(storage: StorageService, economy: EconomyService?, uuid: java.util.UUID, group: String?) {
        storage.onRemoteUpdate(uuid, group)
        economy?.onRemoteUpdate(uuid, group)
    }

    /** The console message for a sync start-up that threw [e]. */
    fun startFailure(e: Throwable): String =
        "Network sync could not start (${e.javaClass.name}: ${e.message}); network sync is OFF " +
            "and this server keeps its inventories to itself. The rest of Ashlar Inventories runs normally. " +
            "Fix the cause and restart the server to turn sync back on."
}
