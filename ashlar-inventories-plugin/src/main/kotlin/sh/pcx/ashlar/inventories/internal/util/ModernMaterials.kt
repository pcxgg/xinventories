package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.Material

/**
 * Every [Material] except the `LEGACY_*` ones (pre-1.13 names kept for old plugins). Asking a
 * legacy material anything (`isItem`, `isBlock`), or making an item of one, makes the server load
 * its legacy material support, which it reports as "Initializing Legacy Material Support. Unless
 * you have legacy plugins and/or data this is a bug!". Lists of materials (menus, tab completion,
 * statistics) take them from here. Read by name, so it does not call the deprecated isLegacy.
 */
val modernMaterials: List<Material> by lazy {
    Material.entries.filter { !it.name.startsWith(LEGACY_PREFIX) }
}

private const val LEGACY_PREFIX = "LEGACY_"
