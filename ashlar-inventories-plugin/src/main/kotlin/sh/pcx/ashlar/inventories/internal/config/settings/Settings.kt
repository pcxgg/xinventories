package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.ConfigSchema
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.Removed
import sh.pcx.mortar.core.config.sections.DebugSettings
import sh.pcx.mortar.core.config.sections.LanguageSettings
import sh.pcx.mortar.core.config.sections.MetricsSettings
import sh.pcx.mortar.core.config.sections.ServiceSettings
import sh.pcx.mortar.core.config.sections.StorageSettings

/**
 * config.yml. One file per section beside this one; the older layouts:
 *
 * - 1 (xInventories 1.1.0 to 1.2.1), 2 (1.3.0), 3 and 4 (1.3.1, never released): the same keys but
 *   for `economy.provider` and `gui`, which never did anything, `audit.log-saves` (3) and
 *   `ssl-verify` (4).
 * - 5 (2.0.0): Mortar's shapes of `storage`, `metrics` and the database sections.
 *
 * What the migrations of the annotations cannot say is done before the file is read, by
 * [sh.pcx.ashlar.inventories.internal.config.LegacyConfig].
 */
@ConfigSchema(
    version = 5,
    header = [
        "Ashlar Inventories (xInventories until 1.3)",
        "Documentation: https://docs.pcx.sh/xinventories",
    ],
)
@Removed(key = "economy.provider", since = 2)
@Removed(key = "gui", since = 2)
@Removed(key = "storage.postgresql.pool", since = 5)
data class Settings(
    @Comment(
        "Where the inventories are kept. Type: yaml, sqlite, mysql, mariadb or postgresql.",
        "mariadb uses the mysql settings below with MariaDB's own driver; the MariaDB and PostgreSQL",
        "drivers are downloaded and checked the first time they are needed.",
        "Changing table-prefix on a running database starts with empty tables: the old ones are not renamed.",
        "When storage cannot be reached (at start or later), Ashlar Inventories keeps running in protected",
        "mode: players keep what they carry, inventories are not switched, loaded or saved over, and",
        "waiting saves are kept in pending-writes.bin. /ashinv status shows it, and /ashinv reload applies",
        "corrected settings at once. Once storage answers, online players are brought up to date.",
    )
    @Default(
        "type: yaml", "table-prefix: xinventories_", "sqlite.file: data/inventories.db",
        "mysql.database: xinventories", "postgresql.database: xinventories",
        "pool.maximum-size: 10", "pool.minimum-idle: 2", "pool.connection-timeout: 30s",
    )
    val storage: StorageSettings,

    @Comment("How items are stored.")
    val items: ItemsSection,

    @Comment("Cache configuration")
    val cache: CacheSection,

    @Comment("Feature toggles")
    val features: FeaturesSection,

    @Comment(
        "Player State Defaults (PWI-style)",
        "What a group saves and restores when its settings in groups.yml do not say (and it has no parent",
        "group that does). A setting a group sets itself always wins.",
    )
    val player: PlayerSection,

    @Comment("Backup configuration")
    val backup: BackupSection,

    @Comment("Performance tuning")
    val performance: PerformanceSection,

    @Comment(
        "Inventory Versioning",
        "Track inventory changes over time for rollback capability.",
    )
    val versioning: VersioningSection,

    @Comment(
        "Death Recovery",
        "Preserve inventory on death for recovery.",
    )
    val deathRecovery: DeathRecoverySection,

    @Comment(
        "Inventory Locking",
        "Temporarily freeze player inventories.",
    )
    val locking: LockingSection,

    @Comment(
        "Shared Slots",
        "Slots that persist across all groups.",
    )
    val sharedSlots: SharedSlotsSection,

    @Comment(
        "Economy Integration",
        "Separate Vault economy balances per inventory group.",
    )
    val economy: EconomySection,

    @Comment(
        "Cross-Server Synchronization (Network Sync)",
        "Enable this for multi-server networks using BungeeCord/Velocity whose servers share one",
        "MySQL database. Requires Redis: it carries the per-player lock (only the server a player is",
        "on may load and save them) and tells the other servers to drop their cached copies.",
        "A player who joins while another server still holds their lock (it has not finished saving",
        "them) is disconnected with a message to rejoin; nothing is loaded or saved for them.",
    )
    val sync: SyncSection,

    @Comment(
        "Import sources that live in a database",
        "Where `/ashinv import` finds HuskSync's and MySQLPlayerDataBridge's data. Both keep one inventory",
        "per player across a network, so each has one source group (\"husksync\", \"mpdb\"). Nothing is",
        "read until an import is started. type: MYSQL, MARIADB or POSTGRESQL (HuskSync only).",
    )
    val importSources: ImportSourcesSection,

    @Comment(
        "Audit Logging",
        "Track all inventory modifications for security and debugging.",
    )
    val audit: AuditSection,

    @Comment(
        "Anti-Dupe Detection",
        "Detect potential item duplication exploits. Detections are logged, sent to admins and fired",
        "as DupeDetectionEvent. Checked on every group switch: switches faster than",
        "min-switch-interval-ms, and a group's stored inventory holding far more items on re-entry than",
        "the player left it with (the margin depends on sensitivity).",
        "Independently of this section, items cannot be dropped, picked up, clicked or used while a",
        "player's inventory is being switched.",
    )
    val antiDupe: AntiDupeSection,

    @Comment(
        "Discord Webhooks",
        "Post audit entries and anti-dupe detections to a Discord channel. Sending happens on a thread of",
        "its own: a slow or failing Discord never affects the game. Names and details are escaped, and the",
        "messages cannot ping anyone.",
    )
    val webhooks: WebhooksSection,

    @Comment(
        "Player Self-Service (/ashinv mine)",
        "What players may do with their own inventories. Each part also needs its permission",
        "(ashlar.inventories.command.mine, ashlar.inventories.command.mine.death; both default to false).",
    )
    val selfService: SelfServiceSection,

    @Comment(
        "Data Expiration",
        "Delete the stored data of players who have not played for a while. /ashinv expiration",
        "status|preview|run shows what would be deleted and runs it by hand.",
    )
    val expiration: ExpirationSection,

    @Comment("Group Checks While Players Stay In One World")
    val groupChecks: GroupChecksSection,

    @Comment(
        "Startup Branding",
        "Configure the startup banner and statistics display.",
    )
    val startup: StartupSection,

    @Comment(
        "PCX Service",
        "The PCX service (api.pcx.sh), which tells Ashlar Inventories about new releases and known problems. At",
        "start-up and every six hours Ashlar Inventories asks it one question: what is new for Ashlar Inventories.",
        "Nothing about this server is sent, nothing is downloaded or installed on its own, and when the",
        "service cannot be reached nothing changes. What it says is logged in the console, and players",
        "with the ashlar.inventories.notify permission are told when they join. /ashinv reload applies these",
        "switches at once: a check switched on asks right away.",
    )
    val service: ServiceSettings,

    @Comment("Anonymous usage statistics (https://bstats.org/plugin/bukkit/xInventories/29163).")
    val metrics: MetricsSettings,

    val language: LanguageSettings,

    val debug: DebugSettings,
)
