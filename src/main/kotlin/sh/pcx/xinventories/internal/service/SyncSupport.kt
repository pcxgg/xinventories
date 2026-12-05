package sh.pcx.xinventories.internal.service

import sh.pcx.xinventories.internal.config.SyncMode as ConfiguredSyncMode
import sh.pcx.xinventories.internal.model.ConflictStrategy

/**
 * What of the `sync` configuration this version implements. Only Redis sync with
 * last-write-wins saves exists; the other values are accepted by the parser but would do nothing.
 */
object SyncSupport {

    /** Why sync cannot start in [mode], or null when it is implemented. */
    fun modeError(mode: ConfiguredSyncMode): String? = when (mode) {
        ConfiguredSyncMode.REDIS -> null
        ConfiguredSyncMode.PLUGIN_MESSAGING, ConfiguredSyncMode.MYSQL_NOTIFY ->
            "sync.mode $mode is not implemented; network sync is OFF. Only REDIS is supported: " +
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
