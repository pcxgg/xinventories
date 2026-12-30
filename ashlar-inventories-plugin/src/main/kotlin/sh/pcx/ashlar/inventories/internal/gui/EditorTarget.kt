package sh.pcx.ashlar.inventories.internal.gui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.StoredRecords
import sh.pcx.ashlar.inventories.internal.storage.LoadResult
import sh.pcx.ashlar.inventories.internal.util.LocalizedException
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.time.Instant
import java.util.UUID

/**
 * The inventory an editor edits: [name]'s in [group]. While they carry it, it is what they carry;
 * otherwise it is their stored record. Read and written in their turn (PlayerSwitchGuard), so a
 * switch, a join or a quit of theirs happens before or after it, never in between.
 */
class EditorTarget(
    private val plugin: PluginContext,
    val id: UUID,
    val name: String,
    val group: String,
    private val gameMode: GameMode
) {
    /** The slots an admin [changed]: what they held [before] and hold [after]. */
    class Edit(val changed: List<Int>, val before: Array<ItemStack?>, val after: Array<ItemStack?>, val gate: EditorSession.Gate)

    sealed interface Outcome {
        /** Written; [applied] to the player themselves, who carries this inventory. */
        data class Saved(val applied: Boolean) : Outcome

        /** A changed slot no longer holds what the editor showed. Nothing was written. */
        data object Changed : Outcome

        /** The inventory cannot be written at the moment. Nothing was. */
        data object NotNow : Outcome

        data class Failed(val error: Throwable) : Outcome
    }

    private enum class Place { CARRIED, STORED, UNKNOWN }

    /** Whether they carried this inventory when it was last read. */
    @Volatile
    var live: Boolean = false
        private set

    private val services get() = plugin.serviceManager
    private val records = StoredRecords(plugin)

    /** On the target's thread. */
    private fun place(player: Player): Place {
        val inventories = services.inventoryService
        if (!player.isOnline || inventories.hasBypass(player)) return Place.STORED
        val current = inventories.getCurrentGroup(player) ?: return Place.UNKNOWN
        val slot = { mode: GameMode -> services.storageService.storageGameMode(group, mode) }
        if (!current.equals(group, ignoreCase = true) || slot(player.gameMode) != slot(gameMode)) return Place.STORED
        // Held by an outage or an unfinished join: what they carry is not known to be this inventory.
        return if (player.isDead || inventories.capturePlayerData(player) == null) Place.UNKNOWN else Place.CARRIED
    }

    /** What the inventory holds now; Missing when there is none; null when it cannot be told. */
    suspend fun read(): LoadResult? = services.inventoryService.switchGuard.withLock(id) {
        val player = plugin.plugin.server.getPlayer(id)
        val (place, carried) = if (player == null) Place.STORED to null else withContext(plugin.dispatcherFor(player)) {
            place(player).let { it to if (it == Place.CARRIED) services.inventoryService.capturePlayerData(player) else null }
        }
        live = place == Place.CARRIED
        when (place) {
            Place.CARRIED -> carried?.let { LoadResult.Found(it) }
            Place.STORED -> services.storageService.loadPlayerDataResult(id, group, gameMode)
            Place.UNKNOWN -> null
        }
    }

    /** Writes [edit], all of it or nothing. */
    suspend fun write(admin: Player, edit: Edit): Outcome {
        val outcome = try {
            services.storageService.requireAvailable()
            services.inventoryService.switchGuard.withLock(id) { carried(edit) ?: stored(edit, admin.name) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LocalizedException) {
            Outcome.Failed(e) // another plugin refused it; the admin reads why
        } catch (e: Exception) {
            Logging.error("Failed to save an edit of $name's '$group' inventory", e)
            Outcome.Failed(e)
        }
        if (outcome !is Outcome.Saved) return outcome
        try {
            // A staff edit: more items on the player's return is no dupe.
            services.antiDupeService.forgetGroupItemCount(id, group)
            services.auditService?.logAdminEdit(admin, id, name, group, "Edited inventory via GUI")
            if (outcome.applied) plugin.plugin.server.getPlayer(id)?.let { services.inventoryService.saveInventory(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logging.error("After an edit of $name's '$group' inventory", e) // the edit itself is done
        }
        return outcome
    }

    /** Null when the player does not carry this inventory. */
    private suspend fun carried(edit: Edit): Outcome? {
        val player = plugin.plugin.server.getPlayer(id) ?: return null
        return withContext(plugin.dispatcherFor(player)) {
            when (place(player)) {
                Place.STORED -> null
                Place.UNKNOWN -> Outcome.NotNow
                Place.CARRIED -> {
                    val inventory = player.inventory
                    if (edit.changed.any { !EditorSession.sameStack(inventory.getItem(it), edit.before[it]) }) return@withContext Outcome.Changed
                    if (!edit.gate.commit()) return@withContext Outcome.NotNow
                    edit.changed.forEach { inventory.setItem(it, edit.after[it]?.clone()) }
                    player.saveData()
                    Outcome.Saved(applied = true)
                }
            }
        }
    }

    private suspend fun stored(edit: Edit, by: String): Outcome {
        val sync = services.syncService?.takeIf { it.isEnabled && plugin.plugin.server.getPlayer(id) == null }
            ?: return record(edit, by)
        // On a network they may be on another server, which will write this record itself.
        if (sync.isPlayerLocked(id) || !sync.acquireLock(id, NETWORK_WAIT_MS)) return Outcome.NotNow
        try {
            return record(edit, by).also { if (it is Outcome.Saved) services.storageService.flushPlayer(id) }
        } finally {
            // They joined here meanwhile: the lock is theirs now.
            if (plugin.plugin.server.getPlayer(id) == null) sync.releaseLock(id)
        }
    }

    private suspend fun record(edit: Edit, by: String): Outcome {
        val storage = services.storageService
        val data = storage.loadPlayerDataForUpdate(id, group, gameMode) ?: return Outcome.Changed
        if (edit.changed.any { !EditorSession.sameStack(data.mainInventory[it], edit.before[it]) }) return Outcome.Changed
        put(data, edit.changed, edit.after)
        records.announce(id, group, by, data) { storage.loadPlayerData(id, group, gameMode) }
        if (!edit.gate.commit()) return Outcome.NotNow
        data.timestamp = Instant.now()
        // False: storage refused it. It stays pending, is journalled and is written later.
        if (!storage.savePlayerDataImmediate(data)) Logging.warning("The edit of $name's '$group' inventory is kept and will be written once storage answers")
        return Outcome.Saved(applied = false)
    }

    private fun put(data: PlayerData, slots: List<Int>, items: Array<ItemStack?>) = slots.forEach { slot ->
        val item = items[slot]?.clone()
        if (item == null) data.mainInventory.remove(slot) else data.mainInventory[slot] = item
    }

    private companion object {
        const val NETWORK_WAIT_MS = 2_000L
    }
}
