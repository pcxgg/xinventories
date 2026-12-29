package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `locking` in config.yml. */
data class LockingSection(
    @Default("true")
    val enabled: Boolean,

    @Comment("Message shown when locked player tries to modify inventory")
    @Default("<red>Your inventory is currently locked.")
    val defaultMessage: String,

    @Comment(
        "Allow players with ashlar.inventories.lock.bypass (nobody by default, operators included) to",
        "modify locked inventories",
    )
    @Default("true")
    val allowAdminBypass: Boolean,
)
