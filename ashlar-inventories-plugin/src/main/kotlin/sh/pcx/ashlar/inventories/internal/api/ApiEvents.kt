package sh.pcx.ashlar.inventories.internal.api

import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.plugin.java.JavaPlugin
import sh.pcx.ashlar.inventories.api.event.CancellableInventoriesPlayerEvent
import sh.pcx.ashlar.inventories.api.event.DupeDetectionEvent
import sh.pcx.ashlar.inventories.api.event.GroupChangeEvent
import sh.pcx.ashlar.inventories.api.event.InventoryLoadEvent
import sh.pcx.ashlar.inventories.api.event.InventoryLockEvent
import sh.pcx.ashlar.inventories.api.event.InventorySaveEvent
import sh.pcx.ashlar.inventories.api.event.InventorySwitchEvent
import sh.pcx.ashlar.inventories.api.event.InventoryUnlockEvent
import sh.pcx.ashlar.inventories.api.event.ItemRestrictionEvent
import sh.pcx.ashlar.inventories.api.event.TemplateApplyEvent
import sh.pcx.ashlar.inventories.api.event.TemporaryGroupAssignEvent
import sh.pcx.ashlar.inventories.api.event.TemporaryGroupExpireEvent
import sh.pcx.ashlar.inventories.api.event.TemporaryGroupRemoveEvent
import sh.pcx.ashlar.inventories.internal.model.RestrictionAction
import sh.pcx.ashlar.inventories.internal.model.RestrictionResult
import sh.pcx.ashlar.inventories.internal.model.TemplateApplyTrigger
import sh.pcx.ashlar.inventories.internal.model.legacy.model.PlayerInventorySnapshot
import sh.pcx.ashlar.inventories.internal.service.DupeDetectionType
import sh.pcx.ashlar.inventories.internal.service.DupeSeverity
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import sh.pcx.ashlar.inventories.internal.model.legacy.event.DupeDetectionEvent as DupeModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.GroupChangeEvent as GroupChangeModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLoadEvent as LoadModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryLockEvent as LockModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySaveEvent as SaveModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent as SwitchModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventoryUnlockEvent as UnlockModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.ItemRestrictionEvent as RestrictionModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.TemplateApplyEvent as TemplateModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.TemporaryGroupAssignEvent as AssignModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.TemporaryGroupExpireEvent as ExpireModel
import sh.pcx.ashlar.inventories.internal.model.legacy.event.TemporaryGroupRemoveEvent as RemoveModel

/**
 * Fires the API's events. The services fire the plugin's own events (Kotlin types, in this jar's
 * private class loader, so no other plugin can listen to them); each is passed on here as its Java
 * twin, on the same thread at the same moment, and a listener's decision is carried back. Nothing is
 * built for an event nobody listens to.
 */
internal class ApiEvents : Listener {

    /** Called after each group change, as it happens (the broker's playergroup operation). */
    @Volatile
    var onGroupChange: (player: UUID, from: String?, to: String) -> Unit = { _, _, _ -> }

    private val switchRefusals = ConcurrentHashMap<UUID, String>()

    fun register(host: JavaPlugin) = host.server.pluginManager.registerEvents(this, host)

    fun unregister() = HandlerList.unregisterAll(this)

    fun forgetSwitchRefusal(player: UUID) {
        switchRefusals.remove(player)
    }

    /** What a listener said when it cancelled [player]'s last switch, once. */
    fun takeSwitchRefusal(player: UUID): String? = switchRefusals.remove(player)

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onSwitch(e: SwitchModel) {
        switchRefusals.remove(e.player.uniqueId)
        if (!heard(InventorySwitchEvent.getHandlerList())) return
        // The snapshot in the internal event is the last save; listeners are told what is carried now.
        val now = PlayerInventorySnapshot.fromPlayer(e.player, e.fromGroup.name)
        ask(InventorySwitchEvent(e.player, e.fromGroup.toApi(), e.toGroup.toApi(), now.toApi(), reasonOf(e.reason)), e.player) { reason ->
            e.isCancelled = true
            reason?.let { switchRefusals[e.player.uniqueId] = it }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onGroupChange(e: GroupChangeModel) {
        onGroupChange(e.player.uniqueId, e.oldGroup?.name, e.newGroup.name)
        if (!heard(GroupChangeEvent.getHandlerList())) return
        val reason = when (e.reason) {
            GroupChangeModel.ChangeReason.WORLD_CHANGE -> GroupChangeEvent.Reason.WORLD_CHANGE
            GroupChangeModel.ChangeReason.REGION -> GroupChangeEvent.Reason.REGION
            GroupChangeModel.ChangeReason.CONDITION -> GroupChangeEvent.Reason.CONDITION
            GroupChangeModel.ChangeReason.MANUAL -> GroupChangeEvent.Reason.COMMAND
            else -> GroupChangeEvent.Reason.OTHER
        }
        call(GroupChangeEvent(e.player, Optional.ofNullable(e.oldGroup?.toApi()), e.newGroup.toApi(), reason))
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onLoad(e: LoadModel) {
        if (!heard(InventoryLoadEvent.getHandlerList())) return
        val reason = when (e.reason) {
            LoadModel.LoadReason.WORLD_CHANGE -> InventoryLoadEvent.Reason.WORLD_CHANGE
            LoadModel.LoadReason.GAMEMODE_CHANGE -> InventoryLoadEvent.Reason.GAMEMODE_CHANGE
            LoadModel.LoadReason.JOIN -> InventoryLoadEvent.Reason.JOIN
            LoadModel.LoadReason.COMMAND -> InventoryLoadEvent.Reason.COMMAND
            LoadModel.LoadReason.API -> InventoryLoadEvent.Reason.PLUGIN
        }
        ask(InventoryLoadEvent(e.player, e.group.toApi(), e.snapshot.toApi(), reason), e.player) { e.isCancelled = true }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onSave(e: SaveModel) {
        if (heard(InventorySaveEvent.getHandlerList())) call(InventorySaveEvent(e.player, e.group.toApi(), e.snapshot.toApi()))
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onLock(e: LockModel) {
        if (heard(InventoryLockEvent.getHandlerList())) ask(InventoryLockEvent(e.player, e.lock.toApi()), e.player) { e.isCancelled = true }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onUnlock(e: UnlockModel) {
        if (!heard(InventoryUnlockEvent.getHandlerList())) return
        val reason = when (e.reason) {
            UnlockModel.UnlockReason.MANUAL -> InventoryUnlockEvent.Reason.MANUAL
            UnlockModel.UnlockReason.EXPIRED -> InventoryUnlockEvent.Reason.EXPIRED
            UnlockModel.UnlockReason.PLUGIN -> InventoryUnlockEvent.Reason.PLUGIN
        }
        call(InventoryUnlockEvent(e.player, e.lock.toApi(), reason))
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onRestriction(e: RestrictionModel) {
        if (!heard(ItemRestrictionEvent.getHandlerList())) return
        val action = when (e.action) {
            RestrictionAction.ENTERING -> ItemRestrictionEvent.Action.ENTERING
            RestrictionAction.EXITING -> ItemRestrictionEvent.Action.EXITING
        }
        val event = ItemRestrictionEvent(
            e.player, e.group.toApi(), e.item, e.slotIndex, e.pattern, action, ItemRestrictionEvent.Result.valueOf(e.result.name)
        )
        ask(event, e.player) { e.isCancelled = true }
        e.result = when (event.result) {
            ItemRestrictionEvent.Result.ALLOW -> RestrictionResult.ALLOW
            ItemRestrictionEvent.Result.REMOVE -> RestrictionResult.REMOVE
            ItemRestrictionEvent.Result.PREVENT, null -> RestrictionResult.PREVENT
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onTemplate(e: TemplateModel) {
        if (!heard(TemplateApplyEvent.getHandlerList())) return
        val reason = when (e.reason) {
            TemplateApplyTrigger.JOIN -> TemplateApplyEvent.Reason.ENTRY
            TemplateApplyTrigger.FIRST_JOIN -> TemplateApplyEvent.Reason.FIRST_ENTRY
            TemplateApplyTrigger.MANUAL -> TemplateApplyEvent.Reason.MANUAL
            TemplateApplyTrigger.NONE -> TemplateApplyEvent.Reason.OTHER
        }
        val event = TemplateApplyEvent(e.player, e.group.toApi(), e.template.name, reason, e.clearInventoryFirst)
        ask(event, e.player) { e.isCancelled = true }
        e.clearInventoryFirst = event.isClearFirst
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onAssign(e: AssignModel) {
        if (!heard(TemporaryGroupAssignEvent.getHandlerList())) return
        val a = e.assignment
        ask(TemporaryGroupAssignEvent(e.player, a.temporaryGroup, a.originalGroup, a.expiresAt, a.assignedBy), e.player) { e.isCancelled = true }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onExpire(e: ExpireModel) {
        if (!heard(TemporaryGroupExpireEvent.getHandlerList())) return
        ask(TemporaryGroupExpireEvent(e.player, e.temporaryGroup, e.originalGroup, e.assignedBy), e.player) { e.isCancelled = true }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRemove(e: RemoveModel) {
        if (!heard(TemporaryGroupRemoveEvent.getHandlerList())) return
        val reason = when (e.reason) {
            RemoveModel.RemovalReason.EXPIRED -> TemporaryGroupRemoveEvent.Reason.EXPIRED
            RemoveModel.RemovalReason.MANUAL -> TemporaryGroupRemoveEvent.Reason.MANUAL
            RemoveModel.RemovalReason.API -> TemporaryGroupRemoveEvent.Reason.PLUGIN
            else -> TemporaryGroupRemoveEvent.Reason.OTHER
        }
        call(TemporaryGroupRemoveEvent(e.playerUuid, e.temporaryGroup, e.originalGroup, reason))
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDupe(e: DupeModel) {
        if (!heard(DupeDetectionEvent.getHandlerList())) return
        val type = when (e.detectionType) {
            DupeDetectionType.RAPID_SWITCH -> DupeDetectionEvent.Type.RAPID_SWITCH
            DupeDetectionType.ITEM_ANOMALY -> DupeDetectionEvent.Type.ITEM_ANOMALY
            DupeDetectionType.TIMING_ANOMALY -> DupeDetectionEvent.Type.TIMING_ANOMALY
        }
        val severity = when (e.severity) {
            DupeSeverity.LOW -> DupeDetectionEvent.Severity.LOW
            DupeSeverity.MEDIUM -> DupeDetectionEvent.Severity.MEDIUM
            DupeSeverity.HIGH -> DupeDetectionEvent.Severity.HIGH
        }
        ask(DupeDetectionEvent(e.player, type, severity, e.details), e.player) { e.isCancelled = true }
    }

    private fun reasonOf(reason: SwitchModel.SwitchReason): InventorySwitchEvent.Reason = when (reason) {
        SwitchModel.SwitchReason.WORLD_CHANGE -> InventorySwitchEvent.Reason.WORLD_CHANGE
        SwitchModel.SwitchReason.REGION -> InventorySwitchEvent.Reason.REGION
        SwitchModel.SwitchReason.CONDITION -> InventorySwitchEvent.Reason.CONDITION
        SwitchModel.SwitchReason.COMMAND -> InventorySwitchEvent.Reason.COMMAND
        SwitchModel.SwitchReason.API, SwitchModel.SwitchReason.PLUGIN -> InventorySwitchEvent.Reason.PLUGIN
        SwitchModel.SwitchReason.GAMEMODE_CHANGE -> InventorySwitchEvent.Reason.OTHER
    }

    private fun heard(listeners: HandlerList) = listeners.registeredListeners.isNotEmpty()

    private fun call(event: org.bukkit.event.Event) = Bukkit.getPluginManager().callEvent(event)

    private inline fun ask(event: CancellableInventoriesPlayerEvent, player: Player, refused: (String?) -> Unit) {
        call(event)
        if (!event.isCancelled) return
        val reason = event.cancelReason.orElse(null)
        Logging.debug { "A plugin refused ${event.eventName} of ${player.name}" + (reason?.let { ": $it" } ?: "") }
        refused(reason)
    }
}
