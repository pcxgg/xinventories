package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException
import sh.pcx.ashlar.inventories.internal.util.Logging
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Service for managing per-group economy balances.
 * Wraps Vault economy operations and routes them to the correct group storage.
 *
 * NOTE: This service requires the `balances` field to be added to PlayerData.
 * Integration point: PlayerData.balances: MutableMap<String, Double> = mutableMapOf()
 */
class EconomyService(
    private val plugin: PluginContext,
    private val storageService: StorageService,
    private val groupService: GroupService,
    /** The group whose inventory [Player] holds now, null before their join load assigned one. */
    private val heldGroupOf: (Player) -> String? = { plugin.serviceManager.inventoryService.getCurrentGroup(it) },
    /**
     * Writes changed balances to storage a moment after a change (see [scheduleSave]): the storage
     * dispatcher on the plugin scope, after [SAVE_DELAY_MILLIS].
     */
    private val saveSoon: (suspend () -> Unit) -> Unit = { block ->
        plugin.scope.launch(plugin.storageDispatcher) {
            delay(SAVE_DELAY_MILLIS)
            block()
        }
    },
    /** Runs a storage read in the background (the storage dispatcher on the plugin scope). */
    private val inBackground: (suspend () -> Unit) -> Unit = { block ->
        plugin.scope.launch(plugin.storageDispatcher) { block() }
    }
) {

    companion object {
        /** How long after a balance change it is written: changes made meanwhile go in the same write. */
        const val SAVE_DELAY_MILLIS = 1_000L

        /** Reads of one balance before one that another server's write interrupted is answered. */
        private const val MAX_READS = 3
    }

    // One write of the changed balances at a time (a scheduled one and the one at shutdown).
    private val saveMutex = Mutex()

    // A write of the changed balances is scheduled and has not started yet.
    private val saveScheduled = AtomicBoolean(false)

    // In-memory balance cache for quick access
    // Key: "uuid:group", Value: balance
    private val balanceCache = ConcurrentHashMap<String, Double>()

    // Pending balance changes for batch saving
    private val pendingChanges = ConcurrentHashMap<String, Double>()

    // The last balance seen for each "uuid:group", kept when the cache is cleared: what getBalance
    // answers while a balance is being read again.
    private val lastKnown = ConcurrentHashMap<String, Double>()

    // Deposits made while the balance was not in memory, added to it once it has been read.
    private val pendingCredits = ConcurrentHashMap<String, Double>()

    // Balances being read in the background.
    private val loading: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // Guards the read-modify-write of one balance against a background read finishing meanwhile.
    private val balanceLock = Any()

    // Balances another server wrote since this one read them (network sync, [onRemoteUpdate]): not
    // answered from memory until read again, and never written back into an inventory save.
    private val stale: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // How often each balance was marked stale; a read that started before the last mark may have
    // read the older record and is not kept.
    private val invalidations = ConcurrentHashMap<String, Long>()

    /** What [withdraw] did. */
    enum class WithdrawResult {
        SUCCESS,
        INSUFFICIENT_FUNDS,
        /** The balance was not in memory; it is being read, try again shortly. */
        NOT_LOADED,
        FAILED
    }

    // Whether economy integration is enabled
    private var enabled: Boolean = false

    // Whether balances are separated by group
    private var separateByGroup: Boolean = true

    // Bridge to Vault economy (loaded only when Vault is present)
    private var vaultBridge: VaultEconomyBridge? = null

    /**
     * Initializes the economy service.
     */
    fun initialize() {
        val config = plugin.configManager.mainConfig
        val economyConfig = config.economy

        enabled = economyConfig.enabled
        separateByGroup = economyConfig.separateByGroup

        if (!enabled) {
            Logging.info("Economy integration is disabled")
            return
        }

        // Try to get the existing Vault economy provider to wrap (only if Vault is present)
        if (Bukkit.getPluginManager().getPlugin("Vault") != null) {
            try {
                vaultBridge = VaultEconomyBridge()
                if (vaultBridge?.initialize() == true) {
                    Logging.info("Found existing Vault economy provider: ${vaultBridge?.getProviderName()}")
                } else {
                    vaultBridge = null
                    Logging.info("No existing Vault economy provider found - Ashlar Inventories will provide economy")
                }
            } catch (e: Exception) {
                vaultBridge = null
                Logging.debug { "Vault bridge initialization failed: ${e.message}" }
            }
        } else {
            Logging.info("Vault not found - economy will use internal storage only")
        }

        Logging.info("EconomyService initialized (enabled: $enabled, separate by group: $separateByGroup)")
    }

    /**
     * The group whose balance is [player]'s current one: the group whose inventory they hold (which
     * accounts for region and conditional groups and for a switch still in progress), or, before
     * their join load assigned one, the group [GroupService.getGroupForPlayer] resolves for them.
     */
    fun currentGroupOf(player: Player): String = heldGroupOf(player) ?: groupService.getGroupForPlayer(player).name

    /**
     * Checks if economy integration is enabled.
     */
    fun isEnabled(): Boolean = enabled

    /**
     * Checks if balances are separated by group.
     */
    fun isSeparateByGroup(): Boolean = separateByGroup

    /**
     * Gets a player's balance for a specific group.
     *
     * @param player The player
     * @param group The group name (or null for current group)
     * @return The player's balance in the group
     */
    fun getBalance(player: Player, group: String? = null): Double {
        if (!enabled) return vaultBridge?.getBalance(player) ?: 0.0

        val targetGroup = group ?: currentGroupOf(player)
        return getBalance(player.uniqueId, targetGroup)
    }

    /**
     * Gets a player's balance for a specific group by UUID. Never waits for storage.
     *
     * Online players' balances are read in the background when they join ([warm]) and stay in
     * memory after they leave, so this answers from memory for every player seen since the server
     * started. A balance that is not in memory starts a background read and this returns the last
     * balance seen for it (plus deposits made since), or 0 when there is none; it answers with the
     * stored balance once the read has finished. Use [getBalanceAsync] where the exact stored
     * value matters. Vault calls this on the server thread, which is why it does not wait.
     *
     * @param uuid The player's UUID
     * @param group The group name
     * @return The player's balance in the group
     */
    fun getBalance(uuid: UUID, group: String): Double {
        if (!enabled || !hasOwnBalance(group)) {
            val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
            return vaultBridge?.getBalance(offlinePlayer) ?: 0.0
        }

        cachedBalance(uuid, group)?.let { return it }

        loadInBackground(uuid, group)
        val key = getCacheKey(uuid, group)
        return (lastKnown[key] ?: 0.0) + (pendingCredits[key] ?: 0.0)
    }

    /** True when [uuid]'s balance in [group] is in memory (so the synchronous calls are exact). */
    fun isLoaded(uuid: UUID, group: String): Boolean = cachedBalance(uuid, group) != null

    /** Starts reading a balance that is not in memory, once at a time per balance. */
    private fun loadInBackground(uuid: UUID, group: String) {
        val key = getCacheKey(uuid, group)
        if (!loading.add(key)) return
        try {
            inBackground {
                try {
                    getBalanceAsync(uuid, group)
                } finally {
                    loading.remove(key)
                }
            }
        } catch (e: Exception) {
            loading.remove(key)
            Logging.debug { "Could not start reading the balance of $uuid in $group: ${e.message}" }
        }
    }

    /**
     * The balance when it is in memory (read before, or changed and not saved yet), else null.
     * Never touches storage.
     */
    fun cachedBalance(uuid: UUID, group: String): Double? {
        val cacheKey = getCacheKey(uuid, group)
        return balanceCache[cacheKey] ?: pendingChanges[cacheKey]
    }

    /**
     * Gets a player's balance for a group like [getBalance], suspending on the storage read
     * instead of blocking. 0 when the record cannot be read (nothing is cached then).
     */
    suspend fun getBalanceAsync(uuid: UUID, group: String): Double {
        if (!enabled || !hasOwnBalance(group)) return getBalance(uuid, group)
        cachedBalance(uuid, group)?.let { return it }
        return try {
            loadBalanceFromStorage(uuid, group)
        } catch (e: Exception) {
            Logging.debug { "Failed to load balance for $uuid in $group: ${e.message}" }
            0.0
        }
    }

    /** Every group balance of [uuid] above zero, like [getAllBalances], without blocking. */
    suspend fun getAllBalancesAsync(uuid: UUID): Map<String, Double> {
        if (!enabled || !separateByGroup) return getAllBalances(uuid)
        return groupService.getAllGroups()
            .associate { it.name to getBalanceAsync(uuid, it.name) }
            .filterValues { it > 0.0 }
    }

    /**
     * Reads [uuid]'s balances in every group into memory in the background (on join), so the
     * synchronous [getBalance] (Vault, placeholders) answers for online players without blocking.
     *
     * With [refresh] (a network: the player may come from another server) the balances this server
     * remembers are read again, since another server may have changed them; a change made here and
     * not written yet is kept.
     */
    fun warm(uuid: UUID, refresh: Boolean = false) {
        if (!enabled || !separateByGroup) return
        if (refresh) onRemoteUpdate(uuid, null)
        inBackground {
            groupService.getAllGroups().filter { hasOwnBalance(it.name) }.forEach { getBalanceAsync(uuid, it.name) }
        }
    }

    /**
     * Loads a balance from storage. Deposits made while it was not in memory are added to it (and
     * saved); a balance set meanwhile wins over the stored one.
     */
    private suspend fun loadBalanceFromStorage(uuid: UUID, group: String): Double {
        val cacheKey = getCacheKey(uuid, group)
        var attempt = 0
        while (true) {
            val generation = invalidations[cacheKey] ?: 0L
            // Try to load player data for the group. An unreadable record throws instead of reading
            // as a zero balance (which would be cached and then written back).
            val playerData = storageService.loadPlayerDataForUpdate(uuid, group, null)
            val stored = playerData?.balances?.get(group) ?: 0.0

            val credited = synchronized(balanceLock) {
                cachedBalance(uuid, group)?.let { return it }
                if ((invalidations[cacheKey] ?: 0L) != generation) {
                    // Another server wrote the balance while this read ran: it may have read the
                    // older record. Read again; after a few tries answer without keeping it.
                    if (++attempt < MAX_READS) return@synchronized null
                    return stored + (pendingCredits[cacheKey] ?: 0.0)
                }
                val credit = pendingCredits.remove(cacheKey) ?: 0.0
                val balance = stored + credit
                balanceCache[cacheKey] = balance
                lastKnown[cacheKey] = balance
                stale.remove(cacheKey)
                if (credit != 0.0) pendingChanges[cacheKey] = balance
                credit to balance
            } ?: continue
            if (credited.first != 0.0) scheduleSave(uuid, group)
            return credited.second
        }
    }

    /**
     * Gets all balances for a player across all groups.
     *
     * From memory like [getBalance]: balances not in memory are read in the background and count
     * as their last known value meanwhile; see [getAllBalancesAsync].
     *
     * @param uuid The player's UUID
     * @return Map of group name to balance
     */
    fun getAllBalances(uuid: UUID): Map<String, Double> {
        if (!enabled || !separateByGroup) {
            val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
            val globalBalance = vaultBridge?.getBalance(offlinePlayer) ?: 0.0
            return mapOf("global" to globalBalance)
        }

        val balances = mutableMapOf<String, Double>()

        // Get all groups and their balances
        groupService.getAllGroups().forEach { group ->
            val balance = getBalance(uuid, group.name)
            if (balance > 0.0) {
                balances[group.name] = balance
            }
        }

        return balances
    }

    /**
     * Sets a player's balance for a specific group.
     *
     * @param player The player
     * @param amount The new balance
     * @param group The group name (or null for current group)
     * @return True if successful
     */
    fun setBalance(player: Player, amount: Double, group: String? = null): Boolean {
        if (!enabled) {
            return vaultBridge?.setBalance(player, amount) ?: false
        }

        val targetGroup = group ?: currentGroupOf(player)
        return setBalance(player.uniqueId, targetGroup, amount)
    }

    /**
     * Sets a player's balance for a specific group by UUID.
     *
     * @param uuid The player's UUID
     * @param group The group name
     * @param amount The new balance
     * @return True if successful
     */
    fun setBalance(uuid: UUID, group: String, amount: Double): Boolean {
        if (!enabled) return false

        if (!hasOwnBalance(group)) {
            val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
            return vaultBridge?.setBalance(offlinePlayer, amount) ?: false
        }

        val cacheKey = getCacheKey(uuid, group)
        val sanitizedAmount = amount.coerceAtLeast(0.0)

        synchronized(balanceLock) {
            // An absolute balance replaces deposits still waiting for the stored one.
            pendingCredits.remove(cacheKey)
            balanceCache[cacheKey] = sanitizedAmount
            pendingChanges[cacheKey] = sanitizedAmount
            lastKnown[cacheKey] = sanitizedAmount
            stale.remove(cacheKey)
        }

        // Schedule save
        scheduleSave(uuid, group)

        Logging.debug { "Set balance for $uuid in $group to $sanitizedAmount" }
        return true
    }

    /**
     * Deposits money to a player's balance in a group.
     *
     * @param player The player
     * @param amount The amount to deposit
     * @param group The group name (or null for current group)
     * @return True if successful
     */
    fun deposit(player: Player, amount: Double, group: String? = null): Boolean {
        if (amount < 0) return false

        val targetGroup = group ?: currentGroupOf(player)
        if (!enabled || !hasOwnBalance(targetGroup)) {
            val currentBalance = getBalance(player, targetGroup)
            return setBalance(player, currentBalance + amount, targetGroup)
        }
        return deposit(player.uniqueId, targetGroup, amount)
    }

    /**
     * Adds [amount] to [uuid]'s balance in [group]. When the balance is not in memory the deposit is
     * kept and added once the stored balance has been read (started here), so it never replaces a
     * balance that was not read.
     */
    fun deposit(uuid: UUID, group: String, amount: Double): Boolean {
        if (amount < 0 || !enabled) return false
        if (!hasOwnBalance(group)) return setBalance(uuid, group, getBalance(uuid, group) + amount)

        synchronized(balanceLock) {
            val current = cachedBalance(uuid, group)
            if (current != null) return setBalance(uuid, group, current + amount)
            pendingCredits.merge(getCacheKey(uuid, group), amount, Double::plus)
        }
        loadInBackground(uuid, group)
        return true
    }

    /**
     * Withdraws money from a player's balance in a group.
     *
     * @param player The player
     * @param amount The amount to withdraw
     * @param group The group name (or null for current group)
     * @return True if successful, false if insufficient funds
     */
    fun withdraw(player: Player, amount: Double, group: String? = null): Boolean {
        if (amount < 0) return false

        val targetGroup = group ?: currentGroupOf(player)
        if (!enabled || !hasOwnBalance(targetGroup)) {
            val currentBalance = getBalance(player, targetGroup)
            if (currentBalance < amount) return false
            return setBalance(player, currentBalance - amount, targetGroup)
        }
        return withdraw(player.uniqueId, targetGroup, amount) == WithdrawResult.SUCCESS
    }

    /**
     * Takes [amount] from [uuid]'s balance in [group]. Only a balance in memory can be checked:
     * otherwise this starts reading it and answers [WithdrawResult.NOT_LOADED] (try again shortly).
     */
    fun withdraw(uuid: UUID, group: String, amount: Double): WithdrawResult {
        if (amount < 0 || !enabled) return WithdrawResult.FAILED
        if (!hasOwnBalance(group)) {
            val balance = getBalance(uuid, group)
            if (balance < amount) return WithdrawResult.INSUFFICIENT_FUNDS
            return if (setBalance(uuid, group, balance - amount)) WithdrawResult.SUCCESS else WithdrawResult.FAILED
        }

        synchronized(balanceLock) {
            val current = cachedBalance(uuid, group)
            if (current != null) {
                if (current < amount) return WithdrawResult.INSUFFICIENT_FUNDS
                return if (setBalance(uuid, group, current - amount)) WithdrawResult.SUCCESS else WithdrawResult.FAILED
            }
        }
        loadInBackground(uuid, group)
        return WithdrawResult.NOT_LOADED
    }

    /**
     * Transfers money between groups for a player.
     *
     * @param player The player
     * @param fromGroup The source group
     * @param toGroup The destination group
     * @param amount The amount to transfer
     * @return True if successful
     */
    fun transfer(player: Player, fromGroup: String, toGroup: String, amount: Double): Boolean {
        return transfer(player.uniqueId, fromGroup, toGroup, amount)
    }

    /**
     * Transfers money between groups for a player by UUID.
     *
     * @param uuid The player's UUID
     * @param fromGroup The source group
     * @param toGroup The destination group
     * @param amount The amount to transfer
     * @return True if successful
     */
    fun transfer(uuid: UUID, fromGroup: String, toGroup: String, amount: Double): Boolean {
        if (!enabled || !separateByGroup) {
            Logging.debug { "Transfer not available: enabled=$enabled, separateByGroup=$separateByGroup" }
            return false
        }

        if (amount <= 0) {
            return false
        }

        if (fromGroup == toGroup || (!hasOwnBalance(fromGroup) && !hasOwnBalance(toGroup))) {
            return true // No-op: the same balance
        }

        // Fails while the source balance is not in memory (it is being read); the destination
        // balance need not be: the amount is added once it has been read.
        if (withdraw(uuid, fromGroup, amount) != WithdrawResult.SUCCESS) {
            return false
        }
        deposit(uuid, toGroup, amount)

        Logging.debug { "Transferred $amount from $fromGroup to $toGroup for $uuid" }
        return true
    }

    /**
     * Checks if a player has at least the specified amount in a group.
     *
     * @param player The player
     * @param amount The amount to check
     * @param group The group name (or null for current group)
     * @return True if the player has sufficient funds
     */
    fun has(player: Player, amount: Double, group: String? = null): Boolean {
        val targetGroup = group ?: currentGroupOf(player)
        return getBalance(player, targetGroup) >= amount
    }

    /**
     * Checks if a group has separate economy enabled.
     *
     * @param groupName The group name
     * @return True if the group uses separate economy
     */
    fun hasGroupEconomy(groupName: String): Boolean {
        if (!enabled || !separateByGroup) return false

        if (groupService.getGroup(groupName) == null) return false
        return hasOwnBalance(groupName)
    }

    /**
     * Whether [group] keeps a balance of its own: `economy.separate-by-group` is on and the group
     * does not set `separate-economy: false`. A group without one uses the server's economy plugin
     * balance (the provider Ashlar Inventories wraps), shared with every other such group, as all groups
     * do when `separate-by-group` is off. A name that is not a group keeps its own balance.
     */
    private fun hasOwnBalance(group: String): Boolean {
        if (!separateByGroup) return false
        val known = groupService.getGroup(group) ?: return true
        return groupService.effectiveSettings(known).separateEconomy
    }

    /**
     * Saves all pending balance changes.
     */
    suspend fun savePendingChanges() = saveMutex.withLock { writePendingChanges() }

    private suspend fun writePendingChanges() {
        // Deposits waiting for a balance that is not in memory: read it now, which adds them.
        pendingCredits.keys.toList().forEach { key ->
            val parts = key.split(":")
            val uuid = runCatching { UUID.fromString(parts[0]) }.getOrNull() ?: return@forEach
            getBalanceAsync(uuid, parts.getOrElse(1) { return@forEach })
        }
        if (pendingCredits.isNotEmpty()) {
            Logging.warning("Deposits to ${pendingCredits.size} balance(s) wait for a record that could not be read; they are kept in memory")
        }
        if (pendingChanges.isEmpty()) return

        // A change stays pending (and in memory) until it is written, so neither a read nor another
        // server's update notice replaces it with the stored balance meanwhile.
        val changes = pendingChanges.toMap()

        // Group changes by player UUID
        val playerChanges = mutableMapOf<UUID, MutableMap<String, Double>>()
        changes.forEach { (key, balance) ->
            val parts = key.split(":")
            if (parts.size == 2) {
                try {
                    val uuid = UUID.fromString(parts[0])
                    val group = parts[1]
                    playerChanges.getOrPut(uuid) { mutableMapOf() }[group] = balance
                } catch (e: Exception) {
                    Logging.debug { "Invalid cache key: $key" }
                }
            }
        }

        // Save each player's balances
        playerChanges.forEach { (uuid, balances) ->
            val unsaved = try {
                savePlayerBalances(uuid, balances)
            } catch (e: Exception) {
                Logging.error("Failed to save balances for $uuid", e)
                balances
            }
            // Written: no longer pending, unless it changed meanwhile (then the next write takes it).
            // What could not be written stays pending for the next save.
            balances.filterKeys { it !in unsaved }.forEach { (group, balance) ->
                val key = getCacheKey(uuid, group)
                synchronized(balanceLock) {
                    if (pendingChanges.remove(key, balance)) balanceCache[key] = balance
                }
            }
        }

        Logging.debug { "Saved balance changes for ${playerChanges.size} players" }
    }

    /**
     * Saves balance changes for a single player. A group whose stored record cannot be read is not
     * written (a new record would replace it); those balances are returned to stay pending.
     */
    private suspend fun savePlayerBalances(uuid: UUID, balances: Map<String, Double>): Map<String, Double> {
        val unsaved = mutableMapOf<String, Double>()
        balances.forEach { (group, balance) ->
            // Load existing player data or create new
            var playerData = try {
                storageService.loadPlayerDataForUpdate(uuid, group, null)
            } catch (e: UnreadableRecordException) {
                Logging.severe("Did not save the '$group' balance of $uuid: ${e.message}")
                unsaved[group] = balance
                return@forEach
            }
            if (playerData == null) {
                val offlinePlayer = Bukkit.getOfflinePlayer(uuid)
                playerData = sh.pcx.ashlar.inventories.internal.model.PlayerData(
                    uuid = uuid,
                    playerName = offlinePlayer.name ?: uuid.toString(),
                    group = group,
                    gameMode = org.bukkit.GameMode.SURVIVAL
                )
            }

            // Update the balance
            playerData.balances[group] = balance
            playerData.dirty = true
            // Only the balance is new; the items are as old as they were.
            playerData.keepsItemsOf = playerData.itemsVersion

            // Written now, past the cache's write-behind: the change stays pending until it is in
            // storage, and the other servers of a network hear of it when it is (they read it again
            // before their next inventory save of the player).
            if (!storageService.savePlayerDataImmediate(playerData)) unsaved[group] = balance
        }
        return unsaved
    }

    /**
     * Another server wrote [uuid]'s record of [group] (null: any group), through network sync: the
     * balance there may be newer than the one in memory here. It is read again (in the background
     * for a balance that was in memory, so Vault answers it soon) and, until then, not written into
     * this server's inventory saves ([balanceForRecord], [balanceForSave]). A change made here and not
     * written yet is kept: it is written over the other server's.
     */
    fun onRemoteUpdate(uuid: UUID, group: String?) {
        if (!enabled) return
        val prefix = "$uuid:"
        val keys = (balanceCache.keys + lastKnown.keys)
            .filter { if (group == null) it.startsWith(prefix) else it == getCacheKey(uuid, group) }
            .toSet()
        val reread = mutableListOf<String>()
        synchronized(balanceLock) {
            keys.filterNot { pendingChanges.containsKey(it) }.forEach { key ->
                invalidations.merge(key, 1L, Long::plus)
                stale.add(key)
                if (balanceCache.remove(key) != null) reread += key
            }
        }
        reread.forEach { key -> loadInBackground(uuid, key.substringAfter(':')) }
    }

    /**
     * Every balance in memory may be older than storage (network sync missed update notices while
     * Redis was away): read each again before it is answered or saved, as [onRemoteUpdate] does.
     */
    fun onRemoteUpdateAll() {
        if (!enabled) return
        (balanceCache.keys + lastKnown.keys).mapNotNull { key ->
            runCatching { UUID.fromString(key.substringBefore(':')) }.getOrNull()
        }.toSet().forEach { onRemoteUpdate(it, null) }
    }

    /**
     * Invalidates the cache for a player.
     */
    fun invalidateCache(uuid: UUID) {
        val prefix = "$uuid:"
        balanceCache.keys.filter { it.startsWith(prefix) }.forEach {
            balanceCache.remove(it)
        }
    }

    /**
     * Clears all caches.
     */
    fun clearCache() {
        balanceCache.clear()
    }

    /**
     * Shuts down the economy service.
     */
    suspend fun shutdown() {
        savePendingChanges()
        if (pendingCredits.isNotEmpty()) {
            Logging.severe("Shutting down with deposits not applied (their balance record could not be read): $pendingCredits")
        }
        clearCache()
        Logging.debug { "EconomyService shut down" }
    }

    private fun getCacheKey(uuid: UUID, group: String): String {
        return "$uuid:$group"
    }

    /**
     * Writes the changed balances to storage shortly ([saveSoon]), once for every change made
     * meanwhile. Before 1.3.1 nothing wrote them: a balance set for a player lived in memory only and
     * was gone after a restart. [shutdown] writes what is still waiting.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun scheduleSave(uuid: UUID, group: String) {
        if (!saveScheduled.compareAndSet(false, true)) return
        try {
            saveSoon {
                saveScheduled.set(false)
                try {
                    savePendingChanges()
                } catch (e: Exception) {
                    Logging.error("Failed to save balance changes", e)
                }
            }
        } catch (e: Exception) {
            saveScheduled.set(false)
            Logging.debug { "Could not schedule writing the balance changes: ${e.message}" }
        }
    }

    /**
     * The balance to write into [uuid]'s record of [group] when their inventory is saved: the one in
     * memory (set, changed or read since they joined), or null when it is not known here (the record's
     * own balance is kept then). Null for a group without a balance of its own.
     */
    fun balanceForRecord(uuid: UUID, group: String): Double? {
        if (!enabled || !hasOwnBalance(group)) return null
        val key = getCacheKey(uuid, group)
        return cachedBalance(uuid, group) ?: lastKnown[key]?.takeUnless { key in stale }
    }

    /**
     * The balance to write into [uuid]'s record of [group] as an inventory save writes it: like
     * [balanceForRecord], but a balance another server changed since it was read here (network
     * sync) is read from storage first, so the save never writes an older balance over a newer
     * one. Null when it is not known (the record keeps the balance it was loaded with).
     */
    suspend fun balanceForSave(uuid: UUID, group: String): Double? {
        if (!enabled || !hasOwnBalance(group)) return null
        if (getCacheKey(uuid, group) in stale && cachedBalance(uuid, group) == null) {
            return try {
                loadBalanceFromStorage(uuid, group)
            } catch (e: Exception) {
                Logging.warning("Could not read the '$group' balance of $uuid before saving; the save keeps the one it holds: ${e.message}")
                null
            }
        }
        return balanceForRecord(uuid, group)
    }

    /**
     * Gets the name of the wrapped economy provider, if any.
     */
    fun getWrappedEconomyName(): String? {
        return vaultBridge?.getProviderName()
    }
}
