package sh.pcx.ashlar.inventories.internal.util

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TextReplacementConfig
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.potion.PotionEffectType
import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import sh.pcx.ashlar.inventories.internal.model.ComparisonOperator
import sh.pcx.ashlar.inventories.internal.model.LockScope
import sh.pcx.ashlar.inventories.internal.model.SlotMode
import sh.pcx.ashlar.inventories.internal.service.BulkOperationType
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * The words menus show for the plugin's own values (audit actions, gamemodes, lock scopes, shared
 * slot modes, ...) from the messages files (`label-*`), instead of the names they have in the code
 * ("ADMIN_EDIT", "SURVIVAL"); and Minecraft's own name for an item, in the viewer's language.
 */
object Labels {

    fun auditAction(messages: MessageService, action: AuditAction): String = messages.getRaw(
        when (action) {
            AuditAction.INVENTORY_SAVE -> "label-action-inventory-save"
            AuditAction.INVENTORY_LOAD -> "label-action-inventory-load"
            AuditAction.INVENTORY_CLEAR -> "label-action-inventory-clear"
            AuditAction.ITEM_ADD -> "label-action-item-add"
            AuditAction.ITEM_REMOVE -> "label-action-item-remove"
            AuditAction.ITEM_MODIFY -> "label-action-item-modify"
            AuditAction.VERSION_RESTORE -> "label-action-version-restore"
            AuditAction.DEATH_RESTORE -> "label-action-death-restore"
            AuditAction.TEMPLATE_APPLY -> "label-action-template-apply"
            AuditAction.BULK_OPERATION -> "label-action-bulk-operation"
            AuditAction.BULK_CLEAR -> "label-action-bulk-clear"
            AuditAction.BULK_EXPORT -> "label-action-bulk-export"
            AuditAction.BULK_RESET_STATS -> "label-action-bulk-reset-stats"
            AuditAction.LOCK_APPLY -> "label-action-lock-apply"
            AuditAction.LOCK_REMOVE -> "label-action-lock-remove"
            AuditAction.ADMIN_EDIT -> "label-action-admin-edit"
            AuditAction.ADMIN_VIEW -> "label-action-admin-view"
            AuditAction.GROUP_CHANGE -> "label-action-group-change"
        }
    )

    /**
     * Who an audit entry names as actor or target: a player's name as stored, the server itself
     * ("SYSTEM"), the console ("CONSOLE") or every player of a group ("BULK") in words.
     */
    fun auditName(messages: MessageService, name: String): String = when (name) {
        AuditEntry.SYSTEM_NAME -> messages.getRaw("label-actor-system")
        AuditEntry.CONSOLE_NAME -> messages.getRaw("label-actor-console")
        AuditEntry.BULK_NAME -> messages.getRaw("label-target-bulk")
        else -> name
    }

    fun gameMode(messages: MessageService, mode: GameMode): String = messages.getRaw(
        when (mode) {
            GameMode.SURVIVAL -> "label-gamemode-survival"
            GameMode.CREATIVE -> "label-gamemode-creative"
            GameMode.ADVENTURE -> "label-gamemode-adventure"
            GameMode.SPECTATOR -> "label-gamemode-spectator"
        }
    )

    fun lockScope(messages: MessageService, scope: LockScope): String = messages.getRaw(
        when (scope) {
            LockScope.ALL -> "label-lock-scope-all"
            LockScope.GROUP -> "label-lock-scope-group"
            LockScope.SLOTS -> "label-lock-scope-slots"
        }
    )

    fun slotMode(messages: MessageService, mode: SlotMode): String = messages.getRaw(
        when (mode) {
            SlotMode.PRESERVE -> "label-slot-mode-preserve"
            SlotMode.LOCK -> "label-slot-mode-lock"
            SlotMode.SYNC -> "label-slot-mode-sync"
        }
    )

    fun operator(messages: MessageService, operator: ComparisonOperator): String = messages.getRaw(
        when (operator) {
            ComparisonOperator.EQUALS -> "label-operator-equals"
            ComparisonOperator.NOT_EQUALS -> "label-operator-not-equals"
            ComparisonOperator.GREATER_THAN -> "label-operator-greater-than"
            ComparisonOperator.LESS_THAN -> "label-operator-less-than"
            ComparisonOperator.GREATER_OR_EQUAL -> "label-operator-greater-or-equal"
            ComparisonOperator.LESS_OR_EQUAL -> "label-operator-less-or-equal"
            ComparisonOperator.CONTAINS -> "label-operator-contains"
        }
    )

    fun bulkOperation(messages: MessageService, type: BulkOperationType): String = messages.getRaw(
        when (type) {
            BulkOperationType.CLEAR -> "label-bulk-clear"
            BulkOperationType.APPLY_TEMPLATE -> "label-bulk-apply-template"
            BulkOperationType.RESET_STATS -> "label-bulk-reset-stats"
            BulkOperationType.EXPORT -> "label-bulk-export"
        }
    )

    /** Minecraft's name for [material], which the client shows in its own language ("Ender Pearl"). */
    @Suppress("DEPRECATION") // getTranslationKey: the form every supported server has
    fun itemName(material: Material): Component = Component.translatable(material.translationKey)

    /** Minecraft's name for a potion effect, in the viewer's language ("Speed"). */
    @Suppress("DEPRECATION")
    fun effectName(type: PotionEffectType): Component = Component.translatable(type.translationKey)

    /** [text] with every [token] in it replaced by [name]. */
    fun withName(text: Component, token: String, name: Component): Component = text.replaceText(
        TextReplacementConfig.builder().matchLiteral(token).replacement(name).build()
    )

    /**
     * [text] with every [token] in it (a placeholder left in the text, such as `{item}`) replaced by
     * Minecraft's name for [material] (see [itemName]), or by [empty] when there is no item.
     * Message placeholders are plain text, which cannot carry a translated name.
     */
    fun withItem(text: Component, material: Material?, empty: String, token: String = "{item}"): Component = text.replaceText(
        TextReplacementConfig.builder().matchLiteral(token)
            .replacement(if (material == null || material.isAir) Component.text(empty) else itemName(material))
            .build()
    )
}
