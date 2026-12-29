package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.internal.model.ConflictStrategy
import sh.pcx.ashlar.inventories.internal.model.ItemConfig
import sh.pcx.ashlar.inventories.internal.model.MergeRule
import sh.pcx.ashlar.inventories.internal.model.MergeRules
import sh.pcx.ashlar.inventories.internal.model.SharedSlotEntry
import sh.pcx.ashlar.inventories.internal.model.SharedSlotsConfig
import sh.pcx.ashlar.inventories.internal.model.SlotMode

/**
 * Main configuration model (config.yml).
 */
data class MainConfig(
    val storage: StorageConfig = StorageConfig(),
    val cache: CacheConfig = CacheConfig(),
    val features: FeaturesConfig = FeaturesConfig(),
    val player: PlayerConfig = PlayerConfig(),
    val backup: BackupConfig = BackupConfig(),
    val performance: PerformanceConfig = PerformanceConfig(),
    val versioning: VersioningConfig = VersioningConfig(),
    val deathRecovery: DeathRecoveryConfig = DeathRecoveryConfig(),
    val locking: LockingConfig = LockingConfig(),
    val sharedSlots: SharedSlotsConfigSection = SharedSlotsConfigSection(),
    val economy: EconomyConfig = EconomyConfig(),
    val sync: NetworkSyncConfig = NetworkSyncConfig(),
    val startup: StartupConfig = StartupConfig(),
    val audit: AuditConfig = AuditConfig(),
    val antiDupe: AntiDupeConfig = AntiDupeConfig(),
    val groupChecks: GroupChecksConfig = GroupChecksConfig(),
    val webhooks: WebhookConfig = WebhookConfig(),
    val selfService: SelfServiceConfig = SelfServiceConfig(),
    /** Deleting the data of players who have not played for a while. */
    val expiration: ExpirationSettings = ExpirationSettings(),
    /** Where the importers find HuskSync's and MySQLPlayerDataBridge's databases. */
    val importSources: ImportSourcesConfig = ImportSourcesConfig(),
    /** The PCX service (api.pcx.sh): update notice, announcements, changelog, translations, reports. */
    val service: ServiceConfig = ServiceConfig(),
    /** Language of player messages: "en" (lang/en.yml) or the code of another lang/<code>.yml. */
    val language: String = MessagesConfig.ENGLISH,
    val metrics: Boolean = true,
    val debug: Boolean = false
)

/**
 * Global player settings defaults.
 * These settings are used as defaults for all groups and can be overridden per-group.
 */
data class PlayerConfig(
    val saveHealth: Boolean = true,
    val saveHunger: Boolean = true,
    val saveSaturation: Boolean = true,
    val saveExhaustion: Boolean = true,
    val saveExperience: Boolean = true,
    val savePotionEffects: Boolean = true,
    val saveEnderChest: Boolean = true,
    val saveInventory: Boolean = true,
    val saveGameMode: Boolean = false,
    val saveFlying: Boolean = true,
    val saveAllowFlight: Boolean = true,
    val saveFallDistance: Boolean = true,
    val saveFireTicks: Boolean = true,
    val saveMaximumAir: Boolean = true,
    val saveRemainingAir: Boolean = true,
    val saveDisplayName: Boolean = false,
    val saveStatistics: Boolean = false,
    val saveAdvancements: Boolean = false,
    val saveRecipes: Boolean = false
) {
    /**
     * Converts to GroupSettings with all values set.
     */
    fun toGroupSettings(): sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings {
        return sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings(
            saveHealth = saveHealth,
            saveHunger = saveHunger,
            saveSaturation = saveSaturation,
            saveExhaustion = saveExhaustion,
            saveExperience = saveExperience,
            savePotionEffects = savePotionEffects,
            saveEnderChest = saveEnderChest,
            saveInventory = saveInventory,
            saveGameMode = saveGameMode,
            saveFlying = saveFlying,
            saveAllowFlight = saveAllowFlight,
            saveFallDistance = saveFallDistance,
            saveFireTicks = saveFireTicks,
            saveMaximumAir = saveMaximumAir,
            saveRemainingAir = saveRemainingAir,
            saveDisplayName = saveDisplayName,
            saveStatistics = saveStatistics,
            saveAdvancements = saveAdvancements,
            saveRecipes = saveRecipes
        )
    }
}

/**
 * Economy integration configuration for per-group economy balances.
 */
data class EconomyConfig(
    /** Whether economy integration is enabled */
    val enabled: Boolean = true,
    /** Whether to separate balances by group */
    val separateByGroup: Boolean = true
)

data class StorageConfig(
    val type: StorageType = StorageType.YAML,
    val sqlite: SqliteConfig = SqliteConfig(),
    /** The `mysql` section; also used for MariaDB. */
    val mysql: SqlServerConfig = SqlServerConfig(),
    val postgresql: SqlServerConfig = SqlServerConfig(port = 5432, username = "postgres"),
    /** Prepended to every SQL table name; validated by SqlSchema.validatePrefix. */
    val tablePrefix: String = SqlSchema.DEFAULT_PREFIX,
    /** The item format records are written in (on Spigot always bukkit, see ItemCodec.effectiveFormat). */
    val itemFormat: ItemFormat = ItemFormat.BUKKIT,
    /** Rewrite the records in other formats once at startup after [itemFormat] changed, after a backup. */
    val migrateItemFormat: Boolean = true
)

data class SqliteConfig(
    val file: String = "data/inventories.db"
)

/** Connection settings of a database server (MySQL, MariaDB, PostgreSQL). */
data class SqlServerConfig(
    val host: String = "localhost",
    val port: Int = 3306,
    val database: String = "xinventories",
    val username: String = "root",
    val password: String = "",
    val pool: PoolConfig = PoolConfig(),
    /** Encrypt the connection. */
    val useSsl: Boolean = false,
    /**
     * With [useSsl]: check the server's certificate against Java's trusted authorities (or the
     * trust store `properties` name) and its name against [host]. Off encrypts without checking.
     */
    val sslVerify: Boolean = true,
    /** Extra JDBC URL parameters, `key=value&key=value`; they override the plugin's own. */
    val properties: String = "",
    /** With [sslVerify]: certificates to trust besides Java's own (PEM, PKCS12 or JKS; see Mortar's `trust-store`). */
    val trustStore: String = "",
    val trustStorePassword: String = ""
)

/** The MySQL settings: the name the class had before PostgreSQL and MariaDB used it too. */
typealias MysqlConfig = SqlServerConfig

data class PoolConfig(
    val maximumPoolSize: Int = 10,
    val minimumIdle: Int = 2,
    val connectionTimeout: Long = 30000,
    val idleTimeout: Long = 600000,
    val maxLifetime: Long = 1800000
)

data class CacheConfig(
    val enabled: Boolean = true,
    val maxSize: Int = 1000,
    val ttlMinutes: Int = 30,
    val writeBehindSeconds: Int = 5
)

data class FeaturesConfig(
    val separateGamemodeInventories: Boolean = true,
    val saveOnWorldChange: Boolean = true,
    val saveOnGamemodeChange: Boolean = true,
    val asyncSaving: Boolean = true,
    val clearOnDeath: Boolean = false,
    val adminNotifications: Boolean = true
)

data class BackupConfig(
    val autoBackup: Boolean = true,
    val intervalHours: Int = 24,
    val maxBackups: Int = 7,
    val compression: Boolean = true,
    val directory: String = "backups"
)

data class PerformanceConfig(
    val batchSize: Int = 100,
    val threadPoolSize: Int = 4,
    val saveDelayTicks: Int = 1
)

/**
 * Configuration for inventory locking feature.
 */
data class LockingConfig(
    val enabled: Boolean = true,
    val defaultMessage: String = "<red>Your inventory is currently locked.",
    val allowAdminBypass: Boolean = true
)

// ============================================================
// Shared Slots Configuration
// ============================================================

/**
 * Configuration section for shared slots in config.yml.
 */
data class SharedSlotsConfigSection(
    val enabled: Boolean = true,
    val slots: List<SharedSlotConfigEntry> = emptyList()
) {
    /**
     * Converts to the internal SharedSlotsConfig model.
     */
    fun toSharedSlotsConfig(): SharedSlotsConfig {
        return SharedSlotsConfig(
            enabled = enabled,
            slots = slots.map { it.toSharedSlotEntry() }
        )
    }
}

/**
 * Configuration entry for a single shared slot or slot group.
 */
data class SharedSlotConfigEntry(
    val slot: Int? = null,
    val slots: List<Int>? = null,
    val mode: String = "PRESERVE",
    val item: ItemConfigEntry? = null
) {
    /**
     * Converts to the internal SharedSlotEntry model.
     */
    fun toSharedSlotEntry(): SharedSlotEntry {
        val slotMode = try {
            SlotMode.valueOf(mode.uppercase())
        } catch (e: IllegalArgumentException) {
            SlotMode.PRESERVE
        }

        return SharedSlotEntry(
            slot = slot,
            slots = slots,
            mode = slotMode,
            item = item?.toItemConfig()
        )
    }
}

/**
 * Configuration for an enforced item in a slot.
 */
data class ItemConfigEntry(
    val type: String,
    val amount: Int = 1,
    val displayName: String? = null,
    val lore: List<String>? = null
) {
    /**
     * Converts to the internal ItemConfig model.
     */
    fun toItemConfig(): ItemConfig? {
        val material = org.bukkit.Material.matchMaterial(type) ?: return null
        return ItemConfig(
            type = material,
            amount = amount,
            displayName = displayName,
            lore = lore
        )
    }
}

// ============================================================
// Network Sync Configuration
// ============================================================

/**
 * Configuration for cross-server synchronization.
 */
data class NetworkSyncConfig(
    val enabled: Boolean = false,
    val mode: SyncMode = SyncMode.REDIS,
    val serverId: String = "server-1",
    val redis: RedisSyncConfig = RedisSyncConfig(),
    val conflicts: ConflictSyncConfig = ConflictSyncConfig(),
    val transferLock: TransferLockSyncConfig = TransferLockSyncConfig(),
    val heartbeat: HeartbeatSyncConfig = HeartbeatSyncConfig(),
    /** Listen for the Velocity companion's server switch notices. */
    val proxyCompanion: Boolean = false
)

/**
 * Sync mode options.
 */
enum class SyncMode {
    REDIS,
    PLUGIN_MESSAGING,
    MYSQL_NOTIFY
}

/**
 * Redis connection configuration for sync.
 */
data class RedisSyncConfig(
    val host: String = "localhost",
    val port: Int = 6379,
    val password: String = "",
    val channel: String = "xinventories:sync",
    val timeout: Int = 5000
)

/**
 * Conflict resolution configuration.
 */
data class ConflictSyncConfig(
    val strategy: ConflictStrategy = ConflictStrategy.LAST_WRITE_WINS,
    val mergeRules: MergeRulesSyncConfig = MergeRulesSyncConfig()
)

/**
 * Merge rules configuration (maps to MergeRules model).
 */
data class MergeRulesSyncConfig(
    val inventory: MergeRule = MergeRule.NEWER,
    val experience: MergeRule = MergeRule.HIGHER,
    val health: MergeRule = MergeRule.CURRENT_SERVER,
    val potionEffects: MergeRule = MergeRule.UNION
) {
    fun toMergeRules(): MergeRules = MergeRules(
        inventory = inventory,
        experience = experience,
        health = health,
        potionEffects = potionEffects
    )
}

/**
 * Lock transfer configuration for server switches.
 */
data class TransferLockSyncConfig(
    val enabled: Boolean = true,
    val timeoutSeconds: Int = 10
)

/**
 * Heartbeat configuration for server health monitoring.
 */
data class HeartbeatSyncConfig(
    val intervalSeconds: Int = 30,
    val timeoutSeconds: Int = 90
)

// ============================================================
// Audit Configuration
// ============================================================

/**
 * Configuration for audit logging.
 */
data class AuditConfig(
    /** Whether audit logging is enabled */
    val enabled: Boolean = true,
    /** Number of days to keep audit entries */
    val retentionDays: Int = 30,
    /** Log when admins view player inventories */
    val logViews: Boolean = false,
    /** Log inventory saves and loads (off by default: on a busy server they are most of the log) */
    val logSaves: Boolean = false
)

// ============================================================
// Anti-Dupe Configuration
// ============================================================

/**
 * Sensitivity levels for dupe detection.
 */
enum class DupeSensitivity(val minSwitchIntervalMs: Long, val anomalyThreshold: Double) {
    LOW(200, 3.0),      // Very lenient, only obvious dupes
    MEDIUM(500, 2.0),   // Balanced detection
    HIGH(1000, 1.5)     // Aggressive detection, may have false positives
}

/**
 * Configuration for anti-dupe detection.
 */
data class AntiDupeConfig(
    /** Enable anti-dupe detection */
    val enabled: Boolean = true,
    /** Sensitivity level for detection */
    val sensitivity: DupeSensitivity = DupeSensitivity.MEDIUM,
    /** Minimum milliseconds between group switches */
    val minSwitchIntervalMs: Long = 500,
    /** Freeze player inventory when high-severity dupe is detected */
    val freezeOnDetection: Boolean = false,
    /** Notify online admins when dupe is detected */
    val notifyAdmins: Boolean = true,
    /** Log all detections to console */
    val logDetections: Boolean = true
)

/**
 * When a player's group is worked out again while they stay in one world (`group-checks`): on
 * entering or leaving a WorldGuard region a group is bound to, and on a timer for conditional
 * groups. Both only ever switch through the switch guard, like a world change.
 */
data class GroupChecksConfig(
    /** Switch players into and out of region groups as they cross region borders. */
    val regions: Boolean = true,
    /** Ticks a new set of regions must hold before the group is checked (crossing back and forth switches once). */
    val regionDebounceTicks: Int = 10,
    /** Seconds between checks of conditional groups for every online player; 0 = only on join and world change. */
    val conditionRecheckSeconds: Int = 0
)

/**
 * What players may do with their own inventories (`self-service`), on top of the permissions.
 * Both parts are off by default.
 */
data class SelfServiceConfig(
    /** /ashinv mine view: read-only view of their stored inventories in other groups. */
    val viewEnabled: Boolean = false,
    /** /ashinv mine death: get back what they dropped at their last death and nobody picked up. */
    val deathRestoreEnabled: Boolean = false,
    /** Seconds between two death restores of one player. */
    val deathRestoreCooldownSeconds: Long = 600,
    /** Seconds after the death during which it can be restored. */
    val deathRestoreMaxAgeSeconds: Long = 600,
    /** Vault money a restore costs; 0 = free. */
    val deathRestoreCost: Double = 0.0
)

/** The `expiration` section. */
data class ExpirationSettings(
    val enabled: Boolean = false,
    val inactivityDays: Int = 90,
    /** Players with this permission are never deleted. */
    val excludePermission: String = "ashlar.inventories.expiration.exempt",
    val backupBeforeDelete: Boolean = true,
    /** Cron: minute hour day-of-month month day-of-week. */
    val schedule: String = "0 4 * * 0",
    /** UUIDs, as the file has them. */
    val excludedPlayers: List<String> = emptyList()
)

/** One database of `import-sources`; a blank host is "not configured". */
data class ImportSourceConfig(
    val type: String = "MYSQL",
    val server: SqlServerConfig = SqlServerConfig(host = "")
)

/** The `import-sources` section. */
data class ImportSourcesConfig(
    val husksync: ImportSourceConfig = ImportSourceConfig(),
    val husksyncUsersTable: String = "husksync_users",
    val husksyncUserDataTable: String = "husksync_user_data",
    val mpdb: ImportSourceConfig = ImportSourceConfig(),
    val mpdbInventoryTable: String = "mpdb_inventory",
    val mpdbEnderChestTable: String = "mpdb_enderchest",
    val mpdbExperienceTable: String = "mpdb_experience"
)
