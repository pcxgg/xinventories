package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `expiration` in config.yml. */
data class ExpirationSection(
    @Default("false")
    val enabled: Boolean,

    @Comment("Days without playing after which a player's data is deleted")
    @Default("90")
    val inactivityDays: Int,

    @Comment("Players with this permission are never deleted")
    @Default("ashlar.inventories.expiration.exempt")
    val excludePermission: String,

    @Comment("Make a backup before deleting")
    @Default("true")
    val backupBeforeDelete: Boolean,

    @Comment(
        "When the automatic cleanup runs (cron: minute hour day-of-month month day-of-week);",
        "this is Sundays at 04:00",
    )
    @Default("0 4 * * 0")
    val schedule: String,

    @Comment("UUIDs of players whose data never expires; /ashinv expiration exclude|unexclude edits this list")
    val excludedPlayers: List<String>,
)
