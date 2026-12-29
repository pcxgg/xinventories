package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.internal.model.AuditAction
import sh.pcx.ashlar.inventories.internal.service.DupeSeverity
import java.net.URI
import java.util.Locale

/**
 * The `webhooks` section of config.yml: Discord messages for audit events and anti-dupe
 * detections. Off by default, so a fresh install never posts anywhere.
 *
 * @property url the Discord webhook URL; blank (or not an http(s) URL) switches webhooks off
 * @property username name the messages are posted under, blank for the webhook's own
 * @property avatarUrl avatar the messages are posted with, blank for the webhook's own
 * @property serverName what `{server}` stands for; blank uses sync.server-id
 * @property maxPerMinute messages sent in any minute; the rest are dropped and counted
 */
data class WebhookConfig(
    val enabled: Boolean = false,
    val url: String = "",
    val username: String = "Ashlar Inventories",
    val avatarUrl: String = "",
    val serverName: String = "",
    val maxPerMinute: Int = 20,
    val audit: AuditWebhook = AuditWebhook(),
    val dupe: DupeWebhook = DupeWebhook()
) {
    /** Whether anything can be sent at all. */
    val active: Boolean get() = enabled && url.isNotBlank()

    /** One embed: placeholders are written `{name}` and filled with Discord-escaped values. */
    data class Template(val title: String, val description: String, val color: Int)

    /**
     * Audit entries (needs audit.enabled). [actions] empty sends the destructive actions (clears,
     * bulk clears, bulk operations, stat resets).
     */
    data class AuditWebhook(
        val enabled: Boolean = true,
        val actions: Set<AuditAction> = emptySet(),
        val template: Template = Template(
            "{action}: {target}",
            "**{actor}** {action_text} **{target}**{in_group}\n{details}",
            0xE67E22
        )
    ) {
        fun sends(action: AuditAction): Boolean =
            enabled && if (actions.isEmpty()) action.isDestructive else action in actions
    }

    /** Anti-dupe detections of at least [minSeverity] (needs anti-dupe.enabled). */
    data class DupeWebhook(
        val enabled: Boolean = true,
        val minSeverity: DupeSeverity = DupeSeverity.MEDIUM,
        val template: Template = Template(
            "Possible dupe: {player}",
            "**{player}** triggered **{type}** ({severity}) on {server}.\n{details}",
            0xE74C3C
        )
    ) {
        fun sends(severity: DupeSeverity): Boolean = enabled && severity >= minSeverity
    }

    companion object {
        /** An http(s) URL with a host. */
        fun isValidUrl(url: String): Boolean = try {
            val uri = URI.create(url)
            val scheme = uri.scheme?.lowercase(Locale.ROOT)
            (scheme == "https" || scheme == "http") && uri.host != null
        } catch (e: IllegalArgumentException) {
            false
        }

        /** "#RRGGBB", "RRGGBB" or a decimal number; null when it is none of those. */
        fun parseColor(text: String): Int? {
            val t = text.trim()
            val value = when {
                t.startsWith("#") -> t.substring(1).toIntOrNull(16)
                t.length == 6 && !t.all { it.isDigit() } -> t.toIntOrNull(16)
                else -> t.toIntOrNull()
            }
            return value?.takeIf { it in 0..0xFFFFFF }
        }
    }
}
