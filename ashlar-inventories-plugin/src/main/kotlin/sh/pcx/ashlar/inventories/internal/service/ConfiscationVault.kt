package sh.pcx.ashlar.inventories.internal.service

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.NamespacedKey
import org.bukkit.entity.Player
import org.bukkit.persistence.PersistentDataType
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.ConfiscatedItem
import sh.pcx.ashlar.inventories.internal.storage.ConfiscationStorage
import sh.pcx.ashlar.inventories.internal.util.fit

/**
 * Moves restricted items between a player and the confiscation vault (`data/confiscations.db`), so
 * that a crash at any moment leaves each item in exactly one of the two.
 *
 * The player's own file is what decides: the server writes their items and their persistent data
 * in one step, so a note of the vault rows that moved ([TAKEN], [GIVEN]) always belongs to the
 * items beside it. In: the row is stored as pending, then the slot is cleared, the note made and
 * the file written, then the row counts. Out: the items and the note go into the file, then the
 * row goes. [settle] finishes whatever a killed server left between two steps. (Mortar's hand-over
 * ledger answers the same question for a plugin that leaves inventories alone; this one replaces
 * them from its own records, and keeps its vault in its own file.)
 */
class ConfiscationVault(private val plugin: PluginContext, private val storage: ConfiscationStorage) {

    /** What a claim did. */
    sealed interface Claim {
        /** [items] are in the inventory; [left] stay in the vault: no room, or not readable. */
        data class Given(val items: List<ConfiscatedItem>, val left: Int) : Claim

        /** Nothing moved: the player is dead, away, locked, or their inventory is not loaded. */
        data object NotNow : Claim
    }

    /**
     * Stores [items] of [player] and clears them from the inventory with [clear]. False, with
     * nothing cleared, when they could not be stored. On the player's thread: this waits for the
     * vault's file, since an item must be in it before the slot is empty.
     */
    fun confiscate(player: Player, items: List<ConfiscatedItem>, clear: () -> Unit): Boolean {
        val ids = storage.storePending(items) ?: return false
        clear()
        note(player, TAKEN, notes(player, TAKEN) + ids)
        player.saveData()
        plugin.scope.launch(plugin.storageDispatcher) {
            if (storage.confirm(ids)) forget(player, TAKEN, ids)
        }
        return true
    }

    /** Finishes what a crash left half done for [player]. False when the vault cannot be written now. */
    suspend fun settle(player: Player): Boolean {
        val pending = offThread { storage.pendingOf(player.uniqueId) } ?: return false
        val (taken, given) = withContext(plugin.dispatcherFor(player)) {
            if (!player.isOnline) null else notes(player, TAKEN) to notes(player, GIVEN)
        } ?: return false
        // Pending without a note: the server died before their file was written, so they still have it.
        val never = pending - taken
        if (taken.isEmpty() && given.isEmpty() && never.isEmpty()) return true
        val done = offThread { storage.confirm(taken) && storage.deletePending(never) && storage.deleteItems(given) }
        if (!done) return false
        forget(player, TAKEN, taken)
        forget(player, GIVEN, given)
        return true
    }

    /** Gives [player] their vault item [id], or all of them, as far as they fit. */
    suspend fun claim(player: Player, id: Long? = null): Claim {
        val inventories = plugin.serviceManager.inventoryService
        val claim = inventories.switchGuard.withLock(player.uniqueId) {
            if (!settle(player)) return@withLock Claim.NotNow
            val rows = offThread {
                if (id == null) storage.getItemsForPlayer(player.uniqueId) else listOfNotNull(storage.getItemById(id))
            }.filter { it.playerUuid == player.uniqueId }
            val given = withContext(plugin.dispatcherFor(player)) { give(player, rows) } ?: return@withLock Claim.NotNow
            val ids = given.map { it.id }
            // A row that cannot be deleted now is noted in their file: settle deletes it before the next claim.
            if (ids.isNotEmpty() && offThread { storage.deleteItems(ids) }) forget(player, GIVEN, ids)
            Claim.Given(given, rows.size - given.size)
        }
        if (claim is Claim.Given && claim.items.isNotEmpty()) inventories.saveInventory(player)
        return claim
    }

    /** On the player's thread. Null when nothing may be given to them now. */
    private fun give(player: Player, rows: List<ConfiscatedItem>): List<ConfiscatedItem>? {
        val services = plugin.serviceManager
        if (!player.isOnline || player.isDead || services.antiDupeService.isFrozen(player)) return null
        if (services.lockingService.isLocked(player.uniqueId) && !services.lockingService.canBypass(player)) return null
        // Held by an outage, or their own inventory not loaded yet: what they carry is not their data.
        if (!services.inventoryService.hasBypass(player) && services.inventoryService.capturePlayerData(player) == null) return null

        val slots = Array(player.inventory.storageContents.size) { player.inventory.storageContents[it]?.clone() }
        val given = rows.filter { row -> row.toItemStack()?.let(slots::fit) == true }
        if (given.isEmpty()) return given
        player.inventory.storageContents = slots
        note(player, GIVEN, notes(player, GIVEN) + given.map { it.id })
        player.saveData()
        return given
    }

    private suspend fun forget(player: Player, key: NamespacedKey, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        withContext(plugin.dispatcherFor(player)) {
            if (player.isOnline) note(player, key, notes(player, key) - ids.toSet())
        }
    }

    private fun notes(player: Player, key: NamespacedKey): Set<Long> =
        player.persistentDataContainer.get(key, PersistentDataType.STRING)?.split(',')?.mapNotNullTo(LinkedHashSet()) { it.toLongOrNull() }
            ?: emptySet()

    private fun note(player: Player, key: NamespacedKey, ids: Set<Long>) {
        val data = player.persistentDataContainer
        if (ids.isEmpty()) data.remove(key) else data.set(key, PersistentDataType.STRING, ids.joinToString(","))
    }

    private suspend fun <T> offThread(block: () -> T): T = withContext(plugin.storageDispatcher) { block() }

    companion object {
        // The namespace that is never kept per group (ExtraPlayerState).
        private const val NAMESPACE = "ashlar-inventories"

        /** Vault rows whose items were taken from this player's inventory. */
        @Suppress("DEPRECATION")
        val TAKEN = NamespacedKey(NAMESPACE, "vault-taken")

        /** Vault rows whose items are in this player's inventory. */
        @Suppress("DEPRECATION")
        val GIVEN = NamespacedKey(NAMESPACE, "vault-given")
    }
}
