package sh.pcx.ashlar.inventories.internal.hook

import net.milkbowl.vault.economy.Economy
import org.bukkit.entity.Player
import org.bukkit.plugin.PluginManager
import org.bukkit.plugin.ServicesManager

/**
 * Takes money from a player for a self-service action (`self-service.death-restore.cost`), through
 * whatever economy is registered with Vault. On the player's thread.
 */
interface Charge {
    /** Takes [amount]; false when they cannot pay it. */
    fun withdraw(player: Player, amount: Double): Boolean

    /** Gives back [amount] taken for an action that then did not happen. */
    fun refund(player: Player, amount: Double)

    companion object {
        /**
         * Vault's economy when Vault and an economy plugin are installed, null otherwise. Looked up
         * each time, so an economy registered after startup is found.
         */
        fun find(plugins: PluginManager, services: ServicesManager): Charge? {
            if (plugins.getPlugin("Vault") == null) return null
            return try {
                VaultCharge.find(services)
            } catch (e: LinkageError) {
                null
            }
        }
    }
}

/** Only loaded once Vault is known to be installed. */
private class VaultCharge(private val economy: Economy) : Charge {
    override fun withdraw(player: Player, amount: Double): Boolean =
        economy.has(player, amount) && economy.withdrawPlayer(player, amount).transactionSuccess()

    override fun refund(player: Player, amount: Double) {
        economy.depositPlayer(player, amount)
    }

    companion object {
        fun find(services: ServicesManager): Charge? =
            services.getRegistration(Economy::class.java)?.provider?.let(::VaultCharge)
    }
}
