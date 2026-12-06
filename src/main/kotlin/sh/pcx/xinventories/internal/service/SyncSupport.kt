package sh.pcx.xinventories.internal.service

import sh.pcx.xinventories.internal.config.SyncMode as ConfiguredSyncMode
import sh.pcx.xinventories.internal.model.ConflictStrategy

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
                "Use REDIS, optionally with the xInventories Velocity companion."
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
}
