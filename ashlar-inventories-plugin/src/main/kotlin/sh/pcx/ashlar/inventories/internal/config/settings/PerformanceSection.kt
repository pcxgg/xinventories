package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `performance` in config.yml. */
data class PerformanceSection(
    @Comment("Players a bulk operation (/ashinv bulk, the bulk menu) processes before it pauses for the server")
    @Default("100")
    val batchSize: Int,

    @Comment("Async thread pool size")
    @Default("4")
    val threadPoolSize: Int,

    @Comment(
        "No longer used (since 1.3.0): world changes are handled in the event itself so no tick is",
        "left in which items could be moved before the switch starts.",
    )
    @Default("1")
    val saveDelayTicks: Int,
)
