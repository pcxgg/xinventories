package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `group-checks` in config.yml. */
data class GroupChecksSection(
    @Comment(
        "Switch players into and out of groups bound to WorldGuard regions (groups.yml \"regions\") as",
        "they cross region borders. Needs WorldGuard; without it region groups never match.",
    )
    @Default("true")
    val regions: Boolean,

    @Comment(
        "How long (ticks, 20 = 1 second) a player must stay on the new side of a region border before",
        "their group is checked. Stepping back and forth over a border within this time switches nothing.",
    )
    @Default("10")
    val regionDebounceTicks: Int,

    @Comment(
        "Check every online player's conditional groups (permission, schedule, cron, placeholder) this",
        "often, in seconds, and switch them when the result changed. 0 = only on join and world change.",
    )
    @Default("0")
    val conditionRecheckSeconds: Int,
)
