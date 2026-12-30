package sh.pcx.ashlar.inventories.internal.integration

import sh.pcx.ashlar.inventories.internal.model.PlaceholderCondition
import sh.pcx.ashlar.inventories.internal.util.Logging
import org.bukkit.entity.Player
import sh.pcx.mortar.integrations.placeholders.Placeholders

/**
 * Other plugins' placeholders in group conditions (groups.yml), through Mortar: a value is plain
 * text, without colour codes or control characters. Without PlaceholderAPI no such condition is met.
 */
class PlaceholderAPIIntegration(
    private val find: () -> Placeholders = { Placeholders.find { Logging.warning(it) } }
) {
    @Volatile
    private var placeholders = find()

    init {
        reportAvailability()
    }

    /** Looks for PlaceholderAPI again (on /ashinv reload). */
    fun checkAvailability() {
        placeholders = find()
        reportAvailability()
    }

    private fun reportAvailability() {
        Logging.debug { "Placeholder conditions ${if (isAvailable()) "enabled" else "disabled: no PlaceholderAPI"}" }
    }

    /**
     * Returns whether PlaceholderAPI is available.
     */
    fun isAvailable(): Boolean = placeholders.available()

    /**
     * Evaluates a placeholder condition for a player, on their thread.
     *
     * @return true if the condition is met; false when it is not, when PlaceholderAPI is missing or
     * a placeholder in it is unknown
     */
    fun evaluateCondition(player: Player, condition: PlaceholderCondition): Boolean {
        val actualValue = getPlaceholderValue(player, condition.placeholder)
        if (actualValue == null) {
            Logging.debug { "Placeholder ${condition.placeholder} not resolved for ${player.name}" }
            return false
        }
        return try {
            condition.evaluate(actualValue).also {
                Logging.debug { "Placeholder condition: ${condition.toDisplayString()} | actual='$actualValue' | result=$it" }
            }
        } catch (e: RuntimeException) {
            Logging.debug { "Failed to evaluate placeholder condition: ${e.message}" }
            false
        }
    }

    /**
     * Evaluates multiple placeholder conditions for a player.
     *
     * @param player The player to evaluate conditions for
     * @param conditions The list of conditions to evaluate
     * @param requireAll If true, all conditions must be met; if false, any condition suffices
     * @return true if conditions are satisfied according to requireAll logic
     */
    fun evaluateConditions(
        player: Player,
        conditions: List<PlaceholderCondition>,
        requireAll: Boolean = true
    ): Boolean {
        if (conditions.isEmpty()) return true
        if (!isAvailable()) return false

        return if (requireAll) {
            conditions.all { evaluateCondition(player, it) }
        } else {
            conditions.any { evaluateCondition(player, it) }
        }
    }

    /**
     * Gets the raw value of a placeholder for a player.
     *
     * @param player The player to get the placeholder value for
     * @param placeholder The placeholder string
     * @return The resolved value or null if unavailable/unresolved
     */
    fun getPlaceholderValue(player: Player, placeholder: String): String? {
        if (!isAvailable() || !TOKEN.containsMatchIn(placeholder)) return null
        return try {
            TOKEN.replace(placeholder) { token ->
                placeholders.value(player, token.value).orElseThrow { NoSuchElementException(token.value) }
            }
        } catch (e: RuntimeException) {
            null
        }
    }

    private companion object {
        val TOKEN = Regex("%[^%\\s]+%")
    }
}
