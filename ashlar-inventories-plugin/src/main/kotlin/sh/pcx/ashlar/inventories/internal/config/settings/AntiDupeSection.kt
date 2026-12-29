package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.OneOf

/** `anti-dupe` in config.yml. */
data class AntiDupeSection(
    @Comment("Enable anti-dupe detection")
    @Default("true")
    val enabled: Boolean,

    @Comment(
        "Sensitivity level: LOW, MEDIUM, HIGH",
        "LOW: Only obvious dupes, minimal false positives",
        "MEDIUM: Balanced detection (recommended)",
        "HIGH: Aggressive detection, may have false positives",
    )
    @Default("MEDIUM") @OneOf("LOW", "MEDIUM", "HIGH")
    val sensitivity: String,

    @Comment(
        "Minimum milliseconds between group switches the player's own movement causes (faster is",
        "suspicious). Switches by commands, the API or plugins are not checked, and stored inventories",
        "changed by staff (editor, bulk operations, imports, merges) are not compared on return.",
    )
    @Default("500")
    val minSwitchIntervalMs: Long,

    @Comment(
        "Block item drops, pickups, clicks and use for a player after a high-severity detection,",
        "until they log out",
    )
    @Default("false")
    val freezeOnDetection: Boolean,

    @Comment("Notify online admins when dupe is detected")
    @Default("true")
    val notifyAdmins: Boolean,

    @Comment("Log all detections to console")
    @Default("true")
    val logDetections: Boolean,
)
