package sh.pcx.ashlar.inventories.internal.api

import org.bukkit.GameMode
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import sh.pcx.ashlar.inventories.api.InventoryGroup
import sh.pcx.ashlar.inventories.api.InventoryLock
import sh.pcx.ashlar.inventories.api.InventorySnapshot
import sh.pcx.ashlar.inventories.api.SwitchResult
import sh.pcx.ashlar.inventories.internal.model.Group
import java.time.Instant
import java.util.Collections
import java.util.Optional
import java.util.UUID
import sh.pcx.ashlar.inventories.internal.model.InventoryLock as LockModel
import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup as GroupModel
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot as SnapshotModel

// The API's data types over the plugin's own. Java's Map.copyOf and List.copyOf, never Kotlin's
// read-only views: an API caller must not be able to change what the plugin holds.

internal fun GroupModel.toApi(): InventoryGroup = GroupView(this)
internal fun Group.toApi(worlds: Set<String>): InventoryGroup = GroupView(toApiModel(), java.util.Set.copyOf(worlds))
internal fun SnapshotModel.toApi(): InventorySnapshot = SnapshotView(this)
internal fun LockModel.toApi(): InventoryLock = LockView(this)

private data class GroupView(private val group: GroupModel, private val worlds: Set<String> = java.util.Set.copyOf(group.worlds)) : InventoryGroup {
    private val patterns = java.util.List.copyOf(group.patterns)
    override fun name(): String = group.name
    override fun worlds(): Set<String> = worlds
    override fun worldPatterns(): List<String> = patterns
    override fun priority(): Int = group.priority
    override fun parent(): Optional<String> = Optional.ofNullable(group.parent)
    override fun isDefault(): Boolean = group.isDefault
    override fun toString(): String = "InventoryGroup[${group.name}]"
}

private class SnapshotView(private val snapshot: SnapshotModel) : InventorySnapshot {
    override fun playerId(): UUID = snapshot.uuid
    override fun playerName(): String = snapshot.playerName
    override fun group(): String = snapshot.group
    override fun gameMode(): GameMode = snapshot.gameMode
    override fun takenAt(): Instant = snapshot.timestamp
    override fun items(): Map<Int, ItemStack> = copies(snapshot.contents.main)
    override fun armor(): Map<Int, ItemStack> = copies(snapshot.contents.armor)
    override fun offHand(): Optional<ItemStack> = Optional.ofNullable(snapshot.contents.offhand?.clone())
    override fun enderChest(): Map<Int, ItemStack> = copies(snapshot.contents.enderChest)
    override fun health(): Double = snapshot.health
    override fun maxHealth(): Double = snapshot.maxHealth
    override fun foodLevel(): Int = snapshot.foodLevel
    override fun saturation(): Float = snapshot.saturation
    override fun level(): Int = snapshot.level
    override fun levelProgress(): Float = snapshot.experience
    override fun potionEffects(): List<PotionEffect> = java.util.List.copyOf(snapshot.potionEffects)
    override fun toString(): String = "InventorySnapshot[${snapshot.playerName}, ${snapshot.group}, ${snapshot.gameMode}]"

    /** In slot order, each stack a copy of its own. */
    private fun copies(items: Map<Int, ItemStack>): Map<Int, ItemStack> =
        Collections.unmodifiableMap(items.toSortedMap().mapValuesTo(LinkedHashMap()) { it.value.clone() })
}

private data class LockView(private val lock: LockModel) : InventoryLock {
    override fun playerId(): UUID = lock.playerUuid
    override fun lockedBy(): Optional<UUID> = Optional.ofNullable(lock.lockedBy)
    override fun lockedAt(): Instant = lock.lockedAt
    override fun expiresAt(): Optional<Instant> = Optional.ofNullable(lock.expiresAt)
    override fun reason(): Optional<String> = Optional.ofNullable(lock.reason?.ifBlank { null })
    override fun toString(): String = "InventoryLock[${lock.playerUuid}]"
}

internal data class SwitchAnswer(private val status: SwitchResult.Status, private val reason: String? = null) : SwitchResult {
    override fun status(): SwitchResult.Status = status
    override fun reason(): Optional<String> = Optional.ofNullable(reason)
}
