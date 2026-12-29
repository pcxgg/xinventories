package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `startup` in config.yml. */
data class StartupSection(
    @Comment("Show the ASCII art banner on startup")
    @Default("true")
    val showBanner: Boolean,

    @Comment("Show plugin statistics (storage type, groups, sync status) on startup")
    @Default("true")
    val showStats: Boolean,
)
