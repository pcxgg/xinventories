package sh.pcx.ashlar.inventories.internal.model

/**
 * Represents player advancement/achievement progress for per-group tracking.
 *
 * Advancements are stored as a set of advancement keys (NamespacedKey strings).
 * Only completed advancements are stored.
 *
 * Examples:
 * - "minecraft:story/mine_stone"
 * - "minecraft:nether/return_to_sender"
 * - "minecraft:adventure/kill_a_mob"
 */
data class PlayerAdvancements(
    /**
     * Set of completed advancement keys (NamespacedKey format).
     */
    val completedAdvancements: Set<String> = emptySet()
) {

    /**
     * Checks if a specific advancement is completed.
     *
     * @param advancementKey The advancement key (e.g., "minecraft:story/mine_stone")
     * @return True if the advancement is completed
     */
    fun isCompleted(advancementKey: String): Boolean = completedAdvancements.contains(advancementKey)

    /**
     * Checks if this contains any advancements.
     */
    fun isEmpty(): Boolean = completedAdvancements.isEmpty()

    /**
     * Checks if this contains advancements.
     */
    fun isNotEmpty(): Boolean = completedAdvancements.isNotEmpty()

    /**
     * Returns the number of completed advancements.
     */
    val size: Int get() = completedAdvancements.size

    companion object {
        /**
         * Creates an empty PlayerAdvancements instance.
         */
        fun empty(): PlayerAdvancements = PlayerAdvancements()
    }
}
