package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `player` in config.yml. */
data class PlayerSection(
    @Comment("Core player state")
    @Default("true")
    val saveHealth: Boolean,

    @Default("true")
    val saveHunger: Boolean,

    @Default("true")
    val saveSaturation: Boolean,

    @Default("true")
    val saveExhaustion: Boolean,

    @Default("true")
    val saveExperience: Boolean,

    @Default("true")
    val savePotionEffects: Boolean,

    @Default("true")
    val saveEnderChest: Boolean,

    @Default("true")
    val saveInventory: Boolean,

    @Default("false")
    val saveGamemode: Boolean,

    @Comment("Flight state")
    @Default("true")
    val saveFlying: Boolean,

    @Default("true")
    val saveAllowFlight: Boolean,

    @Comment("Environmental state")
    @Default("true")
    val saveFallDistance: Boolean,

    @Default("true")
    val saveFireTicks: Boolean,

    @Default("true")
    val saveMaximumAir: Boolean,

    @Default("true")
    val saveRemainingAir: Boolean,

    @Comment("Display (opt-in - may conflict with other plugins)")
    @Default("false")
    val saveDisplayName: Boolean,

    @Comment("Advanced (opt-in - can be performance intensive)")
    @Default("false")
    val saveStatistics: Boolean,

    @Default("false")
    val saveAdvancements: Boolean,

    @Default("false")
    val saveRecipes: Boolean,
)
