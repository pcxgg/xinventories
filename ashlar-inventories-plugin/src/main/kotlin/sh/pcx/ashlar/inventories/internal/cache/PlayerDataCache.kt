package sh.pcx.ashlar.inventories.internal.cache

import sh.pcx.ashlar.inventories.internal.model.legacy.model.CacheStatistics
import sh.pcx.ashlar.inventories.internal.config.CacheConfig
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import org.bukkit.GameMode
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Specialized cache for player inventory data.
 * Provides convenient methods for player-specific operations.
 *
 * Saves not written to storage yet (dirty entries) are held in [pending], outside the
 * size-capped, expiring cache: eviction or expiry can drop a written entry, never an unwritten
 * one. Reads see a pending entry first. Only a write to storage ([markCleanIfCurrent] and
 * friends) or an explicit delete of the player's data ([invalidate], [invalidatePlayer],
 * [invalidatePlayerGroup], [invalidateGroup], [clear]) removes one.
 */
class PlayerDataCache(config: CacheConfig) {

    private val cache: Cache<String, PlayerData>
    private val enabled: Boolean = config.enabled

    // Saves not written yet, by cache key. Kept here and not only in the cache, which may evict them.
    private val pending = ConcurrentHashMap<String, PlayerData>()

    // Makes "replace an entry and mark it dirty" and "mark it clean if unchanged" atomic.
    private val dirtyLock = Any()

    // Write-behind delay in milliseconds
    val writeBehindDelayMs: Long = config.writeBehindSeconds * 1000L

    init {
        cache = if (enabled) {
            CaffeineCache(
                maxSize = config.maxSize,
                ttlMinutes = config.ttlMinutes,
                recordStats = true
            )
        } else {
            // No-op cache when disabled
            NoOpCache()
        }

        Logging.debug { "PlayerDataCache initialized (enabled=$enabled, maxSize=${config.maxSize}, ttl=${config.ttlMinutes}min)" }
    }

    /**
     * Gets player data from cache.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode
     * @return Cached PlayerData or null
     */
    fun get(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? {
        val key = makeKey(uuid, group, gameMode)
        pending[key]?.let { return it }
        if (!enabled) return null
        return cache.get(key)
    }

    /**
     * The save of this slot not written to storage yet, or null. Never evicted or expired; see the
     * class comment for what removes it.
     */
    fun getPending(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? =
        pending[makeKey(uuid, group, gameMode)]

    /**
     * Gets player data from cache, loading from source if not present.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode
     * @param loader Function to load data if not cached
     * @return PlayerData or null
     */
    suspend fun getOrLoad(
        uuid: UUID,
        group: String,
        gameMode: GameMode?,
        loader: suspend () -> PlayerData?
    ): PlayerData? {
        val key = makeKey(uuid, group, gameMode)
        pending[key]?.let { return it }
        if (!enabled) return loader()

        return cache.get(key, loader)
    }

    /**
     * Puts player data into the cache.
     *
     * @param data The player data to cache
     * @param markDirty Whether to mark as dirty for write-behind
     */
    fun put(data: PlayerData, markDirty: Boolean = false) {
        // A save waiting to be written is held even with caching off: it must not be lost.
        if (!enabled && !markDirty) return

        val key = makeKey(data.uuid, data.group, data.storageGameMode)
        synchronized(dirtyLock) {
            if (enabled) cache.put(key, data)

            if (markDirty) {
                pending[key] = data
                data.dirty = true
            } else {
                // A written copy at least as new replaces what was waiting for this slot; an
                // older one (a load that raced a save) never does.
                val waiting = pending[key]
                if (waiting != null && (waiting === data || data.version >= waiting.version)) {
                    pending.remove(key)
                    waiting.dirty = false
                }
            }
        }

        Logging.debug { "Cached data for ${data.uuid} in ${data.group}/${data.gameMode}" }
    }

    /**
     * Invalidates cache entries for a player.
     *
     * @param uuid Player UUID
     * @return Number of entries invalidated
     */
    fun invalidatePlayer(uuid: UUID): Int {
        val prefix = uuid.toString()
        // Also drop saves not written yet: this is a delete of the player's data.
        pending.keys.removeIf { it.startsWith(prefix) }
        if (!enabled) return 0

        val count = cache.invalidateIf { key -> key.startsWith(prefix) }

        Logging.debug { "Invalidated $count cache entries for $uuid" }
        return count
    }

    /**
     * Invalidates a specific cache entry.
     *
     * @param uuid Player UUID
     * @param group Group name
     * @param gameMode Optional gamemode
     * @return The invalidated data, or null
     */
    fun invalidate(uuid: UUID, group: String, gameMode: GameMode?): PlayerData? {
        val key = makeKey(uuid, group, gameMode)
        val unwritten = pending.remove(key)
        if (!enabled) return unwritten
        return cache.invalidate(key) ?: unwritten
    }

    /**
     * Invalidates all cache entries for a group.
     *
     * @param group Group name
     * @return Number of entries invalidated
     */
    fun invalidateGroup(group: String): Int {
        pending.keys.removeIf { isGroupKey(it, group) }
        if (!enabled) return 0

        val count = cache.invalidateIf { key -> isGroupKey(key, group) }

        Logging.debug { "Invalidated $count cache entries for group $group" }
        return count
    }

    /**
     * Invalidates every entry a player has in a group: the combined slot and each gamemode.
     *
     * @return Number of entries invalidated
     */
    fun invalidatePlayerGroup(uuid: UUID, group: String): Int {
        val prefix = "${uuid}_"
        val matches = { key: String -> key.startsWith(prefix) && isGroupKey(key, group) }
        pending.keys.removeIf(matches)
        if (!enabled) return 0
        val count = cache.invalidateIf(matches)

        Logging.debug { "Invalidated $count cache entries for $uuid in group $group" }
        return count
    }

    /**
     * Drops what is cached for [uuid] in [group] (every group when null), in every slot, except
     * entries not written yet: those are this server's newest saves and are kept for the flush.
     *
     * @return Number of entries invalidated
     */
    fun invalidateWrittenEntries(uuid: UUID, group: String?): Int {
        if (!enabled) return 0

        val prefix = "${uuid}_"
        synchronized(dirtyLock) {
            return cache.invalidateIf { key ->
                key.startsWith(prefix) && (group == null || isGroupKey(key, group)) && !pending.containsKey(key)
            }
        }
    }

    /**
     * Drops the cached copy of one slot unless it is a save not written yet, which is kept.
     *
     * @return true when an entry was dropped
     */
    fun invalidateWritten(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        if (!enabled) return false
        val key = makeKey(uuid, group, gameMode)
        synchronized(dirtyLock) {
            if (pending.containsKey(key)) return false
            return cache.invalidate(key) != null
        }
    }

    /**
     * Clears every cached entry except saves not written yet.
     *
     * @return Number of entries cleared
     */
    fun clearWritten(): Int {
        if (!enabled) return 0
        synchronized(dirtyLock) {
            return cache.invalidateIf { !pending.containsKey(it) }
        }
    }

    /**
     * Clears the entire cache.
     *
     * @return Number of entries cleared
     */
    fun clear(): Int {
        pending.clear()
        if (!enabled) return 0

        val count = cache.invalidateAll()

        Logging.debug { "Cleared $count cache entries" }
        return count
    }

    /**
     * Gets all dirty entries that need to be persisted.
     *
     * @return List of dirty PlayerData
     */
    fun getDirtyEntries(): List<PlayerData> = pending.values.toList()

    /**
     * Marks entries as clean after persistence.
     *
     * @param keys Keys that were persisted
     */
    fun markClean(keys: Collection<String>) {
        keys.forEach { key ->
            pending.remove(key)?.dirty = false
            if (enabled) cache.get(key)?.dirty = false
        }
    }

    /**
     * Marks [data] clean after it was written, unless a newer save replaced it in the cache
     * meanwhile: that one has not been written yet and must stay dirty.
     */
    fun markCleanIfCurrent(data: PlayerData) {
        val key = makeKey(data.uuid, data.group, data.storageGameMode)
        synchronized(dirtyLock) {
            if (pending[key] === data) {
                pending.remove(key)
                data.dirty = false
                // Written now: an ordinary cached entry, which the cache may evict.
                if (enabled) cache.put(key, data)
            }
        }
    }

    /**
     * Marks the entry [data] is cached under as clean.
     */
    fun markClean(data: PlayerData) = markClean(data.uuid, data.group, data.storageGameMode)

    /**
     * Marks a specific entry as clean.
     */
    fun markClean(uuid: UUID, group: String, gameMode: GameMode?) {
        markClean(listOf(makeKey(uuid, group, gameMode)))
    }

    /**
     * Gets all cached data for a player.
     *
     * @param uuid Player UUID
     * @return Map of group_gamemode to PlayerData
     */
    fun getAllForPlayer(uuid: UUID): Map<String, PlayerData> {
        val prefix = uuid.toString()
        val all = mutableMapOf<String, PlayerData>()
        if (enabled) {
            cache.keys().filter { it.startsWith(prefix) }.forEach { key -> cache.get(key)?.let { all[key] = it } }
        }
        pending.forEach { (key, data) -> if (key.startsWith(prefix)) all[key] = data }
        return all
    }

    /**
     * Checks if data is cached.
     */
    fun contains(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        val key = makeKey(uuid, group, gameMode)
        if (pending.containsKey(key)) return true
        if (!enabled) return false
        return cache.contains(key)
    }

    /**
     * Gets cache statistics.
     */
    fun getStats(): CacheStatistics {
        return cache.stats()
    }

    /**
     * Gets the number of dirty entries.
     */
    fun getDirtyCount(): Int = pending.size

    /**
     * Performs cache maintenance.
     */
    fun cleanUp() {
        cache.cleanUp()
    }

    /**
     * Whether caching is enabled.
     */
    fun isEnabled(): Boolean = enabled

    /**
     * Whether [key] (`<uuid>_<group>` or `<uuid>_<group>_<GAMEMODE>`) belongs to [group]. Group
     * names may themselves contain underscores, so the key is matched from the known uuid length
     * instead of being split.
     */
    private fun isGroupKey(key: String, group: String): Boolean {
        if (key.length <= UUID_LENGTH + 1) return false
        val rest = key.substring(UUID_LENGTH + 1)
        if (rest == group) return true
        if (!rest.startsWith("${group}_")) return false
        val gameMode = rest.substring(group.length + 1)
        return GameMode.entries.any { it.name == gameMode }
    }

    private fun makeKey(uuid: UUID, group: String, gameMode: GameMode?): String {
        return PlayerDataSerializer.cacheKey(uuid, group, gameMode)
    }

    private companion object {
        const val UUID_LENGTH = 36
    }

    /**
     * No-op cache implementation for when caching is disabled.
     */
    private class NoOpCache<K : Any, V : Any> : Cache<K, V> {
        override fun get(key: K): V? = null
        override suspend fun get(key: K, loader: suspend () -> V?): V? = loader()
        override fun put(key: K, value: V) {}
        override fun putIfAbsent(key: K, value: V): Boolean = false
        override fun invalidate(key: K): V? = null
        override fun invalidateIf(predicate: (K) -> Boolean): Int = 0
        override fun invalidateAll(): Int = 0
        override fun contains(key: K): Boolean = false
        override fun keys(): Set<K> = emptySet()
        override fun size(): Int = 0
        override fun stats(): CacheStatistics = CacheStatistics(0, 0, 0, 0, 0, 0)
        override fun cleanUp() {}
    }
}
