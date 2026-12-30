package sh.pcx.ashlar.inventories.internal.model

import java.time.Instant
import java.util.UUID

/**
 * Represents a preset inventory template that can be applied to players.
 *
 * Templates store complete inventory state including items, armor, experience,
 * health, hunger, and potion effects. They can be applied automatically when
 * players enter groups or manually via commands.
 */
data class InventoryTemplate(
    /**
     * Unique identifier for the template.
     */
    val name: String,

    /**
     * Human-readable display name for the template.
     */
    val displayName: String? = null,

    /**
     * Description of what this template contains/is for.
     */
    val description: String? = null,

    /**
     * The inventory data to apply.
     */
    val inventory: PlayerData,

    /**
     * When this template was created.
     */
    val createdAt: Instant = Instant.now(),

    /**
     * UUID of the player who created this template, or null if system-created.
     */
    val createdBy: UUID? = null
) {

    /**
     * Gets the effective display name (displayName or name).
     */
    fun getEffectiveDisplayName(): String = displayName ?: name

    companion object {
        /**
         * Creates an empty template with default values.
         */
        fun empty(name: String): InventoryTemplate {
            return InventoryTemplate(
                name = name,
                inventory = PlayerData.empty(
                    uuid = UUID.fromString("00000000-0000-0000-0000-000000000000"),
                    playerName = "template",
                    group = "template",
                    gameMode = org.bukkit.GameMode.SURVIVAL
                )
            )
        }

        /**
         * Creates a template from a player's current inventory state.
         */
        fun fromPlayer(
            name: String,
            player: org.bukkit.entity.Player,
            createdBy: UUID? = null,
            displayName: String? = null,
            description: String? = null
        ): InventoryTemplate {
            return InventoryTemplate(
                name = name,
                displayName = displayName,
                description = description,
                inventory = PlayerData.fromPlayer(player, "template"),
                createdAt = Instant.now(),
                createdBy = createdBy
            )
        }
    }
}
