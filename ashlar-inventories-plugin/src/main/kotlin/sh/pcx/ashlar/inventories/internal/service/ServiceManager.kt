package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.*
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import org.bukkit.entity.Player

/**
 * Dependency injection container for all services.
 */
class ServiceManager(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    // Services
    lateinit var messageService: MessageService
        private set

    lateinit var groupService: GroupService
        private set

    lateinit var storageService: StorageService
        private set

    lateinit var inventoryService: InventoryService
        private set

    lateinit var backupService: BackupService
        private set

    lateinit var migrationService: MigrationService
        private set

    lateinit var itemFormatService: ItemFormatService
        private set

    lateinit var conditionEvaluator: ConditionEvaluator
        private set

    lateinit var lockingService: LockingService
        private set

    // Data Foundation services
    lateinit var versioningService: VersioningService
        private set

    lateinit var deathRecoveryService: DeathRecoveryService
        private set

    // Content Control services
    lateinit var templateService: TemplateService
        private set

    lateinit var restrictionService: RestrictionService
        private set

    lateinit var sharedSlotService: SharedSlotService
        private set

    // External Integration services
    lateinit var economyService: EconomyService
        private set

    /** The economy service once it was created (network sync can start before it). */
    private fun economyOrNull(): EconomyService? = if (::economyService.isInitialized) economyService else null

    lateinit var importService: sh.pcx.ashlar.inventories.internal.import.ImportService
        private set

    // Quality of Life services
    lateinit var mergeService: MergeService
        private set

    lateinit var exportService: ExportService
        private set

    // Admin Tools services
    var auditService: AuditService? = null
        private set

    lateinit var bulkOperationService: BulkOperationService
        private set

    lateinit var metricsService: MetricsService
        private set

    lateinit var antiDupeService: AntiDupeService
        private set

    // Advanced Features services
    lateinit var nbtFilterService: NBTFilterService
        private set

    lateinit var expirationService: ExpirationService
        private set

    lateinit var temporaryGroupService: TemporaryGroupService
        private set

    lateinit var groupCheckService: GroupCheckService
        private set

    lateinit var deathRestoreService: DeathRestoreService
        private set

    lateinit var webhookService: sh.pcx.ashlar.inventories.internal.webhook.WebhookService
        private set

    /** The PCX service (api.pcx.sh): update notice, announcements, changelog, translations, reports. */
    lateinit var pcxService: sh.pcx.ashlar.inventories.internal.pcxapi.PcxService
        private set

    // Sync service (nullable - only initialized when sync is enabled)
    var syncService: SyncService? = null
        private set

    // Sync config (for command access)
    var syncConfig: SyncConfig? = null
        private set

    private var initialized = false

    private companion object {
        /** The longest the disable waits for one step (work in flight, a player's save, the hand-overs). */
        const val SHUTDOWN_WAIT_MILLIS = 10_000L
    }

    /**
     * Initializes all services.
     */
    suspend fun initialize() {
        if (initialized) {
            Logging.warning("ServiceManager already initialized")
            return
        }

        Logging.debug { "Initializing services..." }

        // Initialize services in dependency order

        // PCX service first, so /ashinv report remembers errors from the rest of start-up. Asks
        // api.pcx.sh off the main thread; nothing here waits for an answer.
        pcxService = sh.pcx.ashlar.inventories.internal.pcxapi.PcxService(plugin)
        pcxService.start()

        // Discord webhooks (audit entries, dupe detections); off unless configured
        webhookService = sh.pcx.ashlar.inventories.internal.webhook.WebhookService(plugin)

        // Message service (no dependencies)
        messageService = MessageService(plugin)
        Logging.debug { "MessageService initialized" }

        // Group service (no dependencies)
        groupService = GroupService(plugin)
        groupService.initialize()
        // Region groups: WorldGuard loads before this plugin (softdepend), so it is enabled now.
        groupService.regionProvider = sh.pcx.ashlar.inventories.internal.hook.RegionProvider.detect(
            plugin.plugin.server.pluginManager
        )
        Logging.debug { "GroupService initialized" }

        // Storage service (no service dependencies)
        storageService = StorageService(plugin, scope)
        storageService.initialize()
        Logging.debug { "StorageService initialized" }

        // Item format: what new records are written in, and the one-off conversion of the stored
        // ones after storage.item-format changed (before any player is loaded).
        itemFormatService = ItemFormatService(plugin, storageService)
        itemFormatService.applyConfig()
        // Without storage it runs once storage connects (onStorageRecovered).
        if (storageService.isAvailable) itemFormatService.migrateOnStartup()

        // Inventory service (depends on storage, group, message)
        inventoryService = InventoryService(
            plugin, scope, storageService, groupService, messageService
        )
        Logging.debug { "InventoryService initialized" }

        // Backup service (depends on storage)
        backupService = BackupService(plugin, scope, storageService)
        backupService.initialize()
        Logging.debug { "BackupService initialized" }

        // Migration service (depends on storage)
        migrationService = MigrationService(plugin, storageService)
        Logging.debug { "MigrationService initialized" }

        // Condition evaluator (no dependencies)
        conditionEvaluator = ConditionEvaluator(plugin)
        Logging.debug { "ConditionEvaluator initialized" }

        // Locking service (depends on scope)
        lockingService = LockingService(plugin, scope)
        lockingService.initialize()
        Logging.debug { "LockingService initialized" }

        // Data Foundation services

        // Versioning service (depends on storage)
        versioningService = VersioningService(plugin, scope, storageService)
        versioningService.initialize()
        Logging.debug { "VersioningService initialized" }

        // Death recovery service (depends on storage)
        deathRecoveryService = DeathRecoveryService(plugin, scope, storageService)
        deathRecoveryService.initialize()
        Logging.debug { "DeathRecoveryService initialized" }

        // Content Control services

        // Template service (depends on scope)
        templateService = TemplateService(plugin, scope)
        templateService.initialize()
        Logging.debug { "TemplateService initialized" }

        // Restriction service (depends on message service)
        restrictionService = RestrictionService(plugin, scope, messageService)
        restrictionService.initialize()
        Logging.debug { "RestrictionService initialized" }

        // Shared slot service (depends on scope)
        sharedSlotService = SharedSlotService(plugin, scope)
        val sharedSlotsConfig = plugin.configManager.mainConfig.sharedSlots.toSharedSlotsConfig()
        sharedSlotService.initialize(sharedSlotsConfig)
        Logging.debug { "SharedSlotService initialized" }

        // External Integration services

        // Economy service (depends on storage, group service, Vault soft dependency)
        economyService = EconomyService(plugin, storageService, groupService)
        economyService.initialize()
        Logging.debug { "EconomyService initialized" }

        // Import service (depends on storage, group service, economy service)
        importService = sh.pcx.ashlar.inventories.internal.import.ImportService(plugin, scope, storageService, groupService, economyService)
        importService.initialize()
        Logging.debug { "ImportService initialized" }

        // Quality of Life services

        // Merge service (depends on storage)
        mergeService = MergeService(plugin, scope, storageService)
        mergeService.initialize()
        Logging.debug { "MergeService initialized" }

        // Export service (depends on storage)
        exportService = ExportService(plugin, scope, storageService)
        exportService.initialize()
        Logging.debug { "ExportService initialized" }

        // Admin Tools services

        // Metrics service (no dependencies)
        metricsService = MetricsService(plugin, scope)
        metricsService.initialize()
        Logging.debug { "MetricsService initialized" }

        // Audit service (depends on scope)
        auditService = AuditService(plugin, scope)
        auditService?.initialize()
        Logging.debug { "AuditService initialized" }

        // Bulk operation service (depends on storage, template service, audit service)
        bulkOperationService = BulkOperationService(plugin, scope)
        Logging.debug { "BulkOperationService initialized" }

        // Anti-dupe service (depends on scope)
        antiDupeService = AntiDupeService(plugin, scope)
        antiDupeService.initialize()
        Logging.debug { "AntiDupeService initialized" }

        // Advanced Features services

        // NBT filter service (depends on message service)
        nbtFilterService = NBTFilterService(plugin, scope, messageService)
        nbtFilterService.initialize()
        Logging.debug { "NBTFilterService initialized" }

        // Expiration service (depends on storage, backup service)
        expirationService = ExpirationService(plugin, scope, storageService, backupService)
        expirationService.initialize()
        Logging.debug { "ExpirationService initialized" }

        // Temporary group service (depends on storage, group, inventory, message)
        temporaryGroupService = TemporaryGroupService(
            plugin, scope, storageService, groupService, inventoryService, messageService
        )
        temporaryGroupService.initialize()
        Logging.debug { "TemporaryGroupService initialized" }

        // Self-service death restores (/ashinv mine death)
        deathRestoreService = DeathRestoreService(plugin)
        deathRestoreService.initialize()

        // Group checks while players stay in one world (regions, condition rechecks)
        groupCheckService = GroupCheckService(plugin)
        groupCheckService.start()

        // Sync service (optional - depends on config)
        initializeSyncService()

        // Protected mode: what to do when storage is lost and when it is back.
        storageService.addAvailabilityListener(object : StorageService.AvailabilityListener {
            override fun onLost(reason: String) = tellAdmins { admin ->
                messageService.send(admin, "storage-unavailable-admin", "reason" to reason)
            }

            override suspend fun onRecovered(firstConnect: Boolean) = onStorageRecovered(firstConnect)
        })

        initialized = true
        Logging.info("All services initialized")
    }

    /**
     * Storage connected after being unavailable: the start-up work that needs it (only when it had
     * not connected since the start), then every online player is brought up to date.
     */
    private suspend fun onStorageRecovered(firstConnect: Boolean) {
        if (firstConnect) {
            itemFormatService.migrateOnStartup()
            temporaryGroupService.reloadAssignments()
        }
        tellAdmins { admin -> messageService.send(admin, "storage-restored-admin") }
        inventoryService.reconcileAfterOutage()
    }

    /** Runs [send] for every online admin, when admin notifications are on. */
    private fun tellAdmins(send: (org.bukkit.entity.Player) -> Unit) {
        if (!plugin.configManager.mainConfig.features.adminNotifications) return
        plugin.plugin.server.onlinePlayers.filter { it.hasPermission("ashlar.inventories.admin") }.forEach(send)
    }

    /**
     * Initializes the sync service if enabled in configuration.
     */
    private suspend fun initializeSyncService() {
        val mainConfig = plugin.configManager.mainConfig.sync

        if (!mainConfig.enabled) {
            Logging.info("Network sync is disabled")
            return
        }

        SyncSupport.modeError(mainConfig.mode)?.let { error ->
            Logging.severe(error)
            return
        }
        SyncSupport.conflictWarning(mainConfig.conflicts.strategy)?.let { Logging.warning(it) }

        // Convert config to internal sync config
        // Use fully qualified names due to SyncMode enum existing in both config and service packages
        val internalSyncConfig = sh.pcx.ashlar.inventories.internal.service.SyncConfig(
            enabled = mainConfig.enabled,
            mode = when (mainConfig.mode) {
                sh.pcx.ashlar.inventories.internal.config.SyncMode.REDIS -> sh.pcx.ashlar.inventories.internal.service.SyncMode.REDIS
                sh.pcx.ashlar.inventories.internal.config.SyncMode.PLUGIN_MESSAGING -> sh.pcx.ashlar.inventories.internal.service.SyncMode.PLUGIN_MESSAGING
                sh.pcx.ashlar.inventories.internal.config.SyncMode.MYSQL_NOTIFY -> sh.pcx.ashlar.inventories.internal.service.SyncMode.MYSQL_NOTIFY
            },
            serverId = mainConfig.serverId,
            redis = RedisConfig(
                host = mainConfig.redis.host,
                port = mainConfig.redis.port,
                password = mainConfig.redis.password,
                channel = mainConfig.redis.channel,
                timeout = mainConfig.redis.timeout
            ),
            conflicts = ConflictConfig(
                strategy = mainConfig.conflicts.strategy,
                mergeRules = mainConfig.conflicts.mergeRules.toMergeRules()
            ),
            transferLock = TransferLockConfig(
                enabled = mainConfig.transferLock.enabled,
                timeoutSeconds = mainConfig.transferLock.timeoutSeconds
            ),
            heartbeat = HeartbeatConfig(
                intervalSeconds = mainConfig.heartbeat.intervalSeconds,
                timeoutSeconds = mainConfig.heartbeat.timeoutSeconds
            )
        )

        syncConfig = internalSyncConfig

        when (mainConfig.mode) {
            sh.pcx.ashlar.inventories.internal.config.SyncMode.REDIS -> {
                // Anything thrown while sync starts (a LinkageError from a broken Redis library
                // included) turns sync off, not the plugin.
                var started: RedisSyncService? = null
                syncService = SyncSupport.startOrNull(
                    start = {
                        val redisSyncService = RedisSyncService(plugin, scope, internalSyncConfig)
                        started = redisSyncService
                        if (redisSyncService.initialize()) {
                            // Register cache invalidation handler
                            redisSyncService.onCacheInvalidate { uuid, group ->
                                SyncSupport.onRemoteChange(storageService, economyOrNull(), uuid, group)
                            }
                            // The invalidations sent during a Redis outage were missed: what this
                            // server has cached may be older than what another saved since. Its
                            // written entries are dropped (unwritten saves stay), so loads read storage.
                            redisSyncService.onRecovered {
                                val dropped = storageService.clearCache()
                                economyOrNull()?.onRemoteUpdateAll()
                                Logging.info("Dropped $dropped cached inventories that other servers may have changed while Redis was away")
                            }
                            Logging.info("Redis sync service initialized")
                            redisSyncService
                        } else {
                            Logging.error("Failed to initialize Redis sync service")
                            null
                        }
                    },
                    cleanUp = { started?.shutdown() }
                )
            }
            // Rejected above (SyncSupport.modeError).
            sh.pcx.ashlar.inventories.internal.config.SyncMode.PLUGIN_MESSAGING,
            sh.pcx.ashlar.inventories.internal.config.SyncMode.MYSQL_NOTIFY -> Unit
        }
    }

    /**
     * Shuts down all services.
     */
    /**
     * The plugin's disable, in this order: what is in flight for players finishes (a quit's save
     * and handoff among them), the players still online are saved, then [shutdown] hands every
     * network lock over and only after that closes Redis and storage. Each wait is bounded, and
     * nothing here needs the main thread to tick (see [InventoryService.awaitIdle]).
     */
    suspend fun stop(onlinePlayers: Collection<Player>) {
        if (initialized && ::inventoryService.isInitialized) {
            inventoryService.awaitIdle(SHUTDOWN_WAIT_MILLIS)
            onlinePlayers.forEach { player ->
                try {
                    withTimeoutOrNull(SHUTDOWN_WAIT_MILLIS) { inventoryService.saveInventory(player) }
                        ?: Logging.warning("Gave up saving ${player.name}'s inventory while the server stops: it took over ${SHUTDOWN_WAIT_MILLIS}ms")
                } catch (e: Exception) {
                    Logging.error("Failed to save inventory for ${player.name}", e)
                }
            }
        }
        shutdown()
    }

    suspend fun shutdown() {
        if (::pcxService.isInitialized) pcxService.stop()
        if (!initialized) return

        Logging.debug { "Shutting down services..." }

        // Every network lock is handed over (saves written, handoff record left, lock released)
        // while Redis and storage are still open: closing Redis first left a quit's handoff in
        // flight unable to finish and its lock held until it expired.
        try {
            if (::inventoryService.isInitialized) inventoryService.finishForShutdown(SHUTDOWN_WAIT_MILLIS)
        } catch (e: Exception) {
            Logging.error("Error handing over the network locks before the services stop", e)
        }

        // Shutdown in reverse order

        // Sync service (if enabled). Its shutdown releases every lock this server holds, so the
        // saves still in the write-behind cache go to storage first; another server may load
        // these players as soon as their locks are gone.
        if (syncService != null) {
            try {
                storageService.flushDirtyEntries()
            } catch (e: Exception) {
                Logging.error("Error writing pending saves before releasing network locks", e)
            }
        }
        try {
            syncService?.shutdown()
            syncService = null
            Logging.debug { "SyncService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down SyncService", e)
        }

        if (::groupCheckService.isInitialized) groupCheckService.shutdown()

        // Temporary group service
        try {
            temporaryGroupService.shutdown()
            Logging.debug { "TemporaryGroupService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down TemporaryGroupService", e)
        }

        // Expiration service
        try {
            expirationService.shutdown()
            Logging.debug { "ExpirationService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down ExpirationService", e)
        }

        // NBT filter service
        try {
            nbtFilterService.shutdown()
            Logging.debug { "NBTFilterService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down NBTFilterService", e)
        }

        // Anti-dupe service
        try {
            antiDupeService.shutdown()
            Logging.debug { "AntiDupeService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down AntiDupeService", e)
        }

        // Restriction service
        try {
            restrictionService.shutdown()
            Logging.debug { "RestrictionService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down RestrictionService", e)
        }

        // Audit service
        try {
            auditService?.shutdown()
            Logging.debug { "AuditService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down AuditService", e)
        }

        // Metrics service
        try {
            metricsService.shutdown()
            Logging.debug { "MetricsService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down MetricsService", e)
        }

        // Export service
        try {
            exportService.shutdown()
            Logging.debug { "ExportService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down ExportService", e)
        }

        // Merge service
        try {
            mergeService.shutdown()
            Logging.debug { "MergeService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down MergeService", e)
        }

        // Template service
        try {
            templateService.shutdown()
            Logging.debug { "TemplateService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down TemplateService", e)
        }

        // Locking service
        try {
            lockingService.shutdown()
            Logging.debug { "LockingService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down LockingService", e)
        }

        // Death recovery service
        try {
            deathRecoveryService.shutdown()
            Logging.debug { "DeathRecoveryService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down DeathRecoveryService", e)
        }

        // Versioning service
        try {
            versioningService.shutdown()
            Logging.debug { "VersioningService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down VersioningService", e)
        }

        // Backup service
        try {
            backupService.shutdown()
            Logging.debug { "BackupService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down BackupService", e)
        }

        if (::webhookService.isInitialized) webhookService.shutdown()

        // Economy: balances changed and not written yet go to storage while it is still open.
        try {
            if (::economyService.isInitialized) economyService.shutdown()
            Logging.debug { "EconomyService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down EconomyService", e)
        }

        // Storage service (flushes cache, closes connections)
        try {
            storageService.shutdown()
            Logging.debug { "StorageService shut down" }
        } catch (e: Exception) {
            Logging.error("Error shutting down StorageService", e)
        }

        initialized = false
        Logging.info("All services shut down")
    }

    /**
     * Reloads services that support hot-reloading.
     */
    fun reload() {
        Logging.debug { "Reloading services..." }

        // Start or stop the PCX service check to match service:, asking at once for a part switched on
        if (::pcxService.isInitialized) pcxService.applySettings()

        // Reload group service
        groupService.reload()

        // Reload condition evaluator
        conditionEvaluator.reload()
        if (::groupCheckService.isInitialized) groupCheckService.reload()

        // Reload locking service
        lockingService.reload()

        // Reload template service
        // templateService.reload() is called by TemplateCommand when needed

        // Reload audit service
        auditService?.reload()

        // Reload anti-dupe service
        antiDupeService.reload()

        // Reload NBT filter service
        nbtFilterService.reload()

        // Reload expiration service
        expirationService.reload()

        // New records use a changed storage.item-format at once; stored ones are converted at the
        // next start or with /ashinv itemformat migrate.
        if (::itemFormatService.isInitialized) itemFormatService.applyConfig()

        // Storage backend changes are applied by ReloadCommand through
        // StorageService.switchToConfiguredBackend() (suspending, off the main thread).

        Logging.info("Services reloaded")
    }

    /**
     * Checks if all services are initialized.
     */
    fun isInitialized(): Boolean = initialized

    /**
     * Gets service health status.
     */
    suspend fun getHealthStatus(): Map<String, Boolean> {
        val healthMap = mutableMapOf(
            "storage" to storageService.isHealthy(),
            "cache" to storageService.cache.isEnabled(),
            "groups" to (groupService.getAllGroups().isNotEmpty())
        )

        // Add sync health if enabled
        syncService?.let {
            healthMap["sync"] = it.isEnabled
        }

        return healthMap
    }
}
