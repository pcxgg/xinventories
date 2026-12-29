package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `audit` in config.yml. */
data class AuditSection(
    @Comment("Enable audit logging")
    @Default("true")
    val enabled: Boolean,

    @Comment("Number of days to keep audit entries")
    @Default("30")
    val retentionDays: Int,

    @Comment("Log when admins view player inventories (can generate many entries)")
    @Default("false")
    val logViews: Boolean,

    @Comment(
        "Log inventory saves and loads (joins, world and gamemode changes, quits). Off by default: on a",
        "busy server they are most of the log. Clears, locks, unlocks, group changes, template",
        "applications, restores, staff edits and bulk operations are always logged while audit is enabled.",
    )
    @Default("false")
    val logSaves: Boolean,
)
