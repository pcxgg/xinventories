package sh.pcx.ashlar.inventories.internal.webhook

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.WebhookConfig
import sh.pcx.ashlar.inventories.internal.model.AuditEntry
import sh.pcx.ashlar.inventories.internal.service.DupeDetection

/**
 * Turns audit entries and anti-dupe detections into Discord messages (`webhooks` in config.yml).
 * Reads the settings on every call, so /ashinv reload applies at once. Any thread; never blocks.
 */
class WebhookService(
    private val plugin: PluginContext,
    private val webhook: DiscordWebhook = DiscordWebhook()
) {
    private val config: WebhookConfig get() = plugin.configManager.mainConfig.webhooks

    /** Sends [entry] if its action is one webhooks.audit sends. */
    fun audit(entry: AuditEntry) {
        val config = config
        if (!config.active || !config.audit.sends(entry.action)) return
        webhook.send(
            config, "audit", config.audit.template,
            mapOf(
                "action" to entry.action.name,
                "action_text" to entry.action.displayName,
                "actor" to entry.actorName,
                "target" to entry.targetName,
                "uuid" to entry.target.toString(),
                "group" to (entry.group ?: "-"),
                "in_group" to (entry.group?.let { " in $it" } ?: ""),
                "details" to (entry.details ?: ""),
                "server" to server(config, entry.serverId)
            )
        )
    }

    /** Sends [detection] if it is at least webhooks.dupe.min-severity. */
    fun dupe(detection: DupeDetection) {
        val config = config
        if (!config.active || !config.dupe.sends(detection.severity)) return
        webhook.send(
            config, "dupe", config.dupe.template,
            mapOf(
                "player" to detection.playerName,
                "uuid" to detection.player.toString(),
                "type" to detection.type.name,
                "severity" to detection.severity.name,
                "details" to detection.details,
                "server" to server(config, null)
            )
        )
    }

    private fun server(config: WebhookConfig, fromEntry: String?): String =
        config.serverName.ifBlank { fromEntry ?: plugin.configManager.mainConfig.sync.serverId }

    /** Sends what is still queued (for up to two seconds). */
    fun shutdown() = webhook.close()
}
