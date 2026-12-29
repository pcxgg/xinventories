package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `death-recovery` in config.yml. */
data class DeathRecoverySection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Maximum deaths stored per player")
    @Default("5")
    val maxDeathsPerPlayer: Int,

    @Comment("Auto-delete deaths older than this (days)")
    @Default("3")
    val retentionDays: Int,

    @Comment("Store additional death context")
    @Default("true")
    val storeLocation: Boolean,

    @Default("true")
    val storeDeathCause: Boolean,

    @Default("true")
    val storeKiller: Boolean,
)
