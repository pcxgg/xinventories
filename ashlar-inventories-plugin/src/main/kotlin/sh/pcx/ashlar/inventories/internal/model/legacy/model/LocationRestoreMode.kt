package sh.pcx.ashlar.inventories.internal.model.legacy.model

/**
 * When a group's remembered location is restored as a player enters the group by changing world.
 *
 * A restore never replaces a destination the player chose: it only happens on a world change, never
 * on join, a gamemode change or a respawn.
 */
enum class LocationRestoreMode {
    /** Never: the player stays where the teleport put them. */
    NEVER,

    /**
     * Only when the teleport that caused the switch put the player at the destination world's spawn
     * point (a plain "go to that world"); a targeted teleport, a portal or a respawn is left alone.
     */
    AT_SPAWN,

    /** On every world change into the group, replacing where the teleport put the player. */
    ALWAYS;

    companion object {
        /** Parses a config value ("never", "at-spawn", "always"); null when it is none of them. */
        fun parse(value: String?): LocationRestoreMode? {
            val normalised = value?.trim()?.uppercase()?.replace('-', '_') ?: return null
            return entries.firstOrNull { it.name == normalised }
                ?: if (normalised == "TRUE") ALWAYS else if (normalised == "FALSE") NEVER else null
        }
    }
}
