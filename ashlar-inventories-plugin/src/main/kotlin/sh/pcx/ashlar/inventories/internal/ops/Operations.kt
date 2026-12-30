package sh.pcx.ashlar.inventories.internal.ops

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.future.future
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.api.PublicReads
import sh.pcx.ashlar.inventories.internal.service.effectiveSettings
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.ops.AshinvGroupbalanceV1Provider
import sh.pcx.ashlar.inventories.ops.AshinvHandoffV1Provider
import sh.pcx.ashlar.inventories.ops.AshinvLastlocationV1Provider
import sh.pcx.ashlar.inventories.ops.AshinvPlayergroupV1Provider
import sh.pcx.mortar.integrations.broker.OpPlace
import sh.pcx.mortar.integrations.broker.OpResult
import sh.pcx.mortar.integrations.broker.OperationOffer
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture

/**
 * What this plugin answers other PCX plugins on the server (ops/ashinv.yml, from which the build makes
 * the base classes). The reads are the Java API's own ([PublicReads]).
 */
internal class Operations(private val plugin: PluginContext, private val reads: PublicReads) {

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val services get() = plugin.serviceManager

    /** For the broker, before the plugin starts. */
    fun offers(): List<OperationOffer> = listOf(playerGroup.offer(), lastLocation.offer(), groupBalance.offer(), handoff.offer())

    /** From the event bridge, on the player's thread. */
    fun groupChanged(player: UUID, from: String?, to: String) =
        playerGroup.fire(AshinvPlayergroupV1Provider.Event(player, Optional.ofNullable(from), to))

    fun stop() = background.cancel()

    val playerGroup = object : AshinvPlayergroupV1Provider() {
        override fun of(player: UUID) = OfAnswer(Optional.ofNullable(reads.heldGroup(player)?.name), reads.isHeld(player))

        override fun wouldHold(player: UUID, world: String) =
            WouldHoldAnswer(Optional.ofNullable(reads.world(world)?.let { reads.wouldHold(player, it) }?.name))
    }

    val lastLocation = object : AshinvLastlocationV1Provider() {
        override fun of(player: UUID, inventoryGroup: String): CompletableFuture<Optional<OpPlace>> = background.future {
            Optional.ofNullable(reads.lastLocation(player, inventoryGroup))
                .map { OpPlace(it.world!!.key.toString(), it.x, it.y, it.z, it.yaw.toDouble(), it.pitch.toDouble()) }
        }
    }

    val groupBalance = object : AshinvGroupbalanceV1Provider() {
        override fun balance(request: BalanceRequest): CompletableFuture<BalanceAnswer> = background.future {
            val currency = request.currency().orElse("")
            require(currency.isEmpty()) { "Ashlar Inventories keeps one currency; there is no '$currency'" }
            BalanceAnswer(Optional.ofNullable(reads.balance(request.player(), request.inventoryGroup())))
        }
    }

    val handoff = object : AshinvHandoffV1Provider() {
        override fun prepare(move: PrepareMove): CompletableFuture<OpResult> = background.future {
            try {
                prepareMove(move.player(), move.to(), move.explicit().orElse(false))
            } catch (e: StorageUnavailableException) {
                OpResult.refused("storage-down", e.message ?: "storage cannot be reached")
            }
        }
    }

    /**
     * Before a move into the world [to]: stores what they carry, and checks that the other group's
     * inventory can be read. After a yes to an [explicit] move (a home), the place they arrive at is
     * theirs: no last location is applied there.
     */
    private suspend fun prepareMove(uuid: UUID, to: String, explicit: Boolean): OpResult {
        val player = Bukkit.getPlayer(uuid) ?: return OpResult.refused("offline", "the player is not online here")
        val world = reads.world(to) ?: return OpResult.refused("unknown-world", "there is no world '$to'")
        val inventories = services.inventoryService
        // No group's inventory is theirs: nothing is stored or exchanged.
        if (inventories.hasBypass(player)) return OpResult.done()
        if (!services.storageService.isAvailable) return OpResult.refused("storage-down", services.storageService.unavailableReason())

        val (target, slot) = withContext(plugin.dispatcherFor(player)) {
            val group = services.groupService.getGroupForPlayer(player, world.name)
            group to (services.groupService.effectiveSettings(group).enforceGameMode ?: player.gameMode)
        }
        val held = reads.heldGroup(uuid)?.name ?: return OpResult.refused("busy", "which inventory they carry is not known")
        // Also while a switch into it still finishes: nothing is exchanged by moving within the group.
        if (target.name == held) return OpResult.done()
        if (reads.isHeld(uuid)) return OpResult.refused("busy", "their inventory is being loaded or switched")

        // The move would leave them without the other inventory: found out now, not on arrival.
        try {
            reads.stored(uuid, target.name, slot)
        } catch (e: StorageUnavailableException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return OpResult.refused("unreadable", "their '${target.name}' inventory cannot be read: ${e.message}")
        }
        if (plugin.configManager.mainConfig.features.saveOnWorldChange && !inventories.saveForHandoff(player)) {
            return OpResult.refused("not-saved", "their '$held' inventory could not be stored")
        }
        if (explicit) inventories.expectExactArrival(uuid, world.name)
        return OpResult.done()
    }

    companion object {
        /** Why a hand-off can be refused ([OpResult.reason]). */
        val REASONS = listOf("offline", "busy", "storage-down", "unknown-world", "unreadable", "not-saved")
    }
}
