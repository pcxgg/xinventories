package sh.pcx.xinventories.internal.service

import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.api.model.StorageType
import sh.pcx.xinventories.internal.cache.PlayerDataCache
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.config.StorageConfig
import sh.pcx.xinventories.internal.storage.LoadResult
import sh.pcx.xinventories.internal.storage.MySqlStorage
import sh.pcx.xinventories.internal.storage.SqliteStorage
import sh.pcx.xinventories.internal.storage.Storage
import sh.pcx.xinventories.internal.storage.YamlStorage
import sh.pcx.xinventories.internal.util.Logging
import sh.pcx.xinventories.internal.util.PlayerDataSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.GameMode
import java.util.UUID

/**
 * Service orchestrating storage operations with caching.
 */
class StorageService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope
) {
    lateinit var storage: Storage
        private set

    lateinit var cache: PlayerDataCache
        private set

    private var writeBehindJob: Job? = null
    private var initialized = false

    val storageType: StorageType
        get() = plugin.configManager.mainConfig.storage.type

    /**
     * Initializes the storage service.
     */
    suspend fun initialize() {
        if (initialized) return

        val config = plugin.configManager.mainConfig

        // Initialize cache
        cache = PlayerDataCache(config.cache)

        // Initialize storage backend
        storage = createStorage(config.storage)

        storage.initialize()
        activeBackend = backendKey(config.storage)
        activeType = config.storage.type

        // Start write-behind job if caching is enabled
        if (config.cache.enabled && config.cache.writeBehindSeconds > 0) {
            startWriteBehind()
        }

        initialized = true
        Logging.info("Storage service initialized with ${config.storage.type} backend")
    }

    /** Identifies the configured backend: its type plus the settings that locate its data. */
    private var activeBackend: Any? = null
    private var activeType: StorageType = StorageType.YAML

    private fun backendKey(config: StorageConfig): Any = when (config.type) {
        StorageType.YAML -> StorageType.YAML
        StorageType.SQLITE -> StorageType.SQLITE to config.sqlite
        StorageType.MYSQL -> StorageType.MYSQL to config.mysql
    }

    private fun createStorage(config: StorageConfig): Storage = when (config.type) {
        StorageType.YAML -> YamlStorage(plugin)
        StorageType.SQLITE -> SqliteStorage(plugin, config.sqlite.file)
        StorageType.MYSQL -> MySqlStorage(plugin, config.mysql)
    }

    /**
     * Switches to the backend in the (reloaded) configuration when it differs from the running one,
     * e.g. after `/xinv convert yaml sqlite` and changing `storage.type`. Pending cache writes are
     * flushed to the old backend first and the cache is dropped, so later reads come from the new
     * one. If the new backend cannot be initialized the running one is kept and the error rethrown.
     *
     * @return the previous backend type if a switch happened, null if nothing changed
     */
    suspend fun switchToConfiguredBackend(): StorageType? {
        if (!initialized) return null
        val config = plugin.configManager.mainConfig.storage
        if (backendKey(config) == activeBackend) return null

        val previous = storage
        val previousType = activeType

        writeBehindJob?.cancel()
        writeBehindJob = null
        try {
            val pending = cache.getDirtyEntries().size
            val flushed = flushDirtyEntries()
            check(flushed >= pending) {
                "only $flushed of $pending pending saves reached the $previousType backend; not switching"
            }

            val replacement = createStorage(config)
            replacement.initialize()

            storage = replacement
            activeBackend = backendKey(config)
            activeType = config.type
            // A save that raced the flush above is newer than anything converted: keep it, in the
            // new backend, before dropping the old backend's view.
            flushDirtyEntries()
            cache.clear()
        } finally {
            val cacheConfig = plugin.configManager.mainConfig.cache
            if (cacheConfig.enabled && cacheConfig.writeBehindSeconds > 0) {
                startWriteBehind()
            }
        }

        previous.shutdown()
        Logging.info("Storage backend switched from $previousType to ${config.type}")
        return previousType
    }

    /**
     * Shuts down the storage service.
     */
    suspend fun shutdown() {
        if (!initialized) return

        // Stop write-behind
        writeBehindJob?.cancel()
        writeBehindJob = null

        // Flush dirty cache entries
        flushDirtyEntries()

        // Shutdown storage
        storage.shutdown()

        initialized = false
        Logging.info("Storage service shut down")
    }

    /**
     * Saves player data.
     */
    suspend fun savePlayerData(data: PlayerData, useCache: Boolean = true): Boolean {
        normalizeSlot(data)

        // Increment version for sync conflict detection
        data.version++

        if (useCache && cache.isEnabled()) {
            cache.put(data, markDirty = true)

            // If async saving is disabled, save immediately
            if (!plugin.configManager.mainConfig.features.asyncSaving) {
                return storage.savePlayerData(data).also {
                    if (it) {
                        cache.markClean(data)
                        // Broadcast update to other servers if sync is enabled
                        broadcastDataUpdate(data)
                    }
                }
            }

            // Async saving: the data is cached and marked dirty, normally flushed by the write-behind
            // job. But if write-behind is NOT running (e.g. cache.writeBehindSeconds <= 0), nothing
            // would ever persist it until shutdown - so kick off a background write ourselves to
            // avoid silently losing the save on a crash/restart.
            if (!isWriteBehindActive()) {
                scope.launch {
                    try {
                        if (storage.savePlayerData(data)) {
                            cache.markClean(data)
                            broadcastDataUpdate(data)
                        }
                    } catch (e: Exception) {
                        Logging.error("Async persist failed for ${data.uuid} in group ${data.group}", e)
                    }
                }
            }

            return true
        }

        val success = storage.savePlayerData(data)
        if (success) {
            // Broadcast update to other servers if sync is enabled
            broadcastDataUpdate(data)
        }
        return success
    }

    /**
     * Broadcasts a data update notification to other servers via sync service.
     */
    private fun broadcastDataUpdate(data: PlayerData) {
        val syncService = plugin.serviceManager.syncService
        if (syncService != null && syncService.isEnabled) {
            syncService.broadcastUpdate(data.uuid, data.group, data.version)
            Logging.debug { "Broadcast sync update for ${data.uuid} in group ${data.group}, version ${data.version}" }
        }
    }

    /**
     * Saves player data immediately (bypasses write-behind).
     */
    suspend fun savePlayerDataImmediate(data: PlayerData): Boolean {
        normalizeSlot(data)

        // Increment version for sync conflict detection
        data.version++

        val success = storage.savePlayerData(data)
        if (success) {
            if (cache.isEnabled()) {
                cache.put(data, markDirty = false)
            }
            // Broadcast update to other servers if sync is enabled
            broadcastDataUpdate(data)
        }
        return success
    }

    // ═══════════════════════════════════════════════════════════════════
    // Storage slots
    // ═══════════════════════════════════════════════════════════════════
    //
    // Every entry is keyed (uuid, group, slot). For a group that separates gamemode inventories
    // the slot is the gamemode; for any other group it is the single combined slot (null here,
    // `<group>_DEFAULT.yml` / a `DEFAULT` row in storage, `<uuid>_<group>` in the cache). Saves and
    // loads both go through the two functions below, so they can never disagree about the key.

    /**
     * Whether [group] keeps one inventory per gamemode: the global
     * `features.separate-gamemode-inventories` switch and the group's own setting must both be on.
     * Null when the group is not (or no longer) configured, in which case callers keep whatever
     * slot they were given.
     */
    fun isGameModeSeparated(group: String): Boolean? {
        val settings = try {
            plugin.serviceManager.groupService.getGroup(group)?.settings
        } catch (e: Exception) {
            null
        } ?: return null
        return plugin.configManager.mainConfig.features.separateGamemodeInventories &&
            settings.separateGameModeInventories
    }

    /**
     * The slot data for [group] in [gameMode] is stored in: [gameMode] for gamemode-separated
     * groups, null (the combined slot) for the others.
     */
    fun storageGameMode(group: String, gameMode: GameMode?): GameMode? =
        if (isGameModeSeparated(group) == false) null else gameMode

    /** Points [data] at the slot its group's settings call for. */
    private fun normalizeSlot(data: PlayerData) {
        isGameModeSeparated(data.group)?.let { separated -> data.combined = !separated }
    }

    /**
     * Loads player data.
     *
     * For a group that does not separate gamemode inventories [gameMode] is ignored. For a
     * gamemode-separated group a null [gameMode] means "whichever of the player's entries in this
     * group was saved last".
     */
    suspend fun loadPlayerData(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? =
        loadPlayerDataResult(uuid, group, gameMode).dataOrNull

    /**
     * Loads player data like [loadPlayerData], telling a missing entry ([LoadResult.Missing]) from
     * one that could not be read ([LoadResult.Failed]). Anything that applies the result to a
     * player or may save over it must use this and leave both alone on failure.
     */
    suspend fun loadPlayerDataResult(uuid: UUID, group: String, gameMode: GameMode?): LoadResult {
        val slot = storageGameMode(group, gameMode)

        if (slot == null && isGameModeSeparated(group) != false) {
            // No single slot to cache under: compare what is cached (possibly not yet flushed)
            // with what storage reports and take the newest.
            val cached = cache.getAllForPlayer(uuid).values.filter { it.group == group }
            val stored = storage.loadPlayerDataResult(uuid, group, null)
            if (stored is LoadResult.Failed) return stored
            val newest = (cached + listOfNotNull(stored.dataOrNull)).maxByOrNull { it.timestamp }
                ?: return LoadResult.Missing
            return if (newest === stored.dataOrNull) stored else LoadResult.Found(newest)
        }

        cache.get(uuid, group, slot)?.let { return LoadResult.Found(it) }
        val result = storage.loadPlayerDataResult(uuid, group, slot)
        if (result is LoadResult.Found) {
            // A save that raced this load is newer than what was read; keep the cached entry then.
            val raced = cache.get(uuid, group, slot)
            if (raced != null) return LoadResult.Found(raced)
            cache.put(result.data)
        }
        return result
    }

    /**
     * Loads all player data for a player.
     */
    suspend fun loadAllPlayerData(uuid: UUID): Map<String, PlayerData> {
        // Check cache first
        if (cache.isEnabled()) {
            val cached = cache.getAllForPlayer(uuid)
            if (cached.isNotEmpty()) {
                // Load any missing from storage and merge
                val fromStorage = storage.loadAllPlayerData(uuid)
                // Cache keys carry the uuid; report entries under the same slot keys storage uses.
                val merged = cached.values.associateByTo(mutableMapOf()) { PlayerDataSerializer.slotKey(it) }

                fromStorage.forEach { (key, data) ->
                    if (!merged.containsKey(key)) {
                        merged[key] = data
                        cache.put(data)
                    }
                }

                return merged
            }
        }

        // Load from storage
        val data = storage.loadAllPlayerData(uuid)

        // Populate cache
        if (cache.isEnabled()) {
            data.values.forEach { cache.put(it) }
        }

        return data
    }

    /**
     * Deletes player data.
     */
    suspend fun deletePlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        val slot = storageGameMode(group, gameMode)
        if (slot == null) {
            // Combined slot, or "every gamemode" of a separated group: storage removes all of the
            // player's entries in the group, so the cache must too.
            cache.invalidatePlayerGroup(uuid, group)
        } else {
            cache.invalidate(uuid, group, slot)
        }
        return storage.deletePlayerData(uuid, group, slot)
    }

    /**
     * Deletes all player data.
     */
    suspend fun deleteAllPlayerData(uuid: UUID): Int {
        cache.invalidatePlayer(uuid)
        return storage.deleteAllPlayerData(uuid)
    }

    /**
     * Checks if player data exists.
     */
    suspend fun hasPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        val slot = storageGameMode(group, gameMode)
        if (cache.contains(uuid, group, slot)) {
            return true
        }
        return storage.hasPlayerData(uuid, group, slot)
    }

    /**
     * Convenience method to check if player has any data for a group.
     */
    suspend fun hasData(uuid: UUID, group: String): Boolean {
        return hasPlayerData(uuid, group, null) ||
               hasPlayerData(uuid, group, GameMode.SURVIVAL) ||
               hasPlayerData(uuid, group, GameMode.CREATIVE)
    }

    /**
     * Alias for hasPlayerData without requiring GameMode for import compatibility.
     * Checks if any data exists for the player in the group.
     */
    suspend fun hasPlayerData(uuid: UUID, group: String): Boolean {
        return hasData(uuid, group)
    }

    /**
     * Convenience alias for loadPlayerData.
     */
    suspend fun load(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? {
        return loadPlayerData(uuid, group, gameMode)
    }

    /**
     * Gets all player UUIDs.
     */
    suspend fun getAllPlayerUUIDs(): Set<UUID> = storage.getAllPlayerUUIDs()

    /**
     * Gets groups for a player.
     */
    suspend fun getPlayerGroups(uuid: UUID): Set<String> = storage.getPlayerGroups(uuid)

    /**
     * Saves multiple player data in a batch.
     */
    suspend fun savePlayerDataBatch(dataList: List<PlayerData>): Int {
        dataList.forEach { normalizeSlot(it) }

        val count = storage.savePlayerDataBatch(dataList)

        // Update cache
        if (cache.isEnabled()) {
            dataList.forEach { data ->
                cache.put(data, markDirty = false)
            }
        }

        return count
    }

    /**
     * Invalidates cache for a player.
     */
    fun invalidateCache(uuid: UUID) {
        cache.invalidatePlayer(uuid)
    }

    /**
     * Invalidates specific cache entry.
     */
    fun invalidateCache(uuid: UUID, group: String, gameMode: GameMode?) {
        cache.invalidate(uuid, group, storageGameMode(group, gameMode))
    }

    /**
     * Invalidates every cache entry a player has in a group, whatever slot it is in.
     */
    fun invalidateCacheForGroup(uuid: UUID, group: String) {
        cache.invalidatePlayerGroup(uuid, group)
    }

    /**
     * Another server wrote [uuid]'s data in [group] (all groups when null): drop what is cached
     * here so the next load reads it from storage. Every slot of the group goes, since a
     * gamemode-separated group caches one entry per gamemode. Saves of ours that are not written
     * yet are kept; dropping them would lose them.
     */
    fun onRemoteUpdate(uuid: UUID, group: String?) {
        val count = cache.invalidateWrittenEntries(uuid, group)
        Logging.debug { "Cache invalidated for $uuid (group: ${group ?: "all"}, $count entries) via sync" }
    }

    /**
     * Clears all cache entries.
     */
    fun clearCache(): Int = cache.clear()

    /**
     * Gets cache statistics.
     */
    fun getCacheStats() = cache.getStats()

    /**
     * Gets storage entry count.
     */
    suspend fun getEntryCount(): Int = storage.getEntryCount()

    /**
     * Gets storage size.
     */
    suspend fun getStorageSize(): Long = storage.getStorageSize()

    /**
     * Checks storage health.
     */
    suspend fun isHealthy(): Boolean = storage.isHealthy()

    /**
     * Flushes all dirty cache entries to storage.
     */
    suspend fun flushDirtyEntries(): Int {
        val dirty = cache.getDirtyEntries()
        if (dirty.isEmpty()) return 0

        Logging.debug { "Flushing ${dirty.size} dirty cache entries" }

        // NOTE: each entry's version was already incremented by savePlayerData when it was marked
        // dirty. Do NOT increment again here, or persisted versions drift ahead of reality and trip
        // sync conflict detection.

        val savedCount = storage.savePlayerDataBatch(dirty)

        if (savedCount == dirty.size) {
            // Full success: mark clean and broadcast updates.
            dirty.forEach { data ->
                // A save that replaced the entry during the write is not on disk yet.
                cache.markCleanIfCurrent(data)
                // Broadcast update to other servers if sync is enabled
                broadcastDataUpdate(data)
            }
        } else {
            // Partial/total failure. savePlayerDataBatch reports only a count, not which entries
            // failed, so keep them ALL dirty for the next flush rather than marking them clean and
            // silently dropping whatever did not persist. Re-saving the ones that succeeded is
            // harmless (idempotent upsert).
            Logging.warning(
                "Write-behind flush persisted $savedCount/${dirty.size} entries; " +
                    "keeping the remainder dirty for retry"
            )
        }

        return savedCount
    }

    /**
     * Writes [uuid]'s saves that are still waiting in the write-behind cache. Network sync calls
     * this before giving up the player's lock, so the next server reads their latest inventory.
     *
     * @return true when nothing of theirs is left unwritten
     */
    suspend fun flushPlayer(uuid: UUID): Boolean {
        val dirty = cache.getDirtyEntries().filter { it.uuid == uuid }
        if (dirty.isEmpty()) return true

        val saved = storage.savePlayerDataBatch(dirty)
        if (saved != dirty.size) {
            Logging.warning("Wrote $saved/${dirty.size} pending saves for $uuid; keeping them dirty for retry")
            return false
        }
        dirty.forEach { data ->
            cache.markCleanIfCurrent(data)
            broadcastDataUpdate(data)
        }
        return true
    }

    /**
     * Whether the background write-behind job is currently running. When false, async saves must
     * persist themselves rather than relying on a flush that will never happen.
     */
    private fun isWriteBehindActive(): Boolean = writeBehindJob?.isActive == true

    /**
     * Starts the write-behind background job.
     */
    private fun startWriteBehind() {
        writeBehindJob = scope.launch {
            while (isActive) {
                delay(cache.writeBehindDelayMs)

                try {
                    val flushed = flushDirtyEntries()
                    if (flushed > 0) {
                        Logging.debug { "Write-behind: saved $flushed entries" }
                    }
                } catch (e: Exception) {
                    Logging.error("Write-behind error", e)
                }
            }
        }

        Logging.debug { "Write-behind job started (delay: ${cache.writeBehindDelayMs}ms)" }
    }

}
