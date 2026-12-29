package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.OneOf
import sh.pcx.mortar.config.Secret

/** `sync` in config.yml. */
data class SyncSection(
    @Comment("Enable cross-server sync")
    @Default("false")
    val enabled: Boolean,

    @Comment(
        "Sync mode. Only REDIS is implemented (Redis holds the per-player lock and the handoff",
        "record). Any other value keeps sync OFF and logs an error at startup.",
    )
    @Default("REDIS") @OneOf("REDIS", "PLUGIN_MESSAGING", "MYSQL_NOTIFY")
    val mode: String,

    @Comment("Unique identifier for this server (must be different on each server)")
    @Default("server-1")
    val serverId: String,

    @Comment("Redis connection settings")
    val redis: SyncRedisSection,

    @Comment(
        "Conflict resolution when the same player is modified on multiple servers.",
        "NOT IMPLEMENTED YET: saves are always last-write-wins (the lock above is what keeps two",
        "servers from saving the same player). MERGE and PROMPT_ADMIN only log a warning at startup,",
        "and merge-rules are ignored.",
    )
    val conflicts: SyncConflictsSection,

    @Comment("Per-player lock")
    val transferLock: SyncTransferLockSection,

    @Comment("Heartbeat for server health monitoring")
    val heartbeat: SyncHeartbeatSection,

    @Comment(
        "Listen for the optional Velocity companion (xInventories-Velocity jar, installed on the proxy),",
        "which announces server switches. With it, the server a player is leaving saves and writes",
        "their inventory as the switch starts, and a server warns when players switch to it while sync",
        "is off. Only turn this on when the companion is installed: it drops players' own messages on",
        "its channel, so without it a client could send fake notices (each costs at most one save).",
        "Works with sync on or off; the handoff itself does not depend on it.",
    )
    @Default("false")
    val proxyCompanion: Boolean,
)

/** `sync.heartbeat` in config.yml. */
data class SyncHeartbeatSection(
    @Comment("Interval in seconds between heartbeats")
    @Default("30")
    val intervalSeconds: Int,

    @Comment("Timeout in seconds before considering a server dead")
    @Default("90")
    val timeoutSeconds: Int,
)

/** `sync.transfer-lock` in config.yml. */
data class SyncTransferLockSection(
    @Comment("Announce lock hand-overs to the other servers (no effect on normal joins and quits)")
    @Default("true")
    val enabled: Boolean,

    @Comment(
        "How long a joining player waits for another server to release their lock, and the lock's",
        "lifetime in Redis. A server refreshes the locks of its players every third of this, so a",
        "crashed server's locks expire after it.",
    )
    @Default("10")
    val timeoutSeconds: Int,
)

/** `sync.conflicts` in config.yml. */
data class SyncConflictsSection(
    @Comment("Strategy: LAST_WRITE_WINS (the only one that is implemented)")
    @Default("LAST_WRITE_WINS") @OneOf("LAST_WRITE_WINS", "MERGE", "PROMPT_ADMIN")
    val strategy: String,

    @Comment("Merge rules (would be used by MERGE; currently ignored)")
    val mergeRules: SyncConflictsMergeRulesSection,
)

/** `sync.conflicts.merge-rules` in config.yml. */
data class SyncConflictsMergeRulesSection(
    @Comment("How to merge inventory: NEWER, OLDER, CURRENT_SERVER")
    @Default("NEWER")
    val inventory: String,

    @Comment("How to merge experience: HIGHER, LOWER, NEWER, OLDER")
    @Default("HIGHER")
    val experience: String,

    @Comment("How to merge health: HIGHER, LOWER, CURRENT_SERVER, NEWER")
    @Default("CURRENT_SERVER")
    val health: String,

    @Comment("How to merge potion effects: UNION, INTERSECTION, NEWER")
    @Default("UNION")
    val potionEffects: String,
)

/** `sync.redis` in config.yml. */
data class SyncRedisSection(
    @Default("localhost")
    val host: String,

    @Default("6379")
    val port: Int,

    @Secret @Default("")
    val password: String,

    @Comment("Redis pub/sub channel for sync messages")
    @Default("xinventories:sync")
    val channel: String,

    @Comment("Connection timeout in milliseconds")
    @Default("5000")
    val timeout: Int,
)
