package sh.pcx.ashlar.inventories.internal.config.settings

import sh.pcx.mortar.config.Comment
import sh.pcx.mortar.config.Default
import sh.pcx.mortar.config.OneOf
import sh.pcx.mortar.config.Renamed

/** `items` in config.yml: how items are stored (`storage.item-format` and its switch until 1.3.1). */
data class ItemsSection(
    @Comment(
        "How items are stored (every storage type):",
        "  bukkit       Bukkit's serialization, as every release before 1.3.0. Works on Spigot and Paper.",
        "  paper-bytes  Paper's own item format (ItemStack.serializeAsBytes), compressed. Smaller, and",
        "               upgraded by the server when Minecraft changes items. Paper and Folia only: on",
        "               Spigot this setting falls back to bukkit, and records already stored in it cannot",
        "               be read there (they are left untouched, not emptied). Convert them back on a",
        "               Paper server with /ashinv itemformat migrate bukkit before moving to Spigot.",
        "Each record says which format it is in, so both are read side by side; new saves use this one.",
    )
    @Default("bukkit") @OneOf("bukkit", "paper-bytes") @Renamed(from = "storage.item-format", since = 5)
    val format: String,

    @Comment(
        "After format changed: convert the stored records once at the next start, after copying them",
        "(backups/item-format-<time>/ for yaml and sqlite, a <prefix>player_data_bak_<time> table for the",
        "database servers). Can also be done any time with /ashinv itemformat migrate.",
    )
    @Default("true") @Renamed(from = "storage.migrate-item-format", since = 5)
    val migrate: Boolean,
)
