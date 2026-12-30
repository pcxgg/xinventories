package sh.pcx.ashlar.inventories.internal.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.ServicePriority
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.api.AshlarInventoriesApi
import sh.pcx.ashlar.inventories.api.InventoriesApiException
import sh.pcx.ashlar.inventories.api.InventoryGroup
import sh.pcx.ashlar.inventories.api.InventoryLock
import sh.pcx.ashlar.inventories.api.InventorySnapshot
import sh.pcx.ashlar.inventories.api.NotRunningException
import sh.pcx.ashlar.inventories.api.StorageUnavailableException
import sh.pcx.ashlar.inventories.api.SwitchResult
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryUnlockEvent
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import sh.pcx.ashlar.inventories.internal.service.InventoryService.SwitchOutcome
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import sh.pcx.ashlar.inventories.internal.model.Group
import java.math.BigDecimal
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.CompletableFuture
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException as StorageDown
import sh.pcx.ashlar.inventories.internal.storage.StaleRecordException
import sh.pcx.ashlar.inventories.internal.storage.CorruptRecordException
import sh.pcx.ashlar.inventories.internal.storage.UnreadableRecordException

/** [AshlarInventoriesApi] over the plugin's services; registered while the plugin runs. */
internal class AshlarInventoriesApiImpl(
    private val plugin: PluginContext,
    private val reads: PublicReads,
    private val events: ApiEvents
) : AshlarInventoriesApi {

    /** Futures complete here, never on a server thread. */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var running = false

    private val services get() = plugin.serviceManager

    fun register() {
        running = true
        plugin.plugin.server.servicesManager.register(AshlarInventoriesApi::class.java, this, plugin.plugin, ServicePriority.Normal)
    }

    /** From here on every call says "not running"; futures still open fail with it. */
    fun unregister() {
        plugin.plugin.server.servicesManager.unregister(AshlarInventoriesApi::class.java, this)
        running = false
        background.cancel()
    }

    override fun apiVersion(): String = AshlarInventoriesApi.API_VERSION

    // ---- groups ----------------------------------------------------------------------------

    override fun groups(): List<InventoryGroup> = whileRunning {
        java.util.List.copyOf(services.groupService.getAllGroups().map { it.seen() })
    }

    override fun group(name: String): Optional<InventoryGroup> = whileRunning {
        Optional.ofNullable(services.groupService.getGroup(name)?.seen())
    }

    override fun groupOf(world: World): InventoryGroup = whileRunning { services.groupService.getGroupForWorld(world.name).seen() }

    override fun groupFor(player: Player, world: World): InventoryGroup = whileRunning {
        reads.requireOwner(player, "groupFor", "call it on the thread that owns them")
        services.groupService.getGroupForPlayer(player, world.name).seen()
    }

    override fun currentGroup(player: UUID): Optional<InventoryGroup> = whileRunning { Optional.ofNullable(reads.heldGroup(player)?.seen()) }

    override fun isHeld(player: UUID): Boolean = whileRunning { reads.isHeld(player) }

    // ---- inventories -----------------------------------------------------------------------

    override fun currentSnapshot(player: Player): Optional<InventorySnapshot> = whileRunning {
        reads.requireOwner(player, "currentSnapshot", "call it on the thread that owns them")
        // While a switch is under way the group and the items may belong to different sides of it.
        if (reads.isHeld(player.uniqueId)) return@whileRunning Optional.empty()
        val group = reads.heldGroup(player.uniqueId) ?: return@whileRunning Optional.empty()
        Optional.of(
            PlayerInventorySnapshot.fromPlayer(player, group.name).toApi()
        )
    }

    override fun snapshot(player: UUID, group: String): CompletableFuture<Optional<InventorySnapshot>> = future {
        Optional.ofNullable(reads.stored(player, group, null)?.toSnapshot()?.toApi())
    }

    override fun snapshot(player: UUID, group: String, gameMode: GameMode): CompletableFuture<Optional<InventorySnapshot>> = future {
        Optional.ofNullable(reads.stored(player, group, gameMode)?.toSnapshot()?.toApi())
    }

    override fun storedGroups(player: UUID): CompletableFuture<Set<String>> = future {
        java.util.Set.copyOf(services.storageService.getPlayerGroups(player))
    }

    override fun switchInventory(caller: Plugin, player: UUID, group: String): CompletableFuture<SwitchResult> {
        val by = caller.name
        return future {
            val target = services.groupService.getGroup(group) ?: return@future SwitchAnswer(SwitchResult.Status.UNKNOWN_GROUP)
            val online = Bukkit.getPlayer(player) ?: return@future SwitchAnswer(SwitchResult.Status.NOT_ONLINE)
            events.forgetSwitchRefusal(player)
            val outcome = services.inventoryService.switchTo(online, target, InventorySwitchEvent.SwitchReason.API)
            val refusal = events.takeSwitchRefusal(player)
            if (outcome == SwitchOutcome.SWITCHED) {
                audit { it.logPluginAction(by, player, online.name, AuditAction.GROUP_CHANGE, target.name, "Asked for through the API") }
            }
            when (outcome) {
                SwitchOutcome.SWITCHED -> SwitchAnswer(SwitchResult.Status.SWITCHED)
                SwitchOutcome.ALREADY_THERE -> SwitchAnswer(SwitchResult.Status.ALREADY_THERE)
                SwitchOutcome.OFFLINE -> SwitchAnswer(SwitchResult.Status.NOT_ONLINE)
                SwitchOutcome.BYPASSED -> SwitchAnswer(SwitchResult.Status.BYPASSED)
                SwitchOutcome.NOT_HELD -> SwitchAnswer(SwitchResult.Status.HELD)
                SwitchOutcome.OTHER_GROUP, SwitchOutcome.REFUSED -> SwitchAnswer(SwitchResult.Status.REFUSED, refusal)
                SwitchOutcome.STORAGE_UNAVAILABLE -> throw StorageDown(services.storageService.unavailableReason())
            }
        }
    }

    // ---- locks -----------------------------------------------------------------------------

    override fun lockOf(player: UUID): Optional<InventoryLock> = whileRunning { Optional.ofNullable(services.lockingService.getLock(player)?.toApi()) }

    override fun locks(): List<InventoryLock> = whileRunning { java.util.List.copyOf(services.lockingService.getLockedPlayers().map { it.toApi() }) }

    override fun lock(caller: Plugin, player: UUID, reason: String): Optional<InventoryLock> = lockNow(caller, player, reason, null)

    override fun lock(caller: Plugin, player: UUID, reason: String, duration: Duration): Optional<InventoryLock> =
        lockNow(caller, player, reason, positive(duration))

    private fun lockNow(caller: Plugin, player: UUID, reason: String, duration: Duration?): Optional<InventoryLock> = whileRunning {
        val by = caller.name
        val online = Bukkit.getPlayer(player)
        if (online != null) reads.requireOwner(online, "lock", "use lockAsync")
        Optional.ofNullable(services.lockingService.lockInventory(player, null, duration, reason.ifBlank { null }, byPlugin = by)?.toApi())
    }

    override fun lockAsync(caller: Plugin, player: UUID, reason: String): CompletableFuture<Optional<InventoryLock>> =
        lockLater(caller, player, reason, null)

    override fun lockAsync(caller: Plugin, player: UUID, reason: String, duration: Duration): CompletableFuture<Optional<InventoryLock>> =
        lockLater(caller, player, reason, positive(duration))

    private fun lockLater(caller: Plugin, player: UUID, reason: String, duration: Duration?): CompletableFuture<Optional<InventoryLock>> {
        val by = caller.name
        return future {
            Optional.ofNullable(
                services.lockingService.lockInventoryAsync(player, null, duration, reason.ifBlank { null }, byPlugin = by)?.toApi()
            )
        }
    }

    override fun unlock(caller: Plugin, player: UUID): Boolean {
        val by = caller.name
        return whileRunning {
            services.lockingService.unlockInventory(player, InventoryUnlockEvent.UnlockReason.PLUGIN, byPlugin = by)
        }
    }

    private fun positive(duration: Duration): Duration {
        require(!duration.isNegative && !duration.isZero) { "a lock lasts longer than $duration" }
        return duration
    }

    // ---- balances and names ----------------------------------------------------------------

    override fun balance(player: UUID, group: String): CompletableFuture<Optional<BigDecimal>> = future { Optional.ofNullable(reads.balance(player, group)) }

    override fun lookup(name: String): Optional<UUID> = whileRunning { Optional.ofNullable(PlayerLookup.known(name)?.uniqueId) }

    // ---- shared ----------------------------------------------------------------------------

    private inline fun <T> whileRunning(block: () -> T): T {
        if (!running) throw notRunning()
        return block()
    }

    /** [block] off the server threads; what it throws fails the future as one of the API's exceptions. */
    private fun <T : Any> future(block: suspend () -> T): CompletableFuture<T> {
        val result = CompletableFuture<T>()
        if (!running) {
            result.completeExceptionally(notRunning())
            return result
        }
        background.launch {
            try {
                result.complete(block())
            } catch (e: CancellationException) {
                result.completeExceptionally(notRunning())
                throw e
            } catch (e: Exception) {
                result.completeExceptionally(apiException(e))
            }
        }.invokeOnCompletion { result.completeExceptionally(notRunning()) } // already completed, unless it was cancelled before it ran
        return result
    }

    private fun apiException(e: Exception): InventoriesApiException = when (e) {
        is InventoriesApiException -> e
        is StorageDown, is StaleRecordException, is CorruptRecordException, is UnreadableRecordException, is java.io.IOException,
        is java.sql.SQLException -> StorageUnavailableException("the stored inventory cannot be read or written now: ${e.message}", e)
        else -> {
            Logging.error("An API call failed", e)
            InventoriesApiException("Ashlar Inventories could not do it: ${e.message}", e)
        }
    }

    private fun notRunning() = NotRunningException("Ashlar Inventories is stopped; this instance of its API is of no use any more")

    private fun audit(block: (sh.pcx.ashlar.inventories.internal.service.AuditService) -> Unit) {
        try {
            services.auditService?.let(block)
        } catch (e: Exception) {
            Logging.debug { "Could not write the audit entry: ${e.message}" }
        }
    }

    /** With the worlds that count now, which Ashlar Worlds may decide. */
    private fun Group.seen(): InventoryGroup = toApi(services.groupService.worldsOf(this))
}
