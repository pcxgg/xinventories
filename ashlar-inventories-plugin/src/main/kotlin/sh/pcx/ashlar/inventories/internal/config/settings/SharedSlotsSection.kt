package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default

/** `shared-slots` in config.yml. */
data class SharedSlotsSection(
    @Default("true")
    val enabled: Boolean,

    @Comment(
        "The slots, for example:",
        "slots:",
        "  - slot: 8                    # Hotbar slot 9 (0-indexed)",
        "    mode: PRESERVE             # PRESERVE, LOCK, SYNC",
        "    item:                      # Optional: enforce a specific item",
        "      type: COMPASS",
        "      display-name: \"&6Server Menu\"",
        "  - slots: [36, 37, 38, 39]    # All armor slots",
        "    mode: PRESERVE",
    )
    val slots: List<SharedSlotEntrySection>,
)

/** One entry of `shared-slots.slots`: a slot or a list of slots. */
data class SharedSlotEntrySection(
    @Default("-1")
    val slot: Int,

    val slots: List<Int>,

    @Default("PRESERVE")
    val mode: String,

    val item: SharedSlotItemSection?,
)

/** The item a shared slot enforces. */
data class SharedSlotItemSection(
    @Default("")
    val type: String,

    @Default("1")
    val amount: Int,

    @Default("")
    val displayName: String,

    val lore: List<String>,
)
