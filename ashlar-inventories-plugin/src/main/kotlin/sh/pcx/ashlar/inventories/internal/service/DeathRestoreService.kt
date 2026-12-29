package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.NamespacedKey
import org.bukkit.entity.Entity
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.hook.Charge
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Lets players get back what they lost at their last death (`/ashinv mine death`,
 * `self-service.death-restore`), without duplicating anything.
 *
 * A restore gives back only what was dropped and is still lost: at the death, each dropped stack
 * of a player who may restore is marked with the death and its place in the drop list. Picking a
 * marked stack up (player, mob, hopper), once no plugin cancelled the pickup, counts it as
 * claimed, and a restore leaves claimed stacks out. Once a death is restored, its marked stacks still lying around can no longer be picked up:
 * they vanish when something tries. Stacks that despawned, burned or fell into the void were never
 * claimed, so they are what a restore gives back. The mark is taken off a stack once a player,
 * a mob or a container holds it, so it stacks with unmarked items again and is never deleted
 * later when it is dropped back on the ground.
 *
 * Deaths are remembered in memory, so only the last death since the server started can be
 * restored, within `max-age-seconds`, in the group the player died in. Which deaths were restored
 * is kept on disk for [RESTORED_RETENTION_MS], so marked stacks of a restored death stay blocked
 * across restarts for that long.
 *
 * Death and pickup events run on the thread that owns the player or item; a death's state is
 * guarded by the death object itself.
 */
class DeathRestoreService(
    private val plugin: PluginContext,
    private val restoredFile: File = File(plugin.plugin.dataFolder, "data/restored-deaths.txt"),
    private val charge: (Player) -> Charge? = {
        Charge.find(plugin.plugin.server.pluginManager, plugin.plugin.server.servicesManager)
    },
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** One tracked death: what was dropped, and which of it was picked up. */
    class TrackedDeath(val token: String, val owner: UUID, val group: String, val items: List<ItemStack>, val time: Long) {
        val claimed = BooleanArray(items.size)
        var restored = false
    }

    enum class Result {
        DISABLED, NOTHING_TO_RESTORE, TOO_OLD, OTHER_GROUP, COOLDOWN, NO_SPACE, NO_ECONOMY, CANNOT_PAY, NOTHING_LEFT, NOT_RECORDED, RESTORED
    }

    /** What a restore did; [value] is the group, the seconds left, the stacks needed or given, or the cost. */
    data class Outcome(val result: Result, val value: String = "", val cost: Double = 0.0)

    /** What a pickup of a stack may do. */
    enum class Pickup { UNMARKED, ALLOWED, BLOCKED }

    private val deaths = ConcurrentHashMap<String, TrackedDeath>()
    private val lastDeath = ConcurrentHashMap<UUID, String>()
    private val lastRestore = ConcurrentHashMap<UUID, Long>()
    private val restoredTokens = ConcurrentHashMap<String, Long>()

    val markKey = NamespacedKey(plugin.plugin, "death_drop")

    /** The same mark as xInventories 1.x wrote it: read and removed, never written. */
    private val oldMarkKey = NamespacedKey("xinventories", "death_drop")

    private val config get() = plugin.configManager.mainConfig.selfService

    /** Reads which deaths were restored (startup). */
    fun initialize() {
        if (!restoredFile.exists()) return
        val keepAfter = clock() - RESTORED_RETENTION_MS
        try {
            restoredFile.readLines().forEach { line ->
                val parts = line.trim().split(' ')
                val time = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                if (time >= keepAfter) restoredTokens[parts[0]] = time
            }
        } catch (e: java.io.IOException) {
            Logging.error("Could not read ${restoredFile.name}; drops of deaths restored before this start are not blocked", e)
        }
    }

    /**
     * A player who may restore deaths died: marks [drops] (the death event's list, changed in
     * place) and remembers them. On the player's thread, in the death event after other plugins
     * changed the drops.
     */
    fun onDeath(player: Player, drops: MutableList<ItemStack>) {
        if (!config.deathRestoreEnabled || drops.isEmpty() || !player.hasPermission(PERMISSION)) return
        val group = plugin.serviceManager.inventoryService.getCurrentGroup(player) ?: return
        prune()
        val token = UUID.randomUUID().toString().replace("-", "")
        val items = ArrayList<ItemStack>(drops.size)
        for (i in drops.indices) {
            val stack = drops[i]
            items += stack.clone()
            if (stack.type.isAir) continue
            val marked = stack.clone()
            val meta = marked.itemMeta ?: continue
            meta.persistentDataContainer.set(markKey, PersistentDataType.STRING, "$token:$i")
            marked.itemMeta = meta
            drops[i] = marked
        }
        val death = TrackedDeath(token, player.uniqueId, group, items, clock())
        // Air entries are not dropped, so there is nothing to give back for them.
        items.forEachIndexed { i, item -> if (item.type.isAir) death.claimed[i] = true }
        deaths[token] = death
        lastDeath[player.uniqueId] = token
    }

    /**
     * Whether [stack] may be picked up, without counting anything: [Pickup.BLOCKED] for a stack of
     * a death that was restored. On the item's thread.
     */
    fun check(stack: ItemStack): Pickup {
        val mark = markOf(stack) ?: return Pickup.UNMARKED
        val token = mark.substringBefore(':')
        if (restoredTokens.containsKey(token)) return Pickup.BLOCKED
        val death = deaths[token] ?: return Pickup.ALLOWED
        return if (synchronized(death) { death.restored }) Pickup.BLOCKED else Pickup.ALLOWED
    }

    /**
     * Something picked up [stack] (from an item on the ground) and the pickup is going ahead: counts
     * it as claimed. [Pickup.BLOCKED] when its death was restored meanwhile; the pickup must then
     * not happen. Call only for pickups that were not cancelled. On the item's thread.
     */
    fun onPickup(stack: ItemStack): Pickup {
        val mark = markOf(stack) ?: return Pickup.UNMARKED
        val token = mark.substringBefore(':')
        if (restoredTokens.containsKey(token)) return Pickup.BLOCKED
        val death = deaths[token] ?: return Pickup.ALLOWED
        val index = mark.substringAfter(':').toIntOrNull() ?: -1
        synchronized(death) {
            if (death.restored) return Pickup.BLOCKED
            if (index in death.claimed.indices) death.claimed[index] = true
        }
        return Pickup.ALLOWED
    }

    /** Takes the death mark off every stack in [inventory]. On the inventory holder's thread. */
    fun unmark(inventory: Inventory) {
        for (slot in 0 until inventory.size) {
            val stack = inventory.getItem(slot) ?: continue
            if (markOf(stack) == null) continue
            val meta = stack.itemMeta ?: continue
            removeMark(meta)
            stack.itemMeta = meta
            inventory.setItem(slot, stack)
        }
    }

    /**
     * Takes the death mark off every stack [entity] holds: its inventory (a player, a villager, a
     * piglin) and its equipment (any mob that picks items up). On the entity's thread.
     */
    fun unmarkHeldBy(entity: Entity) {
        (entity as? InventoryHolder)?.inventory?.let { unmark(it) }
        val equipment = (entity as? LivingEntity)?.equipment ?: return
        for (slot in EquipmentSlot.entries) {
            try {
                val stack = equipment.getItem(slot)
                if (markOf(stack) == null) continue
                val meta = stack.itemMeta ?: continue
                removeMark(meta)
                stack.itemMeta = meta
                equipment.setItem(slot, stack)
            } catch (e: IllegalArgumentException) {
                // A slot this kind of entity does not have.
            }
        }
    }

    private fun markOf(stack: ItemStack): String? {
        if (stack.type.isAir || !stack.hasItemMeta()) return null
        val data = stack.itemMeta?.persistentDataContainer ?: return null
        return data.get(markKey, PersistentDataType.STRING) ?: data.get(oldMarkKey, PersistentDataType.STRING)
    }

    private fun removeMark(meta: org.bukkit.inventory.meta.ItemMeta) {
        meta.persistentDataContainer.remove(markKey)
        meta.persistentDataContainer.remove(oldMarkKey)
    }

    /** `/ashinv mine death` for [player]. On the player's thread. */
    fun restore(player: Player): Outcome {
        val cfg = config
        if (!cfg.deathRestoreEnabled) return Outcome(Result.DISABLED)
        val now = clock()
        val death = lastDeath[player.uniqueId]?.let { deaths[it] } ?: return Outcome(Result.NOTHING_TO_RESTORE)
        if (synchronized(death) { death.restored }) return Outcome(Result.NOTHING_TO_RESTORE)
        if (now - death.time > cfg.deathRestoreMaxAgeSeconds * 1000) return Outcome(Result.TOO_OLD)
        if (plugin.serviceManager.inventoryService.getCurrentGroup(player) != death.group) {
            return Outcome(Result.OTHER_GROUP, death.group)
        }
        lastRestore[player.uniqueId]?.let { last ->
            val left = cfg.deathRestoreCooldownSeconds * 1000 - (now - last)
            if (left > 0) return Outcome(Result.COOLDOWN, ((left + 999) / 1000).toString())
        }
        val lost = synchronized(death) { death.items.indices.count { !death.claimed[it] } }
        if (lost == 0) return Outcome(Result.NOTHING_LEFT)
        val free = player.inventory.storageContents.count { it == null || it.type.isAir }
        if (free < lost) return Outcome(Result.NO_SPACE, lost.toString())

        val cost = cfg.deathRestoreCost
        val payment = if (cost > 0) {
            val economy = charge(player) ?: return Outcome(Result.NO_ECONOMY)
            if (!economy.withdraw(player, cost)) return Outcome(Result.CANNOT_PAY, cost = cost)
            economy
        } else null

        // From here on the death's dropped stacks can no longer be picked up, so what is given
        // back exists only once.
        val give = synchronized(death) {
            if (death.restored) emptyList()
            else {
                death.restored = true
                death.items.filterIndexed { i, _ -> !death.claimed[i] }
            }
        }
        if (give.isEmpty()) {
            payment?.refund(player, cost)
            return Outcome(Result.NOTHING_LEFT)
        }
        // On disk before anything is given: after a crash the dropped stacks must stay blocked.
        restoredTokens[death.token] = now
        if (!saveRestored()) {
            restoredTokens.remove(death.token)
            synchronized(death) { death.restored = false }
            payment?.refund(player, cost)
            return Outcome(Result.NOT_RECORDED)
        }
        lastRestore[player.uniqueId] = now
        val leftOver = player.inventory.addItem(*give.map { it.clone() }.toTypedArray())
        leftOver.values.forEach { player.world.dropItemNaturally(player.location, it) }
        player.saveData()
        Logging.info("${player.name} restored ${give.size} stack(s) lost at their death in '${death.group}'" +
            if (cost > 0) " for $cost" else "")
        return Outcome(Result.RESTORED, give.size.toString(), cost)
    }

    /** Forgets deaths that can no longer be restored (their stacks are then ordinary items). */
    private fun prune() {
        val oldest = clock() - config.deathRestoreMaxAgeSeconds * 1000
        deaths.values.removeIf { it.time < oldest && !it.restored }
        deaths.values.removeIf { it.restored && it.time < clock() - RESTORED_RETENTION_MS }
        lastDeath.entries.removeIf { !deaths.containsKey(it.value) }
    }

    /** Writes which deaths were restored, now: a restore is rare and the file short. False when it failed. */
    private fun saveRestored(): Boolean {
        val keepAfter = clock() - RESTORED_RETENTION_MS
        restoredTokens.entries.removeIf { it.value < keepAfter }
        return try {
            synchronized(restoredFile) {
                val text = restoredTokens.entries.joinToString("\n", postfix = "\n") { "${it.key} ${it.value}" }
                restoredFile.parentFile?.mkdirs()
                val draft = File(restoredFile.path + ".tmp")
                FileOutputStream(draft).use {
                    it.write(text.toByteArray())
                    it.fd.sync()
                }
                Files.move(draft.toPath(), restoredFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (e: java.io.IOException) {
            Logging.error("Could not write ${restoredFile.name}; the death is not restored", e)
            false
        }
    }

    companion object {
        const val PERMISSION = "ashlar.inventories.command.mine.death"

        /** How long marked stacks of a restored death stay blocked (30 days). */
        const val RESTORED_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
    }
}
