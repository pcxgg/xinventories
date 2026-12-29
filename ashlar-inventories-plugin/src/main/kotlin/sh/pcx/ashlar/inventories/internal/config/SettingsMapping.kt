package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.config.settings.ImportServer
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.config.settings.SharedSlotEntrySection
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.ConflictStrategy
import sh.pcx.ashlar.inventories.internal.model.MergeRule
import sh.pcx.ashlar.inventories.internal.service.DupeSeverity
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.mortar.core.config.sections.StorageSettings
import java.io.File

/**
 * [Settings] (config.yml as Mortar read it) as the [MainConfig] the services and menus use. A value
 * the schema cannot check (an audit action's name, a colour, a URL) is reported through [problem]
 * and replaced by its default. A slice that moves its services onto [Settings] drops its part here.
 *
 * @param folder the plugin's folder, for a relative `trust-store`
 */
internal class SettingsMapping(private val folder: File, private val problem: (String) -> Unit) {

    fun mainConfig(s: Settings): MainConfig = MainConfig(
        storage = storage(s),
        cache = CacheConfig(s.cache.enabled, s.cache.maxSize, s.cache.ttlMinutes, s.cache.writeBehindSeconds),
        features = FeaturesConfig(
            separateGamemodeInventories = s.features.separateGamemodeInventories,
            saveOnWorldChange = s.features.saveOnWorldChange,
            saveOnGamemodeChange = s.features.saveOnGamemodeChange,
            asyncSaving = s.features.asyncSaving,
            clearOnDeath = s.features.clearOnDeath,
            adminNotifications = s.features.adminNotifications
        ),
        player = player(s),
        backup = BackupConfig(
            autoBackup = s.backup.autoBackup,
            intervalHours = s.backup.intervalHours,
            maxBackups = s.backup.maxBackups,
            compression = s.backup.compression,
            directory = s.backup.directory
        ),
        performance = PerformanceConfig(s.performance.batchSize, s.performance.threadPoolSize, s.performance.saveDelayTicks),
        versioning = VersioningConfig(
            enabled = s.versioning.enabled,
            maxVersionsPerPlayer = s.versioning.maxVersionsPerPlayer,
            minIntervalSeconds = s.versioning.minIntervalSeconds,
            retentionDays = s.versioning.retentionDays,
            triggerOn = TriggerConfig(
                worldChange = s.versioning.triggerOn.worldChange,
                disconnect = s.versioning.triggerOn.disconnect,
                manual = s.versioning.triggerOn.manual
            )
        ),
        deathRecovery = DeathRecoveryConfig(
            enabled = s.deathRecovery.enabled,
            maxDeathsPerPlayer = s.deathRecovery.maxDeathsPerPlayer,
            retentionDays = s.deathRecovery.retentionDays,
            storeLocation = s.deathRecovery.storeLocation,
            storeDeathCause = s.deathRecovery.storeDeathCause,
            storeKiller = s.deathRecovery.storeKiller
        ),
        locking = LockingConfig(s.locking.enabled, s.locking.defaultMessage, s.locking.allowAdminBypass),
        sharedSlots = SharedSlotsConfigSection(s.sharedSlots.enabled, s.sharedSlots.slots.mapNotNull(::sharedSlot)),
        economy = EconomyConfig(s.economy.enabled, s.economy.separateByGroup),
        sync = sync(s),
        startup = StartupConfig(s.startup.showBanner, s.startup.showStats),
        audit = AuditConfig(s.audit.enabled, s.audit.retentionDays, s.audit.logViews, s.audit.logSaves),
        antiDupe = AntiDupeConfig(
            enabled = s.antiDupe.enabled,
            sensitivity = enumOf("anti-dupe.sensitivity", s.antiDupe.sensitivity, DupeSensitivity.MEDIUM),
            minSwitchIntervalMs = s.antiDupe.minSwitchIntervalMs,
            freezeOnDetection = s.antiDupe.freezeOnDetection,
            notifyAdmins = s.antiDupe.notifyAdmins,
            logDetections = s.antiDupe.logDetections
        ),
        groupChecks = GroupChecksConfig(
            regions = s.groupChecks.regions,
            regionDebounceTicks = s.groupChecks.regionDebounceTicks.coerceIn(1, 200),
            conditionRecheckSeconds = s.groupChecks.conditionRecheckSeconds.coerceAtLeast(0)
        ),
        webhooks = webhooks(s),
        selfService = SelfServiceConfig(
            viewEnabled = s.selfService.view.enabled,
            deathRestoreEnabled = s.selfService.deathRestore.enabled,
            deathRestoreCooldownSeconds = s.selfService.deathRestore.cooldownSeconds.coerceAtLeast(0),
            deathRestoreMaxAgeSeconds = s.selfService.deathRestore.maxAgeSeconds.coerceAtLeast(1),
            deathRestoreCost = s.selfService.deathRestore.cost.coerceAtLeast(0.0)
        ),
        expiration = ExpirationSettings(
            enabled = s.expiration.enabled,
            inactivityDays = s.expiration.inactivityDays,
            excludePermission = s.expiration.excludePermission,
            backupBeforeDelete = s.expiration.backupBeforeDelete,
            schedule = s.expiration.schedule,
            excludedPlayers = s.expiration.excludedPlayers
        ),
        importSources = ImportSourcesConfig(
            husksync = importSource(s.importSources.husksync.server()),
            husksyncUsersTable = s.importSources.husksync.usersTable,
            husksyncUserDataTable = s.importSources.husksync.userDataTable,
            mpdb = importSource(s.importSources.mpdb.server()),
            mpdbInventoryTable = s.importSources.mpdb.inventoryTable,
            mpdbEnderChestTable = s.importSources.mpdb.enderChestTable,
            mpdbExperienceTable = s.importSources.mpdb.experienceTable
        ),
        service = ServiceConfig(
            enabled = s.service.enabled,
            updates = s.service.updates,
            announcements = s.service.announcements,
            compatibility = s.service.compatibility,
            changelog = s.service.changelog,
            languages = s.service.languages,
            reports = s.service.reports
        ),
        language = MessagesConfig.normalize(s.language.language),
        metrics = s.metrics.enabled,
        debug = s.debug.debug
    )

    private inline fun <reified E : Enum<E>> enumOf(path: String, value: String, default: E): E =
        enumValues<E>().find { it.name.equals(value.trim(), ignoreCase = true) } ?: default.also {
            problem("$path: '$value' is not one of ${enumValues<E>().joinToString { e -> e.name }}; using $default")
        }

    private fun storage(s: Settings): StorageConfig {
        val type = StorageType.entries.find { it.name.equals(s.storage.type.trim(), ignoreCase = true) }
            ?: StorageType.YAML.also {
                problem("storage.type: '${s.storage.type}' is not yaml, sqlite, mysql, mariadb or postgresql; using yaml")
            }
        val pool = PoolConfig(
            maximumPoolSize = s.storage.pool.maximumSize,
            minimumIdle = s.storage.pool.minimumIdle,
            connectionTimeout = s.storage.pool.connectionTimeout.toMillis(),
            idleTimeout = s.storage.pool.idleTimeout.toMillis(),
            maxLifetime = s.storage.pool.maxLifetime.toMillis()
        )
        return StorageConfig(
            type = type,
            sqlite = SqliteConfig(s.storage.sqlite.file),
            mysql = server(s.storage.mysql, pool, "storage.mysql", if (type == StorageType.MARIADB) type else StorageType.MYSQL),
            postgresql = server(s.storage.postgresql, pool, "storage.postgresql", StorageType.POSTGRESQL),
            tablePrefix = tablePrefix(s.storage.tablePrefix),
            itemFormat = ItemFormat.fromId(s.items.format) ?: ItemFormat.BUKKIT,
            migrateItemFormat = s.items.migrate
        )
    }

    private fun server(server: StorageSettings.Server, pool: PoolConfig, path: String, type: StorageType) = SqlServerConfig(
        host = server.host,
        port = server.port,
        database = server.database,
        username = server.username,
        password = server.password,
        pool = pool,
        useSsl = server.ssl,
        sslVerify = server.sslVerify,
        properties = query(trustStore(server, path, type) + server.properties)
    )

    /**
     * `trust-store` as the driver's own properties; the ones the owner wrote in `properties` win.
     * Connector/J reads key stores only, PostgreSQL's driver certificate files only.
     */
    private fun trustStore(server: StorageSettings.Server, path: String, type: StorageType): Map<String, String> {
        if (server.trustStore.isBlank() || !server.ssl || !server.sslVerify) return emptyMap()
        val file = File(server.trustStore).let { if (it.isAbsolute) it else File(folder, server.trustStore) }
        val store = file.extension.lowercase() in setOf("p12", "pfx", "jks")
        val kind = if (file.extension.lowercase() == "jks") "JKS" else "PKCS12"
        return when {
            type == StorageType.MARIADB && !store -> mapOf("serverSslCert" to file.path)
            type == StorageType.MARIADB -> mapOf(
                "trustStore" to file.path, "trustStoreType" to kind, "trustStorePassword" to server.trustStorePassword
            )
            type == StorageType.MYSQL && store -> mapOf(
                "trustCertificateKeyStoreUrl" to file.toURI().toString(), "trustCertificateKeyStoreType" to kind,
                "trustCertificateKeyStorePassword" to server.trustStorePassword
            )
            type == StorageType.POSTGRESQL && !store -> mapOf("sslrootcert" to file.path)
            else -> {
                val wants = if (type == StorageType.MYSQL) "a key store (.p12, .jks); for a .pem file use type mariadb" else "a .pem file"
                problem("$path.trust-store: the ${type.name.lowercase()} driver reads $wants; trust-store is not used")
                emptyMap()
            }
        }
    }

    private fun query(properties: Map<String, String>): String =
        properties.entries.joinToString("&") { (key, value) -> "$key=$value" }

    private fun importSource(server: ImportServer) = ImportSourceConfig(
        type = server.type,
        server = SqlServerConfig(
            host = server.host,
            port = server.port,
            database = server.database,
            username = server.username,
            password = server.password,
            useSsl = server.ssl,
            sslVerify = server.sslVerify,
            properties = query(server.properties)
        )
    )

    /** The configured table prefix, or the default (with a warning) when it is not usable in SQL. */
    private fun tablePrefix(value: String): String = try {
        SqlSchema.validatePrefix(value)
    } catch (e: IllegalArgumentException) {
        problem("storage.table-prefix: ${e.message}; using '${SqlSchema.DEFAULT_PREFIX}'")
        SqlSchema.DEFAULT_PREFIX
    }

    private fun player(s: Settings) = PlayerConfig(
        saveHealth = s.player.saveHealth,
        saveHunger = s.player.saveHunger,
        saveSaturation = s.player.saveSaturation,
        saveExhaustion = s.player.saveExhaustion,
        saveExperience = s.player.saveExperience,
        savePotionEffects = s.player.savePotionEffects,
        saveEnderChest = s.player.saveEnderChest,
        saveInventory = s.player.saveInventory,
        saveGameMode = s.player.saveGamemode,
        saveFlying = s.player.saveFlying,
        saveAllowFlight = s.player.saveAllowFlight,
        saveFallDistance = s.player.saveFallDistance,
        saveFireTicks = s.player.saveFireTicks,
        saveMaximumAir = s.player.saveMaximumAir,
        saveRemainingAir = s.player.saveRemainingAir,
        saveDisplayName = s.player.saveDisplayName,
        saveStatistics = s.player.saveStatistics,
        saveAdvancements = s.player.saveAdvancements,
        saveRecipes = s.player.saveRecipes
    )

    private fun sharedSlot(entry: SharedSlotEntrySection): SharedSlotConfigEntry? {
        if (entry.slot < 0 && entry.slots.isEmpty()) {
            problem("shared-slots.slots: an entry names no slot; it is left out")
            return null
        }
        return SharedSlotConfigEntry(
            slot = entry.slot.takeIf { it >= 0 },
            slots = entry.slots.ifEmpty { null },
            mode = entry.mode,
            item = entry.item?.takeIf { it.type.isNotBlank() }?.let { item ->
                ItemConfigEntry(item.type, item.amount, item.displayName.ifEmpty { null }, item.lore.ifEmpty { null })
            }
        )
    }

    private fun sync(s: Settings) = NetworkSyncConfig(
        enabled = s.sync.enabled,
        mode = enumOf("sync.mode", s.sync.mode, SyncMode.REDIS),
        serverId = s.sync.serverId,
        redis = RedisSyncConfig(s.sync.redis.host, s.sync.redis.port, s.sync.redis.password, s.sync.redis.channel, s.sync.redis.timeout),
        conflicts = ConflictSyncConfig(
            strategy = enumOf("sync.conflicts.strategy", s.sync.conflicts.strategy, ConflictStrategy.LAST_WRITE_WINS),
            mergeRules = MergeRulesSyncConfig(
                inventory = enumOf("sync.conflicts.merge-rules.inventory", s.sync.conflicts.mergeRules.inventory, MergeRule.NEWER),
                experience = enumOf("sync.conflicts.merge-rules.experience", s.sync.conflicts.mergeRules.experience, MergeRule.NEWER),
                health = enumOf("sync.conflicts.merge-rules.health", s.sync.conflicts.mergeRules.health, MergeRule.NEWER),
                potionEffects = enumOf(
                    "sync.conflicts.merge-rules.potion-effects", s.sync.conflicts.mergeRules.potionEffects, MergeRule.NEWER
                )
            )
        ),
        transferLock = TransferLockSyncConfig(s.sync.transferLock.enabled, s.sync.transferLock.timeoutSeconds),
        heartbeat = HeartbeatSyncConfig(s.sync.heartbeat.intervalSeconds, s.sync.heartbeat.timeoutSeconds),
        proxyCompanion = s.sync.proxyCompanion
    )

    /** A bad URL, action or colour is reported and replaced, never fatal: webhooks are an extra. */
    private fun webhooks(s: Settings): WebhookConfig {
        val defaults = WebhookConfig()
        var url = s.webhooks.url.trim()
        if (url.isNotEmpty() && !WebhookConfig.isValidUrl(url)) {
            problem("webhooks.url is not an http(s) URL; webhooks are off until it is fixed")
            url = ""
        }
        if (s.webhooks.enabled && url.isEmpty()) problem("webhooks.enabled is true but webhooks.url is empty; webhooks are off")

        fun color(path: String, text: String, default: Int): Int = WebhookConfig.parseColor(text) ?: default.also {
            problem("$path.color: '$text' is not a colour such as \"#E67E22\"; using the default")
        }

        return WebhookConfig(
            enabled = s.webhooks.enabled,
            url = url,
            username = s.webhooks.username.trim(),
            avatarUrl = s.webhooks.avatarUrl.trim(),
            serverName = s.webhooks.serverName.trim(),
            maxPerMinute = s.webhooks.maxPerMinute.coerceIn(1, 120),
            audit = WebhookConfig.AuditWebhook(
                enabled = s.webhooks.audit.enabled,
                actions = s.webhooks.audit.actions.mapNotNull { name ->
                    AuditAction.fromName(name.trim())
                        ?: null.also { problem("webhooks.audit.actions: unknown audit action '$name' ignored") }
                }.toSet(),
                template = WebhookConfig.Template(
                    s.webhooks.audit.title, s.webhooks.audit.description,
                    color("webhooks.audit", s.webhooks.audit.color, defaults.audit.template.color)
                )
            ),
            dupe = WebhookConfig.DupeWebhook(
                enabled = s.webhooks.dupe.enabled,
                minSeverity = enumOf("webhooks.dupe.min-severity", s.webhooks.dupe.minSeverity, DupeSeverity.MEDIUM),
                template = WebhookConfig.Template(
                    s.webhooks.dupe.title, s.webhooks.dupe.description,
                    color("webhooks.dupe", s.webhooks.dupe.color, defaults.dupe.template.color)
                )
            )
        )
    }
}
