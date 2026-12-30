package sh.pcx.ashlar.inventories.internal.ops

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.future.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.api.PublicReads
import sh.pcx.ashlar.inventories.internal.ops.HandoffOperation.Answer
import sh.pcx.ashlar.inventories.internal.service.effectiveSettings
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArraySet
import java.util.function.Consumer

/** The four operations over the plugin's services; the reads are the Java API's own ([PublicReads]). */
internal class InventoryOperationsImpl(private val plugin: PluginContext, private val reads: PublicReads) {

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val listeners = CopyOnWriteArraySet<Consumer<PlayerGroupOperation.Change>>()

    private val services get() = plugin.serviceManager

    /** From the event bridge, on the player's thread. */
    fun groupChanged(player: UUID, from: String?, to: String) {
        if (listeners.isEmpty()) return
        val change = PlayerGroupOperation.Change(player, from, to)
        // One coroutine for all of them, on one lane, so a listener sees changes in their order.
        background.launch(order) {
            listeners.forEach { listener ->
                try {
                    listener.accept(change)
                } catch (e: Exception) {
                    Logging.warning("A listener of ashinv.playergroup.v1 failed: $e")
                }
            }
        }
    }

    private val order = Dispatchers.Default.limitedParallelism(1)

    fun stop() {
        listeners.clear()
        background.cancel()
    }

    val playerGroup = object : PlayerGroupOperation {
        override fun of(player: UUID) = PlayerGroupOperation.Holding(reads.heldGroup(player)?.name, reads.isHeld(player))

        override fun wouldHold(player: UUID, worldKey: String): String? =
            reads.world(worldKey)?.let { reads.wouldHold(player, it) }?.name

        override fun listen(listener: Consumer<PlayerGroupOperation.Change>): Runnable {
            // Each listen its own registration, also of one and the same consumer.
            val own = Consumer<PlayerGroupOperation.Change> { listener.accept(it) }
            listeners += own
            return Runnable { listeners -= own }
        }
    }

    val lastLocation = object : LastLocationOperation {
        override fun of(player: UUID, group: String): CompletionStage<LastLocationOperation.Place?> = background.future {
            reads.lastLocation(player, group)?.let {
                LastLocationOperation.Place(it.world!!.key.toString(), it.x, it.y, it.z, it.yaw, it.pitch)
            }
        }
    }

    val groupBalance = object : GroupBalanceOperation {
        override val offered: Boolean
            get() = services.economyService.isEnabled() && services.economyService.isSeparateByGroup()

        override fun balance(player: UUID, group: String, currency: String): CompletionStage<BigDecimal> = background.future {
            require(currency.isEmpty()) { "Ashlar Inventories keeps one currency; there is no '$currency'" }
            requireNotNull(reads.balance(player, group)) { "the group '$group' has no balance of its own" }
        }
    }

    val handoff = object : HandoffOperation {
        override fun prepare(move: HandoffOperation.Move): CompletionStage<Answer> = background.future {
            try {
                prepareMove(move)
            } catch (e: StorageUnavailableException) {
                Answer(false, "storage-down", e.message)
            }
        }
    }

    private suspend fun prepareMove(move: HandoffOperation.Move): Answer {
        val player = Bukkit.getPlayer(move.player) ?: return Answer(false, "offline", "the player is not online here")
        val world = reads.world(move.to) ?: return Answer(false, "unknown-world", "there is no world '${move.to}'")
        val inventories = services.inventoryService
        // No group's inventory is theirs: nothing is stored or exchanged.
        if (inventories.hasBypass(player)) return Answer(true)
        if (!services.storageService.isAvailable) return Answer(false, "storage-down", services.storageService.unavailableReason())
        if (reads.isHeld(move.player)) return Answer(false, "busy", "their inventory is being loaded or switched")
        val held = reads.heldGroup(move.player)?.name ?: return Answer(false, "busy", "which inventory they carry is not known")

        val (target, slot) = withContext(plugin.dispatcherFor(player)) {
            val group = services.groupService.getGroupForPlayer(player, world.name)
            group to (services.groupService.effectiveSettings(group).enforceGameMode ?: player.gameMode)
        }
        if (target.name == held) return Answer(true)

        // The move would leave them without the other inventory: found out now, not on arrival.
        try {
            reads.stored(move.player, target.name, slot)
        } catch (e: StorageUnavailableException) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return Answer(false, "unreadable", "their '${target.name}' inventory cannot be read: ${e.message}")
        }
        if (!plugin.configManager.mainConfig.features.saveOnWorldChange) return Answer(true)
        if (!inventories.saveForHandoff(player)) return Answer(false, "not-saved", "their '$held' inventory could not be stored")
        return Answer(true)
    }
}
