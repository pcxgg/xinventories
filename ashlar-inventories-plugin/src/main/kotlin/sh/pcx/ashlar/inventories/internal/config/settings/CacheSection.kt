package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `cache` in config.yml. */
data class CacheSection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Maximum entries in cache")
    @Default("1000")
    val maxSize: Int,

    @Comment("Time-to-live in minutes (0 = never expire)")
    @Default("30")
    val ttlMinutes: Int,

    @Comment("Write-behind delay in seconds (batch writes)")
    @Default("5")
    val writeBehindSeconds: Int,
)
