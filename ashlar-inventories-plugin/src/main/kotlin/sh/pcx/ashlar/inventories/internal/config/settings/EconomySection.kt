package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `economy` in config.yml. */
data class EconomySection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Whether to separate balances by group")
    @Default("true")
    val separateByGroup: Boolean,
)
