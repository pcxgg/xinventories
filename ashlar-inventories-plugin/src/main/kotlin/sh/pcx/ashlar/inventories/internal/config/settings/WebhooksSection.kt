package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.OneOf
import sh.pcx.mortar.config.Secret

/** `webhooks` in config.yml. */
data class WebhooksSection(
    @Default("false")
    val enabled: Boolean,

    @Comment("Server settings > Integrations > Webhooks > Copy Webhook URL.")
    @Secret @Default("")
    val url: String,

    @Comment("Name and avatar the messages are posted with. Empty = the webhook's own.")
    @Default("Ashlar Inventories")
    val username: String,

    @Default("")
    val avatarUrl: String,

    @Comment("What {server} stands for in the messages. Empty = sync.server-id.")
    @Default("")
    val serverName: String,

    @Comment(
        "At most this many messages in any minute (1-120); more are dropped, and the next message",
        "that is sent says how many.",
    )
    @Default("20")
    val maxPerMinute: Int,

    @Comment(
        "Audit entries (needs audit.enabled). Placeholders: {action}, {action_text}, {actor}, {target},",
        "{uuid}, {group}, {in_group}, {details}, {server}. Colours: \"#RRGGBB\".",
    )
    val audit: WebhooksAuditSection,

    @Comment(
        "Anti-dupe detections (needs anti-dupe.enabled). Placeholders: {player}, {uuid}, {type},",
        "{severity}, {details}, {server}.",
    )
    val dupe: WebhooksDupeSection,
)

/** `webhooks.dupe` in config.yml. */
data class WebhooksDupeSection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Lowest severity sent: LOW, MEDIUM or HIGH")
    @Default("MEDIUM") @OneOf("LOW", "MEDIUM", "HIGH")
    val minSeverity: String,

    @Default("Possible dupe: {player}")
    val title: String,

    @Default("**{player}** triggered **{type}** ({severity}) on {server}.\n{details}")
    val description: String,

    @Default("#E74C3C")
    val color: String,
)

/** `webhooks.audit` in config.yml. */
data class WebhooksAuditSection(
    @Default("true")
    val enabled: Boolean,

    @Comment(
        "Audit actions to send, e.g. [INVENTORY_CLEAR, ADMIN_EDIT, DEATH_RESTORE]. Empty = the",
        "destructive ones (INVENTORY_CLEAR, ITEM_REMOVE, BULK_OPERATION, BULK_CLEAR, BULK_RESET_STATS).",
    )
    val actions: List<String>,

    @Default("{action}: {target}")
    val title: String,

    @Default("**{actor}** {action_text} **{target}**{in_group}\n{details}")
    val description: String,

    @Default("#E67E22")
    val color: String,
)
