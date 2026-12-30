package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.mortar.bukkit.teleport.TeleportResult
import sh.pcx.mortar.model.lang.Message
import sh.pcx.ashlar.inventories.internal.util.modernMaterials
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.GroupChangeEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLoadEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySaveEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import sh.pcx.ashlar.inventories.internal.model.ExtraPlayerState
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.RestrictionAction
import sh.pcx.ashlar.inventories.internal.model.RestrictionConfig
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.storage.StaleRecordException
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.LooseItems
import sh.pcx.ashlar.inventories.internal.util.ThreadReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bukkit.GameMode
import org.bukkit.Location
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.util.LocationCodec
import sh.pcx.ashlar.inventories.internal.util.SafeLocation
import sh.pcx.ashlar.inventories.internal.model.legacy.model.LocationRestoreMode
import kotlinx.coroutines.future.await
import sh.pcx.ashlar.inventories.internal.compat.ApiShapeCompat
import org.bukkit.entity.Player
import java.util.Collections
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Core service for inventory operations.
 */
class InventoryService(
    private val plugin: PluginContext,
    private val scope: CoroutineScope,
    private val storageService: StorageService,
    private val groupService: GroupService,
    private val messageService: MessageService
) {
    // Track current group for online players
    private val playerGroups = ConcurrentHashMap<UUID, String>()

    // The gamemode of the slot whose inventory each online player holds. For a gamemode-separated
    // group this, not the player's current gamemode, says which slot a save belongs to: the
    // gamemode can change (another plugin, a command) while a switch is in flight, and an
    // inventory saved under the new gamemode would then overwrite that slot with the old one's.
    private val heldGameModes = ConcurrentHashMap<UUID, GameMode>()

    // The extra state (PlayerData.extra) of the record each online player holds. A save starts from
    // it, so what the player cannot supply right now (a location in a world they have left, keys
    // this version does not know) is written back instead of being dropped.
    private val heldExtra = ConcurrentHashMap<UUID, Map<String, Any>>()

    // The economy balances of the record each player holds (PlayerData.balances), written back with
    // it: a save is a new record, and without these it would drop the balance stored in it.
    private val heldBalances = ConcurrentHashMap<UUID, Map<String, Double>>()

    // Where each player last left a world by teleport or portal (WorldChangeListener): by the time
    // the world change is handled they are in the new world, and this is where they were in the
    // group they left. Taken by the switch that follows.
    private val departures = ConcurrentHashMap<UUID, Location>()

    // Players about to be moved to an exact place in another world (a home): see expectExactArrival.
    private class ExactArrival(val world: String, val until: Long)
    private val exactArrivals = ConcurrentHashMap<UUID, ExactArrival>()

    /**
     * Another plugin is about to move [uuid] to an exact place in [world]: the switch that follows
     * applies no last location. Forgotten after a few seconds, when the move did not happen.
     */
    fun expectExactArrival(uuid: UUID, world: String) {
        exactArrivals[uuid] = ExactArrival(world, System.nanoTime() + EXACT_ARRIVAL_NANOS)
    }

    // The group each online player held before the current one, for /ashinv return.
    private val previousGroups = ConcurrentHashMap<UUID, String>()

    // Track active snapshots for online players
    private val activeSnapshots = ConcurrentHashMap<UUID, PlayerInventorySnapshot>()

    // Runtime bypasses (in addition to permission-based)
    private val bypasses = ConcurrentHashMap<UUID, MutableSet<String?>>()

    // Players whose inventory was not loaded on join: it could not be read, or (network sync)
    // another server still holds their lock. What they carry is not known to be their stored
    // inventory, so nothing is saved for them (that would write over the stored record) and they
    // are not switched, until they rejoin.
    private val notLoadedOnJoin = ConcurrentHashMap<UUID, NotLoaded>()

    private sealed interface NotLoaded {
        /** Their inventory for [group] could not be read. */
        data class Unreadable(val group: String) : NotLoaded

        /** Another server holds their network lock; they are being disconnected. */
        data object LockedElsewhere : NotLoaded

        /**
         * They joined while storage could not be reached (see [arrivals]); unlike the others, they
         * are brought up to date as soon as storage is back, without rejoining.
         */
        data class AwaitingStorage(val group: String) : NotLoaded
    }

    /**
     * What players who joined while storage could not be reached arrived with; see
     * [OutageArrivals]. Kept in the plugin folder until each of them was checked.
     */
    internal val arrivals = OutageArrivals(
        runCatching { File(plugin.plugin.dataFolder, OutageArrivals.FILE_NAME) }.getOrNull()
    ).also { it.load() }

    /** Writes [arrivals] to disk off the server thread. */
    private fun persistArrivals() {
        scope.launch(Dispatchers.IO) { arrivals.persist() }
    }

    // Players whose network lock (sync enabled) this server took on join and still holds.
    private val heldSyncLocks: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    // Locks kept after a quit because the player's last save had not reached storage yet: a retry
    // writes it and then releases the lock. A rejoin here cancels it (the lock is theirs again).
    private val pendingLockReleases = ConcurrentHashMap<UUID, Job>()

    // Set when the plugin's disable starts (see finishForShutdown): a lock that cannot be released
    // then is not left to a retry that the disable would cancel; the disable releases it itself.
    @Volatile
    private var stopping = false

    /**
     * Runs each player's join load, switches and quit save one at a time, in the order they were
     * started. Public entry points take it; the *Locked functions assume it is held.
     */
    val switchGuard = PlayerSwitchGuard()

    // Players whose quit event has been handled, by their Player object: a new one after a rejoin.
    private val leaving = ConcurrentHashMap<UUID, Player>()

    /** [player]'s quit has read their inventory: whatever the server still drops of theirs is not in it. */
    fun markLeaving(player: Player) {
        leaving[player.uniqueId] = player
    }

    /** Whether [player] is on their way out (see [markLeaving]), not somebody who has come back since. */
    fun isLeaving(player: Player): Boolean = leaving[player.uniqueId] === player

    /** The latest join of a player that has not had its turn yet. */
    private class PendingJoin(val player: Player)

    // Until it has, everything known here about whose inventory they hold (playerGroups, the network
    // lock) belongs to their last visit, whose quit may still be waiting for storage.
    private val pendingJoins = ConcurrentHashMap<UUID, PendingJoin>()

    init {
        // A save for a player another server may be serving must not replace what that server wrote.
        storageService.holdsPlayer = { uuid ->
            plugin.serviceManager.syncService?.isEnabled != true || heldSyncLocks.contains(uuid)
        }
    }

    /** True while a join load, switch or quit save for [uuid] is running or waiting. */
    fun isSwitching(uuid: UUID): Boolean = switchGuard.isBusy(uuid)

    private val config get() = plugin.configManager.mainConfig

    private companion object {
        const val LOCK_RELEASE_RETRY_MILLIS = 5_000L

        /** How long after a hand-off's yes the player may still arrive. */
        const val EXACT_ARRIVAL_NANOS = 15_000_000_000L

        /** Switches that follow from where the player is, not from somebody asking for one. */
        private val OWN_MOVEMENT = setOf(
            InventorySwitchEvent.SwitchReason.WORLD_CHANGE, InventorySwitchEvent.SwitchReason.REGION,
            InventorySwitchEvent.SwitchReason.CONDITION
        )
        private const val OFFLINE_LOCK_WAIT_MILLIS = 500L

        /** How often the disable checks whether the players' operations in flight have finished. */
        const val SHUTDOWN_POLL_MILLIS = 20L

        /** How far (blocks, across) from a world's spawn an arrival still counts as "at spawn". */
        const val SPAWN_RADIUS = 3.0

        /** Players with it keep their gamemode when they enter a group that enforces one. */
        const val GAMEMODE_BYPASS_PERMISSION = "ashlar.inventories.gamemode.bypass"

        /** Told why inventories are held while storage cannot be reached. */
        const val ADMIN_PERMISSION = "ashlar.inventories.admin"
    }

    // Every public entry point runs on the player's thread (their region on Folia, the main thread
    // elsewhere): it reads and changes the player between suspensions. Called from the player's own
    // event on their dispatcher, this does not dispatch, so the switch guard is taken within the
    // event. After the player has left it continues on the global thread (see EntityDispatcher).
    private suspend fun <T> onPlayer(player: Player, block: suspend () -> T): T =
        withContext(plugin.dispatcherFor(player)) { block() }

    /**
     * Handles player join - loads their inventory for the current world.
     */
    suspend fun handlePlayerJoin(player: Player) {
        val join = PendingJoin(player)
        pendingJoins[player.uniqueId] = join
        onPlayer(player) {
            switchGuard.withLock(player.uniqueId) {
                // Gone again before their turn (a rejoin has a turn of its own): nothing was loaded for them.
                if (pendingJoins.remove(player.uniqueId, join)) joinLocked(player)
            }
        }
    }

    private suspend fun joinLocked(player: Player) {
        if (!player.isOnline) return
        if (hasBypass(player)) {
            Logging.debug { "Player ${player.name} has bypass, skipping inventory load" }
            onPlayerThread(player) { HeldMark.clear(it) }
            return
        }

        notLoadedOnJoin.remove(player.uniqueId)

        // Acquire distributed lock if sync is enabled
        val syncService = plugin.serviceManager.syncService
        if (syncService != null && syncService.isEnabled) {
            pendingLockReleases.remove(player.uniqueId)?.cancel()
            if (heldSyncLocks.contains(player.uniqueId)) {
                // Still held from their last visit (its save was being retried): it is ours.
            } else {
                val lockTimeout = lockWaitMillis(plugin.configManager.mainConfig.sync.transferLock.timeoutSeconds)
                if (!syncService.acquireLock(player.uniqueId, lockTimeout)) {
                    refuseLockedElsewhere(player, lockTimeout)
                    return
                }
                heldSyncLocks += player.uniqueId
            }
            // The lock is ours, so the previous server has written everything; any load older
            // than what it says it wrote is a stale read (StorageService retries those).
            expectHandoff(player.uniqueId, syncService)
        }

        // Conditional groups (permission, schedule, placeholder) take precedence over world groups.
        val group = groupService.getGroupForPlayer(player)

        // Whose inventory they carry, and how new it is, from their own player file.
        val held = onPlayerThread(player) { p -> Optional(HeldMark.read(p)) }?.value

        // Storage cannot be reached: nothing is loaded over what they carry (protected mode).
        if (!storageService.isAvailable) {
            holdForStorage(player, group)
            return
        }

        // The group whose inventory they carry, when it is not necessarily [group]'s: they joined
        // during an earlier outage, or left during one holding another group (see OutageArrivals).
        var carriedFrom: String? = null

        // The server was killed while they played: what they carry can be newer than their record.
        if (held != null) {
            when (resumeHeld(player, held, group)) {
                ArrivalOutcome.KEPT, ArrivalOutcome.STOPPED -> return
                ArrivalOutcome.LOAD_STORED -> carriedFrom = held.group
                ArrivalOutcome.UNKNOWN -> Unit
            }
        }

        // They joined during an earlier outage: what they carry may be newer than their record.
        arrivals[player.uniqueId]?.let { arrival ->
            when (resumeArrival(player, arrival)) {
                ArrivalOutcome.KEPT, ArrivalOutcome.STOPPED -> return
                ArrivalOutcome.LOAD_STORED -> carriedFrom = arrival.group
                ArrivalOutcome.UNKNOWN -> Unit
            }
        }
        // They left during an outage: what they carry was saved as that group's inventory.
        arrivals.departure(player.uniqueId)?.let { departure ->
            if (carriedFrom == null) carriedFrom = departure.group
            if (arrivals.removeDeparture(player.uniqueId)) persistArrivals()
        }

        // Load inventory
        val outcome = load(player, group.toApiModel(), InventoryLoadEvent.LoadReason.JOIN, carriedFrom)
        if (outcome == LoadOutcome.UNAVAILABLE) {
            holdForStorage(player, group)
            return
        }
        if (outcome == LoadOutcome.FAILED) {
            // Leave the player as they are and save nothing: see notLoadedOnJoin.
            notLoadedOnJoin[player.uniqueId] = NotLoaded.Unreadable(group.name)
            return
        }
        if (outcome == LoadOutcome.GONE) return
        if (outcome == LoadOutcome.STALE) {
            refuseStale(player)
            return
        }
        playerGroups[player.uniqueId] = group.name

        // Templates and enforced items go on top of the loaded inventory, which load() has
        // finished applying by now (an apply still queued would clear them again).
        handleTemplateOnGroupEntry(player, group)

        // Apply shared slot enforced items
        onPlayerThread(player) { p -> plugin.serviceManager.sharedSlotService.applyEnforcedItems(p) }
    }

    /**
     * Protected mode: [player] joined (or their load found storage gone) while storage cannot be
     * reached. They keep what they carry, nothing is saved for them, and what they arrived with
     * is remembered so it can be checked against their record once storage is back: the record of
     * [group], or of the group whose inventory they took away when they left during an outage
     * (wherever they arrive now, that is the inventory they carry).
     */
    private suspend fun holdForStorage(player: Player, group: Group) {
        // An outage departure is recorded as they leave; the mark in their player file says it after a
        // crash, which recorded nothing.
        val departure = arrivals.departure(player.uniqueId) ?: onPlayerThread(player) { p -> Optional(HeldMark.read(p)) }?.value
            ?.takeIf { it.open && groupService.getGroup(it.group) != null }
            ?.let { OutageArrivals.Departure(it.group, storageService.storageGameMode(it.group, it.gameMode), System.currentTimeMillis()) }
        val arrival = onPlayerThread(player) { p ->
            val carried = PlayerData.fromPlayer(p, departure?.group ?: group.name)
            plugin.serviceManager.sharedSlotService.excludeSharedSlotsFromData(carried)
            OutageArrivals.Arrival(
                group = departure?.group ?: group.name,
                gameMode = if (departure != null) departure.gameMode else storageService.storageGameMode(group.name, p.gameMode),
                fingerprint = OutageArrivals.fingerprint(carried),
                since = System.currentTimeMillis()
            )
        } ?: return
        val recorded = arrivals.recordIfAbsent(player.uniqueId, arrival)
        if (arrivals.removeDeparture(player.uniqueId) || recorded) persistArrivals()
        val heldGroup = arrivals[player.uniqueId]?.group ?: group.name
        notLoadedOnJoin[player.uniqueId] = NotLoaded.AwaitingStorage(heldGroup)
        Logging.warning(
            "${player.name} joined while storage cannot be reached: they keep what they carry, and nothing is " +
                "loaded or saved for them until storage is back"
        )
        messageService.send(player, "storage-unavailable-join")
        if (player.hasPermission(ADMIN_PERMISSION)) {
            messageService.send(player, "storage-unavailable-admin", "reason" to storageReason())
        }
    }

    /** Why storage cannot be used, for messages. */
    private fun storageReason(): String =
        storageService.connectionStatus().lastError ?: "no connection"

    /** What [resumeArrival] and [resumeHeld] did. */
    private enum class ArrivalOutcome {
        /** What the player carries was kept as their inventory, and they were brought up to date. */
        KEPT,

        /** Their record changed meanwhile (or there is none): load it as on any join. */
        LOAD_STORED,

        /** Nothing more to do now: storage is gone again, the record is unreadable or they left. */
        STOPPED,

        /** Nothing is known about what they carry: load as on any join. */
        UNKNOWN
    }

    /**
     * [player] joins with the mark [held] in their player file: decides between what they carry and
     * their stored record of that group (see [HeldMark]). What is newer is their inventory; what
     * they carry is then saved, and they are switched to [target], the group they should be in.
     */
    private suspend fun resumeHeld(player: Player, held: HeldMark, target: Group): ArrivalOutcome {
        val uuid = player.uniqueId
        val runCrashed = storageService.runs.hasCrashed(held.run)
        // A clean quit, and they come back to the same group: a join as ever.
        if (!held.needsRecord(runCrashed) && held.group == target.name) return ArrivalOutcome.UNKNOWN

        val result = storageService.loadPlayerDataResult(uuid, held.group, held.gameMode)
        if (result is LoadResult.Failed) {
            if (result.error is StorageUnavailableException) {
                holdForStorage(player, groupService.getGroup(held.group) ?: target)
                return ArrivalOutcome.STOPPED
            }
            if (!held.needsRecord(runCrashed)) return ArrivalOutcome.UNKNOWN
            // Which of the two is newer cannot be told: neither is touched.
            reportLoadFailure(player, held.group, result)
            notLoadedOnJoin[uuid] = NotLoaded.Unreadable(held.group)
            return ArrivalOutcome.STOPPED
        }
        val stored = result.dataOrNull
        if (held.decide(stored?.itemsVersion, runCrashed) == HeldMark.Carried.REPLACE) {
            // Their items are in that group's record, so another group must not get them as well.
            return if (stored != null) ArrivalOutcome.LOAD_STORED else ArrivalOutcome.UNKNOWN
        }
        if (arrivals.remove(uuid)) persistArrivals()

        if (groupService.getGroup(held.group) == null) return keepForRemovedGroup(player, held, stored)

        val carried = onPlayerThread(player) { p ->
            playerGroups[uuid] = held.group
            heldGameModes[uuid] = held.gameMode
            heldExtra[uuid] = stored?.extra?.toMap().orEmpty()
            heldBalances[uuid] = stored?.balances?.toMap().orEmpty()
            activeSnapshots[uuid] = PlayerInventorySnapshot.fromPlayer(p, held.group)
            PlayerData.fromPlayer(p, held.group)
        } ?: return ArrivalOutcome.STOPPED
        notLoadedOnJoin.remove(uuid)
        if (stored != null) keepReplacedRecord(player, stored, carried)
        saveLocked(player, held.group)
        Logging.info(
            "${player.name} keeps what they carry as their '${held.group}' inventory: the server did not stop " +
                "cleanly, and " + (if (stored == null) "nothing was stored for them" else "their stored inventory is older")
        )
        bringUpToDate(player)
        onPlayerThread(player) { p ->
            if (playerGroups[uuid] == target.name) {
                applyEnforcedGameMode(p, enforcedGameMode(p, groupService.effectiveSettings(target)))
            }
            plugin.serviceManager.sharedSlotService.applyEnforcedItems(p)
        }
        return ArrivalOutcome.KEPT
    }

    /**
     * What [player] carries is newer than the stored inventory of a group that is no longer in
     * groups.yml: it is stored there, so nothing is lost, and they are loaded for the group they are in.
     */
    private suspend fun keepForRemovedGroup(player: Player, held: HeldMark, stored: PlayerData?): ArrivalOutcome {
        val carried = onPlayerThread(player) { p ->
            PlayerData.fromPlayer(p, held.group).also { data ->
                data.gameMode = held.gameMode
                data.combined = stored?.combined ?: false
                stored?.let {
                    data.extra.putAll(it.extra)
                    data.balances.putAll(it.balances)
                }
            }
        } ?: return ArrivalOutcome.STOPPED
        if (!storageService.savePlayerData(carried) || storageService.isLeftUnwritten(carried)) {
            Logging.severe("Could not store what ${player.name} carries for the removed group '${held.group}'; leaving them as they are")
            notLoadedOnJoin[player.uniqueId] = NotLoaded.Unreadable(held.group)
            return ArrivalOutcome.STOPPED
        }
        Logging.warning(
            "${player.name} carried the inventory of '${held.group}', which is no longer in groups.yml: it was stored " +
                "under that name"
        )
        return ArrivalOutcome.LOAD_STORED
    }

    /** The record [stored] is about to be replaced by what the player [carried]: kept as a version. */
    private suspend fun keepReplacedRecord(player: Player, stored: PlayerData, carried: PlayerData) {
        if (OutageArrivals.fingerprint(stored) == OutageArrivals.fingerprint(carried)) return
        try {
            plugin.serviceManager.versioningService.createVersionFromData(
                stored, VersionTrigger.MANUAL, mapOf("reason" to "replaced_after_crash")
            )
        } catch (e: Exception) {
            Logging.warning("Could not keep ${player.name}'s older '${stored.group}' record as a version: ${e.message}")
        }
    }

    /**
     * Puts the mark for the save [data] of [player]'s held inventory in their player file: what they
     * carry from here on includes it. Not for a player who has left; their quit closed the mark.
     */
    private suspend fun markHeld(player: Player, data: PlayerData) {
        onPlayerThread(player) { p ->
            if (playerGroups[p.uniqueId] == data.group) markHeldNow(p, data.group, data.gameMode, data.version)
        }
    }

    /** On the player's thread. */
    private fun markHeldNow(p: Player, group: String, gameMode: GameMode, version: Long, open: Boolean = true) {
        HeldMark.write(p, HeldMark(open, storageService.runs.id, group, gameMode, version))
    }

    /**
     * Writes [player]'s own file now. After a switch the file still holds the group they left until
     * the server gets to saving it, minutes later; killed before that, everything they did in the
     * new group would be undone while its chests and drops were not.
     */
    private suspend fun writePlayerFile(player: Player) {
        try {
            onPlayerThread(player) { p -> p.saveData() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.warning("Could not write ${player.name}'s player file after their switch: ${e.message}")
        }
    }

    /**
     * [player] joined during an outage (now or earlier) carrying an inventory with [arrival]'s
     * fingerprint, and storage is back. If their record of that group is still what they arrived
     * with (or they have none and the group does not clear on join), what they carry is that
     * inventory with what they did since: it is kept, saved, and they are switched to where they
     * are now. Otherwise their record wins, as on a normal join.
     */
    private suspend fun resumeArrival(player: Player, arrival: OutageArrivals.Arrival): ArrivalOutcome {
        val uuid = player.uniqueId
        val result = storageService.loadPlayerDataResult(uuid, arrival.group, arrival.gameMode)
        if (result is LoadResult.Failed) {
            if (result.error is StorageUnavailableException) {
                holdForStorage(player, groupService.getGroup(arrival.group) ?: groupService.getGroupForPlayer(player))
                return ArrivalOutcome.STOPPED
            }
            reportLoadFailure(player, arrival.group, result)
            notLoadedOnJoin[uuid] = NotLoaded.Unreadable(arrival.group)
            return ArrivalOutcome.STOPPED
        }
        val stored = result.dataOrNull
        val group = groupService.getGroup(arrival.group)
        // No record: a normal join would have left them as they were (unless the group clears
        // on join), so what they carry is kept as that group's inventory.
        val unchanged = group != null && if (stored == null) {
            !groupService.effectiveSettings(group).clearOnJoin
        } else {
            OutageArrivals.fingerprint(stored) == arrival.fingerprint
        }
        if (!unchanged) {
            if (arrivals.remove(uuid)) persistArrivals()
            if (stored != null) {
                Logging.warning(
                    "${player.name}'s stored '${arrival.group}' inventory changed while storage could not be reached " +
                        "(another server or an admin saved it): it is loaded, and what they carried since joining " +
                        "during the outage is replaced"
                )
            }
            return ArrivalOutcome.LOAD_STORED
        }

        // Unchanged: what they carry is their inventory of that group.
        onPlayerThread(player) { p ->
            playerGroups[uuid] = arrival.group
            heldGameModes[uuid] = arrival.gameMode ?: p.gameMode
            heldExtra[uuid] = stored?.extra?.toMap().orEmpty()
            heldBalances[uuid] = stored?.balances?.toMap().orEmpty()
            activeSnapshots[uuid] = PlayerInventorySnapshot.fromPlayer(p, arrival.group)
            markHeldNow(p, arrival.group, arrival.gameMode ?: p.gameMode, stored?.version ?: 0L)
        } ?: return ArrivalOutcome.STOPPED
        notLoadedOnJoin.remove(uuid)
        if (arrivals.remove(uuid)) persistArrivals()
        saveLocked(player, arrival.group)
        Logging.info(
            "${player.name} kept what they carried since joining during the storage outage as their " +
                "'${arrival.group}' inventory (" + (if (stored == null) "they had none stored" else "their stored one had not changed") + ")"
        )
        bringUpToDate(player)
        onPlayerThread(player) { p -> plugin.serviceManager.sharedSlotService.applyEnforcedItems(p) }
        return ArrivalOutcome.KEPT
    }

    /**
     * Switches a loaded [player] to the group and gamemode slot they should be in now, after
     * storage was unavailable while they changed world or gamemode. True when a switch happened.
     */
    private suspend fun bringUpToDate(player: Player): Boolean {
        if (!player.isOnline || hasBypass(player)) return false
        val uuid = player.uniqueId
        val current = playerGroups[uuid] ?: return false
        val target = groupService.getGroupForPlayer(player)
        if (target.name != current) {
            val from = groupService.getGroup(current) ?: groupService.getGroupForWorld(player.world.name)
            Logging.debug { "Switching ${player.name} after the storage outage: $current -> ${target.name}" }
            return switchLocked(player, from.toApiModel(), target.toApiModel(), InventorySwitchEvent.SwitchReason.PLUGIN)
        }
        val held = heldGameModes[uuid]
        if (held != null && held != player.gameMode && storageService.isGameModeSeparated(current) == true) {
            gameModeChangeLocked(player, held, player.gameMode)
            return heldGameModes[uuid] == player.gameMode
        }
        return false
    }

    /**
     * Storage is back: brings every online player to the state they should be in, once each.
     * Players who joined meanwhile are loaded (or keep what they carry, see [resumeArrival]);
     * players whose world or gamemode change was held are switched now. Each runs on the player's
     * own thread under their switch guard, so it never overlaps a join, switch or quit of theirs.
     */
    fun reconcileAfterOutage() {
        val players = plugin.plugin.server.onlinePlayers.toList()
        if (players.isEmpty()) return
        Logging.info("Storage is back: bringing ${players.size} online player(s) up to date")
        players.forEach { player ->
            scope.launch {
                try {
                    onPlayer(player) { switchGuard.withLock(player.uniqueId) { reconcileLocked(player) } }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logging.error("Could not bring ${player.name} up to date after the storage outage", e)
                }
            }
        }
    }

    private suspend fun reconcileLocked(player: Player) {
        if (!player.isOnline || !storageService.isAvailable) return
        when (notLoadedOnJoin[player.uniqueId]) {
            is NotLoaded.AwaitingStorage -> {
                notLoadedOnJoin.remove(player.uniqueId)
                joinLocked(player)
                if (playerGroups.containsKey(player.uniqueId)) messageService.send(player, "storage-restored")
            }
            null -> if (bringUpToDate(player)) messageService.send(player, "storage-restored")
            // Unreadable or locked elsewhere: not an outage matter; they rejoin as before.
            else -> Unit
        }
    }

    /** True (after telling the player) while storage cannot be used, so a switch is held. */
    private fun holdSwitch(player: Player, notify: Boolean = true): Boolean {
        if (storageService.isAvailable) return false
        if (notify) messageService.send(player, "storage-unavailable-switch")
        return true
    }

    /**
     * Handles player quit - saves their inventory.
     *
     * @param capturedData an inventory snapshot captured synchronously at quit time via
     *   [capturePlayerData]. Strongly preferred: it guarantees the saved inventory reflects the
     *   player's state at the moment they quit, rather than a possibly-empty read on a later tick.
     */
    suspend fun handlePlayerQuit(player: Player, capturedData: PlayerData? = null) {
        pendingJoins.computeIfPresent(player.uniqueId) { _, join -> join.takeIf { it.player !== player } }
        onPlayer(player) { switchGuard.withLock(player.uniqueId) { quitLocked(player, capturedData) } }
    }

    private suspend fun quitLocked(player: Player, capturedData: PlayerData?) {
        try {
            if (hasBypass(player)) {
                Logging.debug { "Player ${player.name} has bypass, skipping inventory save" }
                return
            }
            notLoadedOnJoin[player.uniqueId]?.let { reason ->
                Logging.warning("Not saving ${player.name}'s inventory on quit: ${describe(reason)}")
                return
            }

            val groupName = capturedData?.group ?: playerGroups[player.uniqueId] ?: run {
                // The join load never finished: what the player carried is not known to belong to
                // any group, and saving it would replace that group's stored inventory.
                Logging.debug { "Not saving ${player.name} on quit: their join load had not completed" }
                return
            }

            // Create inventory version on disconnect if enabled
            if (config.versioning.enabled && config.versioning.triggerOn.disconnect) {
                try {
                    plugin.serviceManager.versioningService.createVersion(
                        player,
                        VersionTrigger.DISCONNECT,
                        mapOf("reason" to "player_disconnect")
                    )
                } catch (e: Exception) {
                    Logging.error("Failed to create version on disconnect for ${player.name}", e)
                }
            }

            // Clear version tracking for this player
            plugin.serviceManager.versioningService.clearPlayerTracking(player.uniqueId)

            // Leaving during an outage: remember whose inventory they take away. A held switch
            // means it is not the group of the world they leave from (see OutageArrivals).
            if (!storageService.isAvailable) {
                val mode = capturedData?.gameMode ?: heldGameModes[player.uniqueId] ?: player.gameMode
                arrivals.recordDeparture(
                    player.uniqueId,
                    OutageArrivals.Departure(groupName, storageService.storageGameMode(groupName, mode), System.currentTimeMillis())
                )
                persistArrivals()
            }

            // Save current inventory. Prefer the snapshot captured synchronously at quit time so we
            // never persist an empty/partial inventory read after the player has been removed.
            saveLocked(player, groupName, preCaptured = capturedData)
        } finally {
            // Always release the distributed lock and clean up - even if saving threw - otherwise a
            // failed save would leave the player's data locked across the network indefinitely.
            releaseNetworkLock(player.uniqueId, player.name)
            // Kept while a lock release (and its handoff record) is still being retried.
            if (!heldSyncLocks.contains(player.uniqueId)) storageService.forgetPlayer(player.uniqueId)
            plugin.serviceManager.sharedSlotService.cleanup(player.uniqueId)
            playerGroups.remove(player.uniqueId)
            heldGameModes.remove(player.uniqueId)
            heldExtra.remove(player.uniqueId)
            heldBalances.remove(player.uniqueId)
            departures.remove(player.uniqueId)
            exactArrivals.remove(player.uniqueId)
            previousGroups.remove(player.uniqueId)
            activeSnapshots.remove(player.uniqueId)
            notLoadedOnJoin.remove(player.uniqueId)
            leaving.remove(player.uniqueId, player)
            plugin.serviceManager.antiDupeService.onPlayerQuit(player)
        }
    }

    /**
     * Handles world change.
     */
    suspend fun handleWorldChange(player: Player, fromWorldName: String, toWorldName: String) =
        onPlayer(player) { switchGuard.withLock(player.uniqueId) { worldChangeLocked(player, fromWorldName, toWorldName) } }

    private suspend fun worldChangeLocked(player: Player, fromWorldName: String, toWorldName: String) {
        try {
            worldChangeSwitch(player, fromWorldName, toWorldName)
        } finally {
            // Used by the save above, if any; a later one must not take it for its own.
            departures.remove(player.uniqueId)
            exactArrivals.remove(player.uniqueId)
        }
    }

    private suspend fun worldChangeSwitch(player: Player, fromWorldName: String, toWorldName: String) {
        if (!player.isOnline) return
        if (hasBypass(player)) {
            // They take their items along: those are no group's inventory any more.
            onPlayerThread(player) { HeldMark.clear(it) }
            return
        }
        if (warnIfUnreadableOnJoin(player)) return

        // The source is the group whose inventory the player holds, which is not the previous
        // world's group when an earlier switch was refused (unreadable target, failed save).
        val fromGroup = playerGroups[player.uniqueId]?.let { groupService.getGroup(it) }
            ?: groupService.getGroupForWorld(fromWorldName)
        val toGroup = groupService.getGroupForPlayer(player, toWorldName)

        // Same group - no switch needed
        if (fromGroup.name == toGroup.name) {
            if (config.features.saveOnWorldChange) {
                saveLocked(player, fromGroup.name)
            }
            return
        }

        // Switch inventories
        switchLocked(
            player,
            fromGroup.toApiModel(),
            toGroup.toApiModel(),
            InventorySwitchEvent.SwitchReason.WORLD_CHANGE
        )
    }

    /**
     * Works out [player]'s group again while they stay in their world (a WorldGuard region border
     * was crossed, or conditions were rechecked) and switches them when it changed, through the
     * same guarded switch a world change takes. Players whose join load has not finished, or whose
     * inventory could not be loaded, are left alone. True when they were switched.
     */
    suspend fun reevaluateGroup(player: Player, reason: InventorySwitchEvent.SwitchReason): Boolean =
        onPlayer(player) { switchGuard.withLock(player.uniqueId) { reevaluateLocked(player, reason) } }

    private suspend fun reevaluateLocked(player: Player, reason: InventorySwitchEvent.SwitchReason): Boolean {
        if (!player.isOnline || hasBypass(player)) return false
        if (notLoadedOnJoin.containsKey(player.uniqueId)) return false
        // Storage is unavailable: checked again once it is back (reconcileAfterOutage).
        if (holdSwitch(player, notify = false)) return false
        val current = playerGroups[player.uniqueId] ?: return false
        val target = groupService.getGroupForPlayer(player)
        if (target.name == current) return false
        val from = groupService.getGroup(current) ?: groupService.getGroupForWorld(player.world.name)
        Logging.debug { "Group of ${player.name} changed in place ($reason): $current -> ${target.name}" }
        return switchLocked(player, from.toApiModel(), target.toApiModel(), reason)
    }

    /**
     * Handles gamemode change.
     */
    suspend fun handleGameModeChange(player: Player, oldGameMode: GameMode, newGameMode: GameMode) =
        onPlayer(player) { switchGuard.withLock(player.uniqueId) { gameModeChangeLocked(player, oldGameMode, newGameMode) } }

    private suspend fun gameModeChangeLocked(player: Player, oldGameMode: GameMode, newGameMode: GameMode) {
        if (!player.isOnline) return
        if (hasBypass(player)) return
        if (warnIfUnreadableOnJoin(player)) return

        val groupName = playerGroups[player.uniqueId] ?: return
        val group = groupService.getGroup(groupName) ?: return

        // Check if this group separates gamemode inventories
        if (storageService.isGameModeSeparated(groupName) != true) return

        // An earlier switch may already have loaded the slot for the new gamemode (the gamemode
        // changed while it was in flight), or our own apply set the gamemode of the loaded slot.
        val held = heldGameModes[player.uniqueId] ?: oldGameMode
        if (held == newGameMode) return

        // Storage is unavailable: they keep the inventory (and slot) they hold; the slot is switched
        // once storage is back (reconcileAfterOutage).
        if (holdSwitch(player)) {
            heldGameModes.putIfAbsent(player.uniqueId, held)
            return
        }

        LooseItems.putBack(player)
        val sharedSlots = plugin.serviceManager.sharedSlotService
        sharedSlots.preserveSharedSlots(player)
        if (config.features.saveOnGamemodeChange) {
            // Save the current inventory under the slot it was loaded from
            val data = capture(player, group)
            sharedSlots.excludeSharedSlotsFromData(data)
            withCurrentBalance(data)
            if (storageService.savePlayerData(data)) audit { it.logSave(player, groupName) }
            markHeld(player, data)
            // Not replaced before it is stored: see switchLocked.
            if (storageService.isLeftUnwritten(data)) {
                if (!holdSwitch(player)) reportSwitchSaveFailure(player, groupName, "$groupName ($newGameMode)")
                heldGameModes.putIfAbsent(player.uniqueId, held)
                return
            }
        }

        // Load inventory for new gamemode
        val result = storageService.loadPlayerDataResult(player.uniqueId, groupName, newGameMode)
        if (result is LoadResult.Failed) {
            // Keep what the player has; it was saved above under the old gamemode.
            if (result.error is StorageUnavailableException) holdSwitch(player) else reportLoadFailure(player, groupName, result)
            return
        }
        reportUnreadableItems(player, groupName, result)
        val newData = result.dataOrNull

        // Called from PlayerGameModeChangeEvent, this can get here before the server has changed
        // the gamemode; apply on the next tick then, not from inside that event.
        onPlayerThread(player, nextTick = player.gameMode != newGameMode) { p ->
            if (newData != null) {
                newData.applyToPlayer(p, groupService.effectiveSettings(group))
                activeSnapshots[p.uniqueId] = newData.toSnapshot()
            } else {
                // Clear inventory for new gamemode
                clearPlayerInventory(p, groupService.effectiveSettings(group))
            }
            sharedSlots.restoreSharedSlots(p)
            heldGameModes[p.uniqueId] = newGameMode
            heldExtra[p.uniqueId] = newData?.extra?.toMap().orEmpty()
            heldBalances[p.uniqueId] = newData?.balances?.toMap().orEmpty()
            markHeldNow(p, groupName, newGameMode, newData?.version ?: 0L)
        } ?: return
        writePlayerFile(player)
    }

    /**
     * Snapshot of what [player] holds, for saving to [group]: tagged with the gamemode of the
     * slot it was loaded from (see [heldGameModes]) when the group separates gamemodes.
     */
    private fun capture(player: Player, group: Group): PlayerData =
        PlayerData.fromPlayer(player, group.name).also { data ->
            if (playerGroups[player.uniqueId] == group.name) {
                heldExtra[player.uniqueId]?.let { data.extra.putAll(it) }
                heldBalances[player.uniqueId]?.let { data.balances.putAll(it) }
            }
            // The group's balance as the economy has it now (set or changed since the record was
            // read); a save without it wrote the record with no balance and lost it.
            balanceForRecord(player.uniqueId, group.name)?.let { data.balances[group.name] = it }
            data.loadFromPlayerExtended(player, groupService.effectiveSettings(group))
            captureRespawnPoint(player, group, data)
            captureLocation(player, group, data)
            if (storageService.isGameModeSeparated(group.name) != false) {
                heldGameModes[player.uniqueId]?.let { data.gameMode = it }
            }
        }

    /**
     * Writes to the audit log ([AuditService] decides by `audit.enabled`, `log-saves`); never lets
     * the log get in the way of the save or switch it records.
     */
    private fun audit(block: (AuditService) -> Unit) {
        try {
            plugin.serviceManager.auditService?.let(block)
        } catch (e: Exception) {
            Logging.debug { "Could not write the audit entry: ${e.message}" }
        }
    }

    private fun balanceForRecord(uuid: UUID, group: String): Double? = try {
        plugin.serviceManager.economyService.balanceForRecord(uuid, group)
    } catch (e: UninitializedPropertyAccessException) {
        null
    }

    /**
     * Puts the group's current balance into [data] just before it is written: on a network another
     * server may have changed the balance since [capture] (or since this server read it), and a save
     * must not write the older one back over it ([EconomyService.balanceForSave]).
     */
    private suspend fun withCurrentBalance(data: PlayerData) {
        val balance = try {
            plugin.serviceManager.economyService.balanceForSave(data.uuid, data.group)
        } catch (e: UninitializedPropertyAccessException) {
            null
        }
        balance?.let { data.balances[data.group] = it }
    }

    /**
     * Synchronously captures a player's current inventory for saving.
     *
     * MUST be called on the main thread (e.g. directly inside `PlayerQuitEvent`) while the player is
     * still fully valid. Persisting the returned data can then happen asynchronously without risking
     * an empty/partial save from reading the player after they have been removed. Returns null if
     * the player is bypassed or their group can't be resolved.
     */
    fun capturePlayerData(player: Player, groupName: String? = null): PlayerData? {
        if (hasBypass(player)) {
            HeldMark.clear(player)
            return null
        }
        if (notLoadedOnJoin.containsKey(player.uniqueId)) return null
        // A player whose join load has not finished holds nothing known to belong to a group. While it
        // has not begun, playerGroups may still name the group of their last visit: saved under that,
        // after that visit's quit gave up the network lock, it replaced what the next server had written.
        if (pendingJoins.containsKey(player.uniqueId)) return null
        val group = groupName ?: playerGroups[player.uniqueId] ?: return null
        val groupObj = groupService.getGroup(group) ?: return null
        return capture(player, groupObj).also { data ->
            // The server writes their file right after this event: it says which save it belongs to.
            markHeldNow(player, data.group, data.gameMode, storageService.reserveVersion(data), open = false)
        }
    }

    /**
     * Saves a player's current inventory.
     *
     * @param preCaptured an inventory snapshot already captured synchronously (see [capturePlayerData]).
     *   When provided it is used verbatim instead of reading the (possibly offline) player again -
     *   this is how quit saves avoid losing items.
     */
    suspend fun saveInventory(player: Player, groupName: String? = null, preCaptured: PlayerData? = null): Boolean =
        onPlayer(player) { switchGuard.withLock(player.uniqueId) { saveLocked(player, groupName, preCaptured) } }

    private suspend fun saveLocked(player: Player, groupName: String? = null, preCaptured: PlayerData? = null): Boolean {
        notLoadedOnJoin[player.uniqueId]?.let { reason ->
            Logging.warning("Not saving ${player.name}'s inventory: ${describe(reason)}")
            return false
        }
        val group = preCaptured?.group ?: groupName ?: playerGroups[player.uniqueId]
            ?: groupService.getGroupForPlayer(player).name

        val groupObj = groupService.getGroup(group) ?: return false
        val data = preCaptured ?: capture(player, groupObj)

        // A synchronous event, fired on the player's thread
        withContext(plugin.dispatcherFor(player)) {
            val event = InventorySaveEvent(player, groupObj.toApiModel(), data.toSnapshot())
            plugin.plugin.server.pluginManager.callEvent(event)
        }

        withCurrentBalance(data)
        val success = storageService.savePlayerData(data)
        // Even when storage refused it: it is kept and written later, under that version.
        if (preCaptured == null) markHeld(player, data)

        if (success) {
            activeSnapshots[player.uniqueId] = data.toSnapshot()
            audit { it.logSave(player, group) }
            Logging.debug { "Saved inventory for ${player.name} in group $group" }
        }

        return success
    }

    /**
     * Saves [player] and writes the save to storage now, not when write-behind gets to it: the
     * Velocity companion announced that they are about to switch servers. Their quit still saves
     * and hands over as usual. False when nothing was saved (bypass, not loaded, save failed).
     */
    suspend fun saveForHandoff(player: Player): Boolean = onPlayer(player) {
        switchGuard.withLock(player.uniqueId) {
            if (!player.isOnline || hasBypass(player) || notLoadedOnJoin.containsKey(player.uniqueId)) {
                return@withLock false
            }
            val groupName = playerGroups[player.uniqueId] ?: return@withLock false
            saveLocked(player, groupName) && storageService.flushPlayer(player.uniqueId)
        }
    }

    /**
     * Loads inventory for a player.
     */
    suspend fun loadInventory(
        player: Player,
        group: InventoryGroup,
        reason: InventoryLoadEvent.LoadReason
    ): Boolean = onPlayer(player) {
        switchGuard.withLock(player.uniqueId) { load(player, group, reason) == LoadOutcome.APPLIED }
    }

    /**
     * APPLIED; CANCELLED by an event listener; FAILED to read; UNAVAILABLE: storage cannot be
     * reached (nothing was read); STALE: storage still has an older record than the server they come
     * from says it wrote; GONE: the player left meanwhile.
     */
    private enum class LoadOutcome { APPLIED, CANCELLED, FAILED, UNAVAILABLE, STALE, GONE }

    /**
     * @param carriedFrom the group whose inventory the player carries, when it may not be [group]'s
     *   (see [joinLocked]): with no record in [group] they then start it empty, as on a switch,
     *   instead of carrying that inventory into it.
     */
    private suspend fun load(
        player: Player,
        group: InventoryGroup,
        reason: InventoryLoadEvent.LoadReason,
        carriedFrom: String? = null
    ): LoadOutcome {
        // StorageService maps the gamemode to the group's slot (combined or per gamemode), the
        // same way it does for saves. A gamemode the group enforces on entry (join only) decides
        // the slot: the player is put in that gamemode as the inventory is applied.
        val enforced = if (reason == InventoryLoadEvent.LoadReason.JOIN) enforcedGameMode(player, groupService.effectiveSettings(group)) else null
        val gameMode = enforced ?: player.gameMode
        val result = storageService.loadPlayerDataResult(player.uniqueId, group.name, gameMode)
        if (result is LoadResult.Failed) {
            // Unreadable (or unreachable) is not empty: leave the player exactly as they are.
            if (result.error is StorageUnavailableException) return LoadOutcome.UNAVAILABLE
            if (result.error is StaleRecordException && reason == InventoryLoadEvent.LoadReason.JOIN) return LoadOutcome.STALE
            reportLoadFailure(player, group.name, result)
            return LoadOutcome.FAILED
        }
        reportUnreadableItems(player, group.name, result)
        val data = result.dataOrNull

        // Create empty data if none exists
        val snapshot = data?.toSnapshot()
            ?: PlayerInventorySnapshot.empty(player.uniqueId, player.name, group.name, player.gameMode)

        // Fire the load event on the player's thread (a synchronous event)
        val eventResult = withContext(plugin.dispatcherFor(player)) {
            val event = InventoryLoadEvent(player, group, snapshot, reason)
            plugin.plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) null else event.snapshot
        }

        if (eventResult == null) {
            Logging.debug { "Inventory load cancelled for ${player.name}" }
            return LoadOutcome.CANCELLED
        }

        // Apply to player, and wait for it: whatever comes next (templates, enforced items) must
        // land on top of the loaded inventory, not be cleared by an apply still in the queue.
        onPlayerThread(player) { p ->
            if (data != null) {
                data.applyToPlayer(p, groupService.effectiveSettings(group))
            } else if (groupService.effectiveSettings(group).clearOnJoin || (carriedFrom != null && carriedFrom != group.name)) {
                clearPlayerInventory(p, groupService.effectiveSettings(group))
            }
            activeSnapshots[p.uniqueId] = eventResult
            playerGroups[p.uniqueId] = group.name
            heldGameModes[p.uniqueId] = gameMode
            heldExtra[p.uniqueId] = data?.extra?.toMap().orEmpty()
            heldBalances[p.uniqueId] = data?.balances?.toMap().orEmpty()
            markHeldNow(p, group.name, gameMode, data?.version ?: 0L)
            applyRespawnPoint(p, group.name, groupService.effectiveSettings(group), data)
            applyEnforcedGameMode(p, enforced)
        } ?: return LoadOutcome.GONE

        audit { it.logLoad(player, group.name) }
        Logging.debug { "Loaded inventory for ${player.name} in group ${group.name}" }
        // A load that worked replaces an unreadable one; it does not give this server the lock.
        notLoadedOnJoin.computeIfPresent(player.uniqueId) { _, reason ->
            reason.takeIf { it is NotLoaded.LockedElsewhere }
        }
        return LoadOutcome.APPLIED
    }

    /**
     * Switches inventory between groups.
     */
    suspend fun switchInventory(
        player: Player,
        fromGroup: InventoryGroup,
        toGroup: InventoryGroup,
        reason: InventorySwitchEvent.SwitchReason
    ): Boolean = onPlayer(player) {
        switchGuard.withLock(player.uniqueId) { switchLocked(player, fromGroup, toGroup, reason) }
    }

    /** What [switchTo] did. In every case but SWITCHED the player keeps exactly what they carry. */
    enum class SwitchOutcome {
        SWITCHED,

        /** They hold that group's inventory already. */
        ALREADY_THERE,
        OFFLINE,

        /** They have a bypass: what they carry is no group's inventory. */
        BYPASSED,

        /** Which group's inventory they carry is not known (still joining, or it was not loaded). */
        NOT_HELD,

        /** They hold another group's inventory than the caller expected. */
        OTHER_GROUP,
        STORAGE_UNAVAILABLE,

        /** A listener or a restriction refused it, the target could not be read or the old one not stored. */
        REFUSED
    }

    /**
     * Switches [player] from the group whose inventory they hold, whichever that is when their turn
     * comes, to [toGroup]: for the API, temporary groups and staff. The caller cannot name the
     * source, so nothing is ever stored under a group the items do not belong to; [expectedFrom]
     * makes the switch happen only while they still hold that group.
     */
    suspend fun switchTo(
        player: Player,
        toGroup: Group,
        reason: InventorySwitchEvent.SwitchReason,
        expectedFrom: String? = null
    ): SwitchOutcome = onPlayer(player) {
        switchGuard.withLock(player.uniqueId) {
            val held = playerGroups[player.uniqueId]
            when {
                !player.isOnline -> SwitchOutcome.OFFLINE
                hasBypass(player) -> SwitchOutcome.BYPASSED
                notLoadedOnJoin.containsKey(player.uniqueId) || held == null -> SwitchOutcome.NOT_HELD
                expectedFrom != null && held != expectedFrom -> SwitchOutcome.OTHER_GROUP
                held == toGroup.name -> SwitchOutcome.ALREADY_THERE
                !storageService.isAvailable -> SwitchOutcome.STORAGE_UNAVAILABLE
                else -> {
                    // A group removed from groups.yml meanwhile still names the record they hold.
                    val from = groupService.getGroup(held) ?: Group(name = held)
                    when {
                        switchLocked(player, from.toApiModel(), toGroup.toApiModel(), reason) -> SwitchOutcome.SWITCHED
                        !storageService.isAvailable -> SwitchOutcome.STORAGE_UNAVAILABLE
                        else -> SwitchOutcome.REFUSED
                    }
                }
            }
        }
    }

    private suspend fun switchLocked(
        player: Player,
        fromGroup: InventoryGroup,
        toGroup: InventoryGroup,
        reason: InventorySwitchEvent.SwitchReason
    ): Boolean {
        if (!player.isOnline) return false
        // Storage is unavailable: they keep this group's inventory and stay assigned to it; the
        // switch happens once storage is back (reconcileAfterOutage).
        if (holdSwitch(player)) return false
        val antiDupe = plugin.serviceManager.antiDupeService
        // Only switches the player's own movement causes count: a command, API call or plugin
        // (staff moving them, a temporary group) may switch them right after one.
        if (reason == InventorySwitchEvent.SwitchReason.WORLD_CHANGE || reason == InventorySwitchEvent.SwitchReason.REGION) {
            antiDupe.checkRapidSwitch(player, fromGroup.name, toGroup.name)
        }

        val fromGroupInternal = groupService.getGroup(fromGroup.name)
        val toGroupInternal = groupService.getGroup(toGroup.name)

        // A gamemode the target group enforces is the slot loaded there; the player is put in it
        // as that inventory is applied, after the current one was captured below.
        val enforced = enforcedGameMode(player, groupService.effectiveSettings(toGroup))
        val targetGameMode = enforced ?: player.gameMode

        // Read the target group's inventory before touching anything and before anybody is asked:
        // if it cannot be read the switch does not happen, the player keeps the current group's
        // inventory and stays assigned to it, and nothing is saved over the unreadable record.
        val stored = storageService.loadPlayerDataResult(player.uniqueId, toGroup.name, targetGameMode)
        // They left meanwhile: their quit saves what they carry.
        if (!player.isOnline) return false

        val currentSnapshot = activeSnapshots[player.uniqueId]
            ?: PlayerInventorySnapshot.fromPlayer(player, fromGroup.name)

        // Fire the switch event on the player's thread (a synchronous event)
        val switchEventResult = withContext(plugin.dispatcherFor(player)) {
            val event = InventorySwitchEvent(
                player,
                fromGroup,
                toGroup,
                player.world,
                player.world,
                currentSnapshot,
                reason
            )
            plugin.plugin.server.pluginManager.callEvent(event)
            if (event.isCancelled) null else event
        }

        if (switchEventResult == null) {
            Logging.debug { "Inventory switch cancelled for ${player.name}" }
            return false
        }

        val loadedData = switchEventResult.overrideSnapshot?.let { PlayerData.fromSnapshot(it) } ?: run {
            if (stored is LoadResult.Failed) {
                if (stored.error is StorageUnavailableException) holdSwitch(player) else reportLoadFailure(player, toGroup.name, stored)
                return false
            }
            reportUnreadableItems(player, toGroup.name, stored)
            stored.dataOrNull
        }

        LooseItems.putBack(player)
        // Restrictions take items away, so they come once nothing else refuses the switch.
        // Check restrictions when leaving group (strip-on-exit)
        fromGroupInternal?.restrictions?.let { restrictions ->
            if (restrictions.isEnabled() || restrictions.stripOnExit.isNotEmpty()) {
                val allowed = checkAndHandleRestrictions(player, fromGroupInternal, restrictions, RestrictionAction.EXITING)
                if (!allowed) {
                    Logging.debug { "Inventory switch blocked by restrictions for ${player.name} (exiting ${fromGroup.name})" }
                    return false
                }
            }
        }

        // Check restrictions when entering group
        toGroupInternal?.restrictions?.let { restrictions ->
            if (restrictions.isEnabled()) {
                val allowed = checkAndHandleRestrictions(player, toGroupInternal, restrictions, RestrictionAction.ENTERING)
                if (!allowed) {
                    Logging.debug { "Inventory switch blocked by restrictions for ${player.name} (entering ${toGroup.name})" }
                    return false
                }
            }
        }

        // Create inventory version on world change if enabled
        if (config.versioning.enabled && config.versioning.triggerOn.worldChange) {
            try {
                plugin.serviceManager.versioningService.createVersion(
                    player,
                    VersionTrigger.WORLD_CHANGE,
                    mapOf(
                        "from_group" to fromGroup.name,
                        "to_group" to toGroup.name,
                        "reason" to "world_change"
                    )
                )
            } catch (e: Exception) {
                Logging.error("Failed to create version on world change for ${player.name}", e)
            }
        }

        // Snapshot what the player holds now (after restrictions and switch listeners had their
        // say), before the storage calls below suspend. The switch guard keeps the inventory
        // still meanwhile, but the gamemode can change; the snapshot carries the slot it was
        // loaded from either way.
        val sourceData = fromGroupInternal?.let { capture(player, it) }
            ?: PlayerData.fromPlayer(player, fromGroup.name)

        // Preserve shared slots before saving
        plugin.serviceManager.sharedSlotService.preserveSharedSlots(player)

        // Save current inventory. save-on-world-change is about the player's own movement: a switch
        // somebody asked for always stores what it takes off them.
        val store = config.features.saveOnWorldChange || reason !in OWN_MOVEMENT
        if (store) {
            val data = sourceData
            // Exclude shared slots from saved data
            plugin.serviceManager.sharedSlotService.excludeSharedSlotsFromData(data)
            antiDupe.recordGroupItemCount(player.uniqueId, fromGroup.name, data.itemCount())
            withCurrentBalance(data)
            if (!storageService.savePlayerData(data)) {
                reportSwitchSaveFailure(player, fromGroup.name, toGroup.name)
                return false
            }
            markHeld(player, data)
            // In storage, not only in memory, before it is taken off them: a server killed in
            // between would have it nowhere.
            if (storageService.isLeftUnwritten(data)) {
                if (!holdSwitch(player)) reportSwitchSaveFailure(player, fromGroup.name, toGroup.name)
                return false
            }
        }

        // Fire the group change event on the player's thread
        withContext(plugin.dispatcherFor(player)) {
            val groupChangeEvent = GroupChangeEvent(
                player,
                fromGroup,
                toGroup,
                when (reason) {
                    InventorySwitchEvent.SwitchReason.REGION -> GroupChangeEvent.ChangeReason.REGION
                    InventorySwitchEvent.SwitchReason.CONDITION -> GroupChangeEvent.ChangeReason.CONDITION
                    else -> GroupChangeEvent.ChangeReason.WORLD_CHANGE
                }
            )
            plugin.plugin.server.pluginManager.callEvent(groupChangeEvent)

            // Signal LuckPerms context update (if available)
            plugin.hookManager.signalLuckPermsContextUpdate(player)
        }

        // Apply the new inventory and put the shared slots back on top of it in one step on the
        // player's thread. Restoring them before a queued apply ran let the apply's clear() wipe them.
        onPlayerThread(player) { p ->
            if (loadedData != null) {
                loadedData.applyToPlayer(p, groupService.effectiveSettings(toGroup))
                activeSnapshots[p.uniqueId] = loadedData.toSnapshot()
            } else if (store || groupService.effectiveSettings(toGroup).clearOnJoin) {
                // No saved data for the target group yet: start it empty. Keeping the current items
                // would carry the old group's inventory (already saved above) into this group and
                // duplicate it on the way back. Unlike join, a group switch always has a source group.
                clearPlayerInventory(p, groupService.effectiveSettings(toGroup))
                activeSnapshots[p.uniqueId] = PlayerInventorySnapshot.empty(
                    p.uniqueId, p.name, toGroup.name, p.gameMode
                )
            }
            plugin.serviceManager.sharedSlotService.restoreSharedSlots(p)
            playerGroups[p.uniqueId] = toGroup.name
            heldGameModes[p.uniqueId] = targetGameMode
            heldExtra[p.uniqueId] = loadedData?.extra?.toMap().orEmpty()
            heldBalances[p.uniqueId] = loadedData?.balances?.toMap().orEmpty()
            // A snapshot a listener put in replaces whatever is stored for the group.
            val heldVersion = if (switchEventResult.overrideSnapshot != null) System.currentTimeMillis() else loadedData?.version ?: 0L
            markHeldNow(p, toGroup.name, targetGameMode, heldVersion)
            applyRespawnPoint(p, toGroup.name, groupService.effectiveSettings(toGroup), loadedData)
            applyEnforcedGameMode(p, enforced)
            previousGroups[p.uniqueId] = fromGroup.name
        } ?: return false
        try {
            afterSwitch(player, fromGroup, toGroup, toGroupInternal, loadedData, reason)
        } finally {
            writePlayerFile(player)
        }

        audit {
            if (store) it.logSave(player, fromGroup.name)
            it.logLoad(player, toGroup.name)
            it.logGroupChange(player, fromGroup.name, toGroup.name)
        }
        Logging.debug { "Switched inventory for ${player.name}: ${fromGroup.name} -> ${toGroup.name}" }
        return true
    }

    /** Replacing the inventory now would lose it: it is not stored anywhere. */
    private fun reportSwitchSaveFailure(player: Player, from: String, to: String) {
        Logging.severe("Could not save ${player.name}'s '$from' inventory; not switching them to '$to' so it is not lost")
        if (config.features.adminNotifications) {
            messageService.alertAdmins("admin-switch-save-failed", "player" to player.name, "group" to from)
        }
    }

    /** What follows once [player] holds the inventory of [toGroup]. */
    private suspend fun afterSwitch(
        player: Player,
        fromGroup: InventoryGroup,
        toGroup: InventoryGroup,
        toGroupInternal: Group?,
        loadedData: PlayerData?,
        reason: InventorySwitchEvent.SwitchReason
    ) {
        val antiDupe = plugin.serviceManager.antiDupeService
        // Far more items than the player left this group with: the stored data grew meanwhile.
        loadedData?.let { antiDupe.checkGroupItemCount(player, toGroup.name, it.itemCount()) }

        // Notify player
        notifySwitch(player, fromGroup.name, toGroup.name)

        if (reason == InventorySwitchEvent.SwitchReason.WORLD_CHANGE) {
            restoreLocationOnEntry(player, toGroup, loadedData)
        }

        // Handle template application on group entry
        if (toGroupInternal != null) {
            handleTemplateOnGroupEntry(player, toGroupInternal)
        }
    }

    /**
     * Gets the active snapshot for a player.
     */
    fun getActiveSnapshot(player: Player): PlayerInventorySnapshot? {
        return activeSnapshots[player.uniqueId]
    }

    /**
     * Gets the current group for a player.
     */
    fun getCurrentGroup(player: Player): String? {
        return playerGroups[player.uniqueId]
    }

    /**
     * Clears player data for a specific group.
     */
    suspend fun clearPlayerData(uuid: UUID, group: String, gameMode: GameMode?): Boolean {
        return storageService.deletePlayerData(uuid, group, gameMode)
    }

    // Bypass management

    fun addBypass(uuid: UUID, group: String? = null) {
        bypasses.getOrPut(uuid) { Collections.synchronizedSet(HashSet()) }.add(group)
    }

    fun removeBypass(uuid: UUID, group: String? = null) {
        bypasses[uuid]?.remove(group)
        if (bypasses[uuid]?.isEmpty() == true) {
            bypasses.remove(uuid)
        }
    }

    fun hasBypass(player: Player, group: String? = null): Boolean {
        // Check permission
        if (player.hasPermission("ashlar.inventories.bypass")) return true
        // plugin.yml cannot alias a node with a group's name in it, so the old one is asked for here.
        if (group != null && (player.hasPermission("ashlar.inventories.bypass.$group") ||
                player.hasPermission("xinventories.bypass.$group"))
        ) return true

        // Check runtime bypass
        val playerBypasses = bypasses[player.uniqueId] ?: return false
        return playerBypasses.contains(null) || (group != null && playerBypasses.contains(group))
    }

    fun hasBypass(uuid: UUID, group: String? = null): Boolean {
        val playerBypasses = bypasses[uuid] ?: return false
        return playerBypasses.contains(null) || (group != null && playerBypasses.contains(group))
    }

    fun getBypasses(): Map<UUID, Set<String?>> {
        return bypasses.mapValues { it.value.toSet() }
    }

    // Private helpers

    /**
     * Runs [block] on the thread that owns [player] (the main thread, or the player's region on
     * Folia) and suspends until it has run, returning its result. Inline when already there,
     * unless [nextTick] asks for it to run as a scheduled task.
     * Returns null without running it when the player is gone (quit, removed) or the task cannot
     * be scheduled, so callers never apply anything to a player who has left.
     */
    private suspend fun <T : Any> onPlayerThread(
        player: Player,
        nextTick: Boolean = false,
        block: (Player) -> T
    ): T? {
        val scheduler = plugin.scheduler
        if (!nextTick && scheduler.isOwnedByCurrentThread(player)) {
            return if (player.isOnline) block(player) else null
        }
        return suspendCancellableCoroutine<T?> { cont ->
            scheduler.runForEntity(
                player,
                retired = { if (cont.isActive) cont.resume(null) },
                task = {
                    val result = if (player.isOnline) runCatching { block(player) } else Result.success(null)
                    if (cont.isActive) cont.resumeWith(result)
                }
            )
        }
    }

    /** The group whose inventory [player] carries, also before their join has loaded it. On their thread. */
    fun carriedGroup(player: Player): String? = playerGroups[player.uniqueId] ?: HeldMark.read(player)?.group

    // =========================================================================
    // Per-group respawn point
    // =========================================================================

    /** Whether [worldName] belongs to [groupName] for [player] (conditions included). */
    private fun inGroup(player: Player, worldName: String, groupName: String): Boolean =
        groupService.getGroupForPlayer(player, worldName).name == groupName

    /**
     * Stores [player]'s respawn point with [data] when it lies in [group]. A point in another
     * group's world leaves the stored one as it is; no point at all removes it.
     */
    private fun captureRespawnPoint(player: Player, group: Group, data: PlayerData) {
        if (!groupService.effectiveSettings(group).saveRespawnPoint) return
        val point = respawnPointOf(player)
        val world = point?.world
        when {
            point == null || world == null -> data.extra.remove(ExtraPlayerState.RESPAWN_POINT)
            inGroup(player, world.name, group.name) ->
                LocationCodec.encode(point)?.let { data.extra[ExtraPlayerState.RESPAWN_POINT] = it }
            else -> Unit
        }
    }

    private fun respawnPointOf(player: Player): Location? = try {
        ServerPlatform.bridge.respawnLocation(player)
    } catch (e: RuntimeException) {
        Logging.debug { "Could not read ${player.name}'s respawn point: ${e.message}" }
        null
    }

    /**
     * Gives [p] the respawn point stored for [groupName] (as a forced point: it holds even if the
     * bed is gone). Without one, a point outside the group is cleared, so they respawn in the group
     * (see [respawnLocationInGroup]). Runs on the player's thread.
     */
    private fun applyRespawnPoint(p: Player, groupName: String, settings: GroupSettings, data: PlayerData?) {
        if (!settings.saveRespawnPoint) return
        val stored = LocationCodec.decode(data?.extra?.get(ExtraPlayerState.RESPAWN_POINT), plugin.plugin.server)
            ?.takeIf { inGroup(p, it.world!!.name, groupName) }
        if (stored != null) {
            p.setRespawnLocation(stored, true)
            return
        }
        val current = respawnPointOf(p)?.world
        if (current == null || !inGroup(p, current.name, groupName)) {
            p.setRespawnLocation(null, true)
        }
    }

    /**
     * Where [player] should respawn instead of [proposed] so that they stay in the group they hold,
     * when that group keeps its own respawn point and [proposed] lies outside it: the spawn of the
     * world they died in, or else of the first loaded world of the group. Null leaves it alone.
     */
    fun respawnLocationInGroup(player: Player, proposed: Location): Location? {
        val groupName = playerGroups[player.uniqueId] ?: return null
        val group = groupService.getGroup(groupName) ?: return null
        if (!groupService.effectiveSettings(group).saveRespawnPoint) return null
        val proposedWorld = proposed.world ?: return null
        if (inGroup(player, proposedWorld.name, groupName)) return null
        val deathWorld = player.lastDeathLocation?.world ?: player.world
        val world = deathWorld.takeIf { inGroup(player, it.name, groupName) }
            ?: plugin.plugin.server.worlds.firstOrNull { inGroup(player, it.name, groupName) }
            ?: return null
        Logging.debug { "Respawning ${player.name} in ${world.name} to keep them in group '$groupName'" }
        return world.spawnLocation
    }

    // =========================================================================
    // Per-group last location
    // =========================================================================

    /**
     * Notes where [player] was before a teleport or portal to another world ([from]); the switch
     * that the world change sets off stores it as their last location in the group they left.
     */
    fun recordDeparture(player: Player, from: Location) {
        if (from.world == null) return
        departures[player.uniqueId] = from.clone()
    }

    /**
     * Stores [player]'s last location in [group] with [data]: where they stand, when that is in
     * the group, or else where they left it (see [recordDeparture]). With neither, the stored one
     * stays (it came with the held record).
     */
    private fun captureLocation(player: Player, group: Group, data: PlayerData) {
        if (!groupService.effectiveSettings(group).saveLocation) return
        val here = player.location.takeIf { it.world != null && inGroup(player, it.world!!.name, group.name) }
        val departed = departures[player.uniqueId]?.takeIf { inGroup(player, it.world!!.name, group.name) }
        (here ?: departed)?.let { LocationCodec.encode(it) }?.let { data.extra[ExtraPlayerState.LOCATION] = it }
    }

    /**
     * Puts [player] back at their last location in [toGroup] after a world change into it, as
     * restore-location says. It never fights the teleport that caused the switch: with at-spawn it
     * only replaces an arrival at the destination world's spawn (a plain "go to that world"), and
     * it never happens on join, a gamemode change or a respawn (not world-change switches), nor
     * after a hand-off that said they go to an exact place ([expectExactArrival]).
     */
    private suspend fun restoreLocationOnEntry(player: Player, toGroup: InventoryGroup, loaded: PlayerData?) {
        val exact = exactArrivals.remove(player.uniqueId)
        if (exact != null && exact.world == player.world.name && System.nanoTime() - exact.until < 0) return
        val mode = groupService.effectiveSettings(toGroup).restoreLocation
        if (mode == LocationRestoreMode.NEVER) return
        val target = lastLocation(player, toGroup.name, loaded) ?: return
        if (!inGroup(player, target.world!!.name, toGroup.name)) return
        val proceed = onPlayerThread(player) { p -> mode == LocationRestoreMode.ALWAYS || arrivedAtSpawn(p) } ?: return
        if (!proceed) return
        if (!isSafe(target)) {
            messageService.send(player, "location-unsafe", "group" to toGroup.name)
            return
        }
        // One in flight that nobody but its owner may end (an eviction, a match) keeps the player where it puts them.
        val moved = teleport(player, target, orNearby = false, cause = "plugin")
        Logging.debug {
            if (moved.moved()) "Restored ${player.name}'s last location in '${toGroup.name}'"
            else "${player.name}'s last location in '${toGroup.name}' was not restored: ${moved.outcome()} ${moved.detail()}"
        }
    }

    /**
     * [player]'s last location in [groupName]. Locations are stored with each record, so a group
     * that separates gamemodes has one per gamemode slot; the last location in the group is the
     * one in the slot saved most recently (they may have left it in survival and come back in the
     * gamemode another group enforced). [loaded] is the record just loaded for the group, if any.
     */
    private suspend fun lastLocation(player: Player, groupName: String, loaded: PlayerData?): Location? {
        val newest = storageService.loadPlayerDataResult(player.uniqueId, groupName, null).dataOrNull
        val record = listOfNotNull(newest, loaded)
            .filter { it.extra[ExtraPlayerState.LOCATION] != null }
            .maxByOrNull { it.timestamp }
            ?: return null
        return LocationCodec.decode(record.extra[ExtraPlayerState.LOCATION], plugin.plugin.server)
    }

    /** Whether [p] stands at their world's spawn point (within [SPAWN_RADIUS] blocks across). */
    private fun arrivedAtSpawn(p: Player): Boolean {
        val here = p.location
        val spawn = p.world.spawnLocation
        val dx = here.x - spawn.x
        val dz = here.z - spawn.z
        return dx * dx + dz * dz <= SPAWN_RADIUS * SPAWN_RADIUS
    }

    /** [SafeLocation.isSafe] on the thread that owns [location]; false when that cannot run. */
    private suspend fun isSafe(location: Location): Boolean {
        val scheduler = plugin.scheduler
        if (scheduler.isOwnedByCurrentThread(location)) return SafeLocation.isSafe(location)
        return suspendCancellableCoroutine { cont ->
            scheduler.runAt(location) {
                val safe = runCatching { SafeLocation.isSafe(location) }.getOrDefault(false)
                if (cont.isActive) cont.resume(safe)
            }
        }
    }

    /**
     * Moves [player] to [target]: exactly there when it is safe, or else with [orNearby] to the
     * nearest safe spot. Without an answer from the server's plugins they stay where they are.
     */
    private suspend fun teleport(player: Player, target: Location, orNearby: Boolean, cause: String): TeleportResult =
        plugin.teleport(player, target, orNearby && !isSafe(target), cause).await()

    /** What [returnToGroup] did. */
    enum class ReturnResult { TELEPORTED, NO_LOCATION, UNSAFE, SAME_GROUP, NO_PREVIOUS_GROUP, UNKNOWN_GROUP, FAILED }

    /** [refusal]: why the teleport did not happen, for the player. */
    data class Returned(val result: ReturnResult, val group: String?, val refusal: Message? = null)

    /**
     * Teleports [player] to their last location in [groupName] (default: the group they held
     * before the current one), from its stored record, or to the nearest safe spot there. The
     * switch into that group then happens as for any world change.
     */
    suspend fun returnToGroup(player: Player, groupName: String? = null): Returned {
        val name = groupName ?: previousGroups[player.uniqueId] ?: return Returned(ReturnResult.NO_PREVIOUS_GROUP, null)
        val group = groupService.getGroup(name) ?: return Returned(ReturnResult.UNKNOWN_GROUP, name)
        val target = onPlayer(player) {
            switchGuard.withLock(player.uniqueId) {
                if (playerGroups[player.uniqueId] == group.name) return@withLock null
                Optional(lastLocation(player, group.name, null))
            }
        } ?: return Returned(ReturnResult.SAME_GROUP, group.name)
        val location = target.value?.takeIf { inGroup(player, it.world!!.name, group.name) }
            ?: return Returned(ReturnResult.NO_LOCATION, group.name)
        // Outside the guard: the teleport has their inventory stored first, which takes it.
        val moved = teleport(player, location, orNearby = true, cause = "command")
        return when {
            moved.moved() -> Returned(ReturnResult.TELEPORTED, group.name)
            moved.outcome() == TeleportResult.Outcome.NO_SAFE_SPOT -> Returned(ReturnResult.UNSAFE, group.name)
            else -> {
                Logging.debug { "/ashinv return of ${player.name} to '${group.name}' ended ${moved.outcome()}: ${moved.detail()}" }
                Returned(ReturnResult.FAILED, group.name, moved.message().orElse(null))
            }
        }
    }

    private class Optional<T>(val value: T?)

    /** The gamemode [settings] enforces on entry for [player]; null when none or they bypass it. */
    private fun enforcedGameMode(player: Player, settings: GroupSettings): GameMode? {
        val mode = settings.enforceGameMode ?: return null
        if (player.hasPermission(GAMEMODE_BYPASS_PERMISSION)) {
            Logging.debug { "${player.name} keeps their gamemode (bypass): not enforcing $mode" }
            return null
        }
        return mode
    }

    /**
     * Puts [p] in the [enforced] gamemode, after the slot for it was applied and recorded as held:
     * the gamemode change that this sets off then finds that slot already loaded and does nothing.
     */
    private fun applyEnforcedGameMode(p: Player, enforced: GameMode?) {
        if (enforced == null || p.gameMode == enforced) return
        Logging.debug { "Enforcing $enforced for ${p.name} on entering their group" }
        p.gameMode = enforced
    }

    /** Resets what [settings] saves to a fresh state. Must run on the player's thread. */
    private fun clearPlayerInventory(p: Player, settings: GroupSettings) {
        run {
            // Only clear inventory if save-inventory is enabled
            if (settings.saveInventory) {
                p.inventory.clear()
                p.inventory.setArmorContents(arrayOfNulls(4))
                p.inventory.setItemInOffHand(null)
            }

            if (settings.saveEnderChest) {
                p.enderChest.clear()
            }

            if (settings.saveHealth) {
                p.health = 20.0
            }

            if (settings.saveHunger) {
                p.foodLevel = 20
            }

            if (settings.saveSaturation) {
                p.saturation = 5.0f
            }

            if (settings.saveExperience) {
                p.exp = 0f
                p.level = 0
                p.totalExperience = 0
            }

            if (settings.savePotionEffects) {
                p.activePotionEffects.forEach { effect ->
                    p.removePotionEffect(effect.type)
                }
            }

            // PWI-style player state clearing
            if (settings.saveFlying) {
                p.isFlying = false
            }

            if (settings.saveAllowFlight) {
                p.allowFlight = false
            }

            if (settings.saveFallDistance) {
                p.fallDistance = 0.0f
            }

            if (settings.saveFireTicks) {
                p.fireTicks = 0
            }

            if (settings.saveMaximumAir) {
                p.maximumAir = 300
            }

            if (settings.saveRemainingAir) {
                p.remainingAir = 300
            }

            ExtraPlayerState.reset(p, settings)

            // Clear statistics if enabled (reset to 0)
            if (settings.saveStatistics) {
                org.bukkit.Statistic.entries.forEach { stat ->
                    try {
                        when (stat.type) {
                            org.bukkit.Statistic.Type.UNTYPED -> p.setStatistic(stat, 0)
                            org.bukkit.Statistic.Type.BLOCK -> {
                                modernMaterials.filter { it.isBlock }.forEach { material ->
                                    try { p.setStatistic(stat, material, 0) } catch (_: Exception) {}
                                }
                            }
                            org.bukkit.Statistic.Type.ITEM -> {
                                modernMaterials.filter { it.isItem }.forEach { material ->
                                    try { p.setStatistic(stat, material, 0) } catch (_: Exception) {}
                                }
                            }
                            org.bukkit.Statistic.Type.ENTITY -> {
                                org.bukkit.entity.EntityType.entries.filter { it.isAlive }.forEach { entityType ->
                                    try { p.setStatistic(stat, entityType, 0) } catch (_: Exception) {}
                                }
                            }
                        }
                    } catch (_: Exception) {}
                }
            }

            // Clear advancements if enabled (revoke all)
            if (settings.saveAdvancements) {
                org.bukkit.Bukkit.advancementIterator().forEach { advancement ->
                    val progress = p.getAdvancementProgress(advancement)
                    progress.awardedCriteria.forEach { criteria ->
                        progress.revokeCriteria(criteria)
                    }
                }
            }

            // Clear recipes if enabled (undiscover all)
            if (settings.saveRecipes) {
                org.bukkit.Bukkit.recipeIterator().forEach { recipe ->
                    if (recipe is org.bukkit.Keyed) {
                        try { p.undiscoverRecipe(recipe.key) } catch (_: Exception) {}
                    }
                }
            }
        }
    }

    /** True (after telling the player again) when their join load did not happen; see [notLoadedOnJoin]. */
    private fun warnIfUnreadableOnJoin(player: Player): Boolean {
        when (val reason = notLoadedOnJoin[player.uniqueId] ?: return false) {
            is NotLoaded.Unreadable -> messageService.send(player, "inventory-unreadable", "group" to reason.group)
            NotLoaded.LockedElsewhere -> messageService.send(player, "inventory-locked-elsewhere")
            is NotLoaded.AwaitingStorage -> messageService.send(player, "storage-unavailable-switch")
        }
        return true
    }

    private fun describe(reason: NotLoaded): String = when (reason) {
        is NotLoaded.Unreadable ->
            "their '${reason.group}' inventory could not be read when they joined, so what they carry would " +
                "replace it. Fix the record (see the console) and have them rejoin."
        NotLoaded.LockedElsewhere ->
            "another server held their network lock when they joined, so their inventory was not loaded here"
        is NotLoaded.AwaitingStorage ->
            "they joined while storage could not be reached, so what they carry is kept as it is until it is back"
    }

    /** How many online players wait for storage to be loaded (for /ashinv status). */
    fun awaitingStorageCount(): Int = notLoadedOnJoin.values.count { it is NotLoaded.AwaitingStorage }

    /**
     * Another server still holds [player]'s network lock (it has not finished saving them, or it
     * is still serving them): loading now could read an old inventory, and saving would overwrite
     * the other server's. Nothing is loaded or saved and the player is disconnected to rejoin.
     */
    private suspend fun refuseLockedElsewhere(player: Player, waitedMillis: Long) {
        notLoadedOnJoin[player.uniqueId] = NotLoaded.LockedElsewhere
        if (plugin.serviceManager.syncService?.isReachable == false) {
            // Redis is away: no server can take a lock, so none can tell whether the last one has
            // finished saving. Expected until Redis is back; said once per player, not as an error.
            Logging.warning(
                "Not loading ${player.name}'s inventory: Redis cannot be reached, so their network lock could " +
                    "not be taken within ${waitedMillis}ms. Disconnecting them until it is back; nothing was " +
                    "loaded or saved."
            )
        } else {
            Logging.severe(
                "Not loading ${player.name}'s inventory: another server still held their network lock after " +
                    "${waitedMillis}ms. Disconnecting them; nothing was loaded or saved."
            )
        }
        if (config.features.adminNotifications) {
            messageService.alertAdmins("admin-locked-elsewhere", "player" to player.name)
        }
        disconnectToRejoin(player)
    }

    /**
     * The record [player] was handed over with has not shown up in storage (StorageService logged
     * which): letting them play on what they carry, unsaved, would let them put it away and get it
     * again with the record. Nothing is loaded or saved and they are disconnected to rejoin.
     */
    private suspend fun refuseStale(player: Player) {
        notLoadedOnJoin[player.uniqueId] = NotLoaded.LockedElsewhere
        Logging.severe(
            "Not loading ${player.name}'s inventory: storage does not have what the server they come from says it " +
                "wrote. Disconnecting them; nothing was loaded or saved. (After 30 minutes without that record it is no longer waited for.)"
        )
        if (config.features.adminNotifications) {
            messageService.alertAdmins("admin-locked-elsewhere", "player" to player.name)
        }
        disconnectToRejoin(player)
    }

    private suspend fun disconnectToRejoin(player: Player) {
        val reason = messageService.stripTags(messageService.getRawFor(player, "inventory-locked-elsewhere"))
        onPlayerThread(player) { p ->
            @Suppress("DEPRECATION") // kick(Component) is Paper-only; kickPlayer works on Spigot too
            p.kickPlayer(reason)
        }
    }

    /**
     * Releases the network lock this server took for [uuid] on join, once their last save is in
     * storage: the next server loads them as soon as the lock is free and must not read an older
     * copy while ours still sits in the write-behind cache. If it cannot be written now, the lock
     * is kept (and refreshed) and the write retried until it succeeds or they rejoin here.
     */
    private suspend fun releaseNetworkLock(uuid: UUID, name: String) {
        if (!heldSyncLocks.contains(uuid)) return
        val syncService = plugin.serviceManager.syncService
        if (syncService == null || !syncService.isEnabled) {
            heldSyncLocks.remove(uuid)
            return
        }
        if (flushAndRelease(uuid, syncService)) return
        // The plugin is being disabled: finishForShutdown releases it before Redis is closed.
        if (stopping) return

        if (syncService.isReachable) {
            Logging.severe(
                "Could not write $name's inventory to storage on quit; keeping their network lock and retrying, " +
                    "so another server does not load an older copy"
            )
        } else {
            Logging.warning(
                "$name left while Redis cannot be reached: keeping their network lock until it is back, so " +
                    "another server does not load them before the hand-over is recorded"
            )
        }
        pendingLockReleases[uuid] = scope.launch {
            while (true) {
                delay(LOCK_RELEASE_RETRY_MILLIS)
                // Under the player's guard: a rejoin here takes over the lock instead.
                val done = switchGuard.withLock(uuid) {
                    !heldSyncLocks.contains(uuid) || plugin.plugin.server.getPlayer(uuid) != null ||
                        flushAndRelease(uuid, syncService)
                }
                if (done) break
            }
            pendingLockReleases.remove(uuid)
        }
    }

    /**
     * Runs [block] on the stored records of [uuid] while no server can load or save them: in their
     * turn here, and under their network lock with sync. Null, without running it, when they are
     * online here or their lock is another server's.
     */
    suspend fun <T : Any> whileOffline(uuid: UUID, block: suspend () -> T): T? = switchGuard.withLock(uuid) {
        if (plugin.plugin.server.getPlayer(uuid) != null) return@withLock null
        val syncService = plugin.serviceManager.syncService
        if (syncService != null && syncService.isEnabled && !heldSyncLocks.contains(uuid)) {
            if (!syncService.acquireLock(uuid, OFFLINE_LOCK_WAIT_MILLIS)) return@withLock null
            heldSyncLocks += uuid
        }
        try {
            block()
        } finally {
            withContext(NonCancellable) { releaseNetworkLock(uuid, uuid.toString()) }
        }
    }

    /**
     * Leaves the versions this server saved for the next one. With none saved (they were refused, or
     * left before their turn) the record of the server before stays: an empty one in its place would
     * let the next server take whatever it reads first.
     */
    private suspend fun publishHandoff(uuid: UUID, syncService: SyncService) {
        val versions = storageService.savedVersions(uuid)
        if (versions.isNotEmpty()) syncService.publishHandoff(uuid, versions)
    }

    /** Writes [uuid]'s pending saves and, if that worked, releases their lock. */
    private suspend fun flushAndRelease(uuid: UUID, syncService: SyncService): Boolean {
        val flushed = try {
            storageService.flushPlayer(uuid)
        } catch (e: Exception) {
            Logging.error("Failed to write pending saves for $uuid", e)
            false
        }
        if (!flushed) return false
        try {
            // Before the release: the next server reads it as soon as it has the lock.
            publishHandoff(uuid, syncService)
        } catch (e: Exception) {
            if (syncService.isReachable) {
                Logging.error("Failed to store the handoff record for $uuid; keeping their lock and retrying", e)
            } else {
                Logging.debug { "Redis is away: keeping $uuid's lock until the handoff record can be stored" }
            }
            return false
        }
        heldSyncLocks.remove(uuid)
        storageService.forgetPlayer(uuid)
        try {
            syncService.releaseLock(uuid)
        } catch (e: Exception) {
            Logging.error("Failed to release the network lock for $uuid; it expires on its own", e)
        }
        return true
    }

    /**
     * The first step of the plugin's disable, before the players still online are saved: waits up
     * to [timeoutMillis] for every join, switch and quit already in flight (a quit's save and its
     * handoff among them), running [whileWaiting] between checks (by default the tasks still queued
     * for the main thread, which a stopping server would never run). Returns the players whose
     * operation was still running when the time was up; for those it logs where every thread of
     * the plugin stands, so a hang shows its cause.
     */
    suspend fun awaitIdle(
        timeoutMillis: Long,
        whileWaiting: () -> Unit = { plugin.scheduler.runPendingNow() }
    ): Set<UUID> {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (true) {
            runCatching(whileWaiting).onFailure { Logging.debug { "While waiting for the players' saves: $it" } }
            val busy = switchGuard.busyPlayers()
            if (busy.isEmpty()) return busy
            if (System.currentTimeMillis() >= deadline) {
                Logging.warning(
                    "Still saving or switching ${busy.size} player(s) after ${timeoutMillis}ms of the disable: " +
                        busy.joinToString { plugin.plugin.server.getPlayer(it)?.name ?: it.toString() } +
                        ". Going on without them; where the plugin's threads stand:\n" + ThreadReport.ofPlugin()
                )
                return busy
            }
            delay(SHUTDOWN_POLL_MILLIS)
        }
    }

    /**
     * The plugin's disable, after the players still online were saved and before Redis and
     * storage are closed: for every player whose network lock this server holds, writes their
     * pending saves, leaves the handoff record for the next server and releases the lock. First
     * waits (see [awaitIdle], up to [timeoutMillis]) for what is in flight, and stops the release
     * retries of players who left earlier: their lock is released here, once.
     *
     * A lock is released even when the saves could not be written (storage is away: they stay
     * pending for this server's next start, and the next server could only wait for the lock to
     * expire and then read the same records) or the handoff record could not be stored while
     * Redis answers (the saves are in storage; the record only makes the next server wait for
     * them). Only while Redis cannot be reached is a lock left: no server can be told anything
     * then, and it expires on its own within the lock timeout, as this server no longer refreshes
     * it. Returns the players whose lock was left.
     */
    suspend fun finishForShutdown(timeoutMillis: Long): List<UUID> {
        stopping = true
        val stuck = awaitIdle(timeoutMillis)
        closeMarks(except = stuck)
        pendingLockReleases.values.forEach { it.cancel() }
        pendingLockReleases.clear()
        val syncService = plugin.serviceManager.syncService
        if (syncService == null || !syncService.isEnabled) {
            heldSyncLocks.clear()
            return emptyList()
        }
        val left = mutableListOf<UUID>()
        for (uuid in heldSyncLocks.toList()) {
            val released = try {
                // A player whose operation never finished: its guard is never given back.
                if (uuid in stuck) {
                    releaseForShutdown(uuid, syncService)
                } else {
                    withTimeoutOrNull(timeoutMillis) {
                        switchGuard.withLock(uuid) { releaseForShutdown(uuid, syncService) }
                    } ?: releaseForShutdown(uuid, syncService)
                }
            } catch (e: Exception) {
                Logging.error("Failed to release the network lock of $uuid while the server stops", e)
                false
            }
            if (!released) left += uuid
        }
        if (left.isNotEmpty()) {
            val seconds = plugin.configManager.mainConfig.sync.transferLock.timeoutSeconds
            Logging.warning(
                "Redis cannot be reached while the server stops: the network lock of ${left.size} player(s) " +
                    "expires on its own within ${seconds}s, then another server loads them"
            )
        }
        return left
    }

    /** A clean stop: the saves just made are the inventories of the players still online. */
    private fun closeMarks(except: Set<UUID>) {
        plugin.plugin.server.onlinePlayers.filter { it.uniqueId !in except }.forEach { player ->
            try {
                HeldMark.read(player)?.takeIf { it.open && playerGroups.containsKey(player.uniqueId) }
                    ?.let { HeldMark.write(player, it.copy(open = false)) }
            } catch (e: Exception) {
                Logging.debug { "Could not close the mark in ${player.name}'s player file: ${e.message}" }
            }
        }
    }

    /** One lock of [finishForShutdown]; false when it is left (Redis cannot be reached). */
    private suspend fun releaseForShutdown(uuid: UUID, syncService: SyncService): Boolean {
        if (!heldSyncLocks.contains(uuid)) return true
        val flushed = try {
            storageService.flushPlayer(uuid)
        } catch (e: Exception) {
            Logging.error("Failed to write pending saves for $uuid", e)
            false
        }
        if (!flushed) {
            Logging.warning(
                "The pending saves of $uuid could not be written before the server stops; they are kept " +
                    "for its next start"
            )
        }
        if (!syncService.isReachable) return false
        if (flushed) {
            try {
                publishHandoff(uuid, syncService)
            } catch (e: Exception) {
                if (!syncService.isReachable) return false
                Logging.warning("Releasing $uuid's network lock without a handoff record: ${e.message}")
            }
        }
        try {
            syncService.releaseLock(uuid)
        } catch (e: Exception) {
            if (!syncService.isReachable) return false
            Logging.warning("Could not release $uuid's network lock while the server stops (${e.message}); it expires on its own")
        }
        heldSyncLocks.remove(uuid)
        storageService.forgetPlayer(uuid)
        return true
    }

    /**
     * Reads what the server that last held [uuid]'s lock wrote, and makes loads wait for those
     * versions. Without a record (first join, record expired, Redis error) loads go ahead as they
     * are: the lock alone still keeps the previous server from writing while this one reads.
     */
    private suspend fun expectHandoff(uuid: UUID, syncService: SyncService) {
        val record = try {
            syncService.readHandoff(uuid)
        } catch (e: Exception) {
            Logging.warning("Could not read the handoff record for $uuid: ${e.message}")
            null
        } ?: return
        // Our own record: this server already knows the versions it wrote.
        if (record.serverId == syncService.serverId) return
        storageService.expectVersions(uuid, record.versions)
        Logging.debug { "Handoff of $uuid from ${record.serverId}: expecting ${record.versions}" }
    }

    private fun reportLoadFailure(player: Player, group: String, result: LoadResult.Failed) {
        Logging.severe(
            "Left ${player.name}'s inventory as it is: their '$group' inventory could not be read " +
                "(${result.error.message}). The stored record was not changed." +
                (result.quarantinedTo?.let { " A copy is in $it." } ?: "")
        )
        messageService.send(player, "inventory-unreadable", "group" to group)
        if (config.features.adminNotifications) {
            messageService.alertAdmins(
                "admin-inventory-unreadable",
                "player" to player.name, "group" to group, "error" to (result.error.message ?: result.error.javaClass.simpleName)
            )
        }
    }

    private fun reportUnreadableItems(player: Player, group: String, result: LoadResult) {
        if (result !is LoadResult.Found || result.data.unreadableItems == 0) return
        val count = result.data.unreadableItems.toString()
        messageService.send(player, "inventory-items-unreadable", "count" to count, "group" to group)
        if (config.features.adminNotifications) {
            messageService.alertAdmins("admin-items-unreadable", "count" to count, "player" to player.name, "group" to group)
        }
    }

    private fun notifySwitch(player: Player, fromGroup: String, toGroup: String) {
        val globalSettings = plugin.configManager.groupsConfig.globalSettings

        if (globalSettings.notifyOnSwitch) {
            messageService.send(player, "inventory-switched",
                "from_group" to fromGroup,
                "to_group" to toGroup
            )
        }

        // Play sound
        globalSettings.switchSound?.let { soundName ->
            try {
                val sound = ApiShapeCompat.sound(soundName) ?: throw IllegalArgumentException(soundName)
                player.playSound(
                    player.location,
                    sound,
                    globalSettings.switchSoundVolume,
                    globalSettings.switchSoundPitch
                )
            } catch (e: Exception) {
                Logging.debug { "Invalid switch sound: $soundName" }
            }
        }
    }

    // =========================================================================
    // Content Control Integration
    // =========================================================================

    /**
     * Handles template application when a player enters a group.
     */
    private suspend fun handleTemplateOnGroupEntry(player: Player, group: Group) {
        val templateSettings = group.templateSettings ?: return
        if (!templateSettings.enabled) return

        plugin.serviceManager.templateService.handleGroupEntry(
            player,
            group.toApiModel(),
            templateSettings
        )
    }

    /**
     * Checks item restrictions and handles violations.
     * Returns true if the player is allowed to proceed, false if blocked.
     */
    private fun checkAndHandleRestrictions(
        player: Player,
        group: Group,
        config: RestrictionConfig,
        action: RestrictionAction
    ): Boolean {
        val restrictionService = plugin.serviceManager.restrictionService

        // Check player's inventory for violations
        val violations = restrictionService.checkPlayerInventory(player, config, action)

        if (violations.isEmpty()) {
            return true
        }

        // Handle the violations
        return restrictionService.handleViolations(
            player,
            group.toApiModel(),
            config,
            violations,
            action
        )
    }
}
