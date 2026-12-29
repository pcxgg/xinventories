package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `self-service` in config.yml. */
data class SelfServiceSection(
    @Comment(
        "/ashinv mine view <group>: look at what you have stored in another group, in a menu nothing can",
        "be taken out of. Not in creative mode.",
    )
    val view: SelfServiceViewSection,

    @Comment(
        "/ashinv mine death: get back what you dropped at your last death and nobody picked up (items",
        "that despawned, burned or fell out of the world). Only in the group you died in, only your last",
        "death since the server started, and only for players who had the permission when they died.",
        "Once restored, your dropped items still lying around vanish when picked up, so nothing is",
        "duplicated.",
    )
    val deathRestore: SelfServiceDeathRestoreSection,
)

/** `self-service.death-restore` in config.yml. */
data class SelfServiceDeathRestoreSection(
    @Default("false")
    val enabled: Boolean,

    @Comment("Seconds between two restores of one player")
    @Default("600")
    val cooldownSeconds: Long,

    @Comment("Seconds after the death during which it can be restored")
    @Default("600")
    val maxAgeSeconds: Long,

    @Comment("Money a restore costs (Vault and an economy plugin needed when above 0)")
    @Default("0.0")
    val cost: Double,
)

/** `self-service.view` in config.yml. */
data class SelfServiceViewSection(
    @Default("false")
    val enabled: Boolean,
)
