package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `features` in config.yml. */
data class FeaturesSection(
    @Comment("Separate inventories per gamemode within groups")
    @Default("true")
    val separateGamemodeInventories: Boolean,

    @Comment("Save inventory when changing worlds")
    @Default("true")
    val saveOnWorldChange: Boolean,

    @Comment("Save inventory when changing gamemodes")
    @Default("true")
    val saveOnGamemodeChange: Boolean,

    @Comment("Use async saving (recommended)")
    @Default("true")
    val asyncSaving: Boolean,

    @Comment(
        "Clear the stored inventory of the group a player dies in, in every group. With false, a",
        "group can still turn it on for itself (clear-on-death in groups.yml).",
    )
    @Default("false")
    val clearOnDeath: Boolean,

    @Comment("Notify admins of critical errors")
    @Default("true")
    val adminNotifications: Boolean,
)
