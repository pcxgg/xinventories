package sh.pcx.ashlar.inventories.internal.integration

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.service.EconomyService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerLookup
import net.milkbowl.vault.economy.Economy
import net.milkbowl.vault.economy.EconomyResponse
import org.bukkit.Bukkit
import org.bukkit.OfflinePlayer
import org.bukkit.plugin.ServicePriority

/**
 * Vault Economy provider implementation for Ashlar Inventories.
 * Routes economy operations to the group whose inventory the player holds.
 *
 * This provider registers with Bukkit's ServiceManager and intercepts all Vault
 * economy operations, routing them to per-group balances when configured.
 */
class XInventoriesEconomyProvider(
    private val plugin: PluginContext,
    private val economyService: EconomyService,
    private val groupService: GroupService
) : Economy {

    private var registered = false

    /**
     * Registers this economy provider with Bukkit's ServiceManager.
     */
    fun register() {
        if (registered) {
            Logging.warning("XInventoriesEconomyProvider is already registered")
            return
        }

        try {
            Bukkit.getServicesManager().register(
                Economy::class.java,
                this,
                plugin.plugin,
                ServicePriority.High
            )
            registered = true
            Logging.info("Registered Ashlar Inventories as Vault economy provider")
        } catch (e: Exception) {
            Logging.error("Failed to register economy provider", e)
        }
    }

    /**
     * Unregisters this economy provider.
     */
    fun unregister() {
        if (!registered) return

        try {
            Bukkit.getServicesManager().unregister(Economy::class.java, this)
            registered = false
            Logging.info("Unregistered Ashlar Inventories economy provider")
        } catch (e: Exception) {
            Logging.error("Failed to unregister economy provider", e)
        }
    }

    /**
     * The group of [player]'s balance: for an online player the group whose inventory they hold
     * (region and conditional groups included), for an offline one the default group.
     */
    private fun groupOf(player: OfflinePlayer): String =
        player.player?.let { economyService.currentGroupOf(it) } ?: groupService.getDefaultGroup().name

    /**
     * The group of [player]'s balance in the world named [worldName]: the group they hold when they
     * are online in that world, the group they would get there when online elsewhere (conditional
     * groups included), else the world's group.
     */
    private fun groupOf(player: OfflinePlayer, worldName: String): String {
        val online = player.player ?: return groupService.getGroupForWorld(worldName).name
        return if (online.world.name == worldName) {
            economyService.currentGroupOf(online)
        } else {
            groupService.getGroupForPlayer(online, worldName).name
        }
    }

    /**
     * Takes [amount] from the balance in [group]. A balance that is not in memory (an offline player
     * not seen since the start) cannot be checked without waiting for storage: the call fails with
     * a "try again" message and the balance is read in the background.
     */
    private fun withdraw(player: OfflinePlayer, group: String, amount: Double): EconomyResponse {
        if (amount < 0) return failure(player, group, "Cannot withdraw negative amounts")
        return when (economyService.withdraw(player.uniqueId, group, amount)) {
            EconomyService.WithdrawResult.SUCCESS -> EconomyResponse(
                amount, economyService.getBalance(player.uniqueId, group), EconomyResponse.ResponseType.SUCCESS, null
            )
            EconomyService.WithdrawResult.INSUFFICIENT_FUNDS -> failure(player, group, "Insufficient funds")
            EconomyService.WithdrawResult.NOT_LOADED -> failure(player, group, "Balance is still loading, try again")
            EconomyService.WithdrawResult.FAILED -> failure(player, group, "Failed to withdraw")
        }
    }

    /**
     * Adds [amount] to the balance in [group]. A balance that is not in memory gets the deposit once
     * it has been read; the response then reports the last known balance plus the deposit.
     */
    private fun deposit(player: OfflinePlayer, group: String, amount: Double): EconomyResponse {
        if (amount < 0) return failure(player, group, "Cannot deposit negative amounts")
        return if (economyService.deposit(player.uniqueId, group, amount)) {
            EconomyResponse(amount, economyService.getBalance(player.uniqueId, group), EconomyResponse.ResponseType.SUCCESS, null)
        } else {
            failure(player, group, "Failed to deposit")
        }
    }

    private fun failure(player: OfflinePlayer, group: String, message: String) =
        EconomyResponse(0.0, economyService.getBalance(player.uniqueId, group), EconomyResponse.ResponseType.FAILURE, message)

    /**
     * Checks if this provider is registered.
     */
    fun isRegistered(): Boolean = registered

    // ═══════════════════════════════════════════════════════════════════
    // Economy Interface Implementation
    // ═══════════════════════════════════════════════════════════════════

    override fun isEnabled(): Boolean = economyService.isEnabled()

    override fun getName(): String = "Ashlar Inventories"

    override fun hasBankSupport(): Boolean = false // No bank support for now

    override fun fractionalDigits(): Int = 2

    override fun format(amount: Double): String {
        return String.format("$%.2f", amount)
    }

    override fun currencyNamePlural(): String = "dollars"

    override fun currencyNameSingular(): String = "dollar"

    // ═══════════════════════════════════════════════════════════════════
    // Player Account Methods
    // ═══════════════════════════════════════════════════════════════════

    // The name-based methods (deprecated in Vault) look the player up among online and
    // server-known players only: Bukkit.getOfflinePlayer(name) could block on a web request and
    // invent a UUID for an unknown name, whose balance would then be changed.

    private fun unknownPlayer(playerName: String): EconomyResponse =
        EconomyResponse(0.0, 0.0, EconomyResponse.ResponseType.FAILURE, "Unknown player: $playerName")

    @Deprecated("Use OfflinePlayer variant")
    override fun hasAccount(playerName: String): Boolean {
        val player = PlayerLookup.known(playerName) ?: return false
        return hasAccount(player)
    }

    override fun hasAccount(player: OfflinePlayer): Boolean {
        // All players have accounts
        return true
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun hasAccount(playerName: String, worldName: String): Boolean {
        val player = PlayerLookup.known(playerName) ?: return false
        return hasAccount(player, worldName)
    }

    override fun hasAccount(player: OfflinePlayer, worldName: String): Boolean {
        // All players have accounts in all worlds
        return true
    }

    // ═══════════════════════════════════════════════════════════════════
    // Balance Methods
    // ═══════════════════════════════════════════════════════════════════

    @Deprecated("Use OfflinePlayer variant")
    override fun getBalance(playerName: String): Double {
        val player = PlayerLookup.known(playerName) ?: return 0.0
        return getBalance(player)
    }

    override fun getBalance(player: OfflinePlayer): Double {
        return economyService.getBalance(player.uniqueId, groupOf(player))
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun getBalance(playerName: String, worldName: String): Double {
        val player = PlayerLookup.known(playerName) ?: return 0.0
        return getBalance(player, worldName)
    }

    override fun getBalance(player: OfflinePlayer, worldName: String): Double {
        val group = groupOf(player, worldName)
        return economyService.getBalance(player.uniqueId, group)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Has Methods
    // ═══════════════════════════════════════════════════════════════════

    @Deprecated("Use OfflinePlayer variant")
    override fun has(playerName: String, amount: Double): Boolean {
        val player = PlayerLookup.known(playerName) ?: return false
        return has(player, amount)
    }

    override fun has(player: OfflinePlayer, amount: Double): Boolean {
        return getBalance(player) >= amount
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun has(playerName: String, worldName: String, amount: Double): Boolean {
        val player = PlayerLookup.known(playerName) ?: return false
        return has(player, worldName, amount)
    }

    override fun has(player: OfflinePlayer, worldName: String, amount: Double): Boolean {
        return getBalance(player, worldName) >= amount
    }

    // ═══════════════════════════════════════════════════════════════════
    // Withdraw Methods
    // ═══════════════════════════════════════════════════════════════════

    @Deprecated("Use OfflinePlayer variant")
    override fun withdrawPlayer(playerName: String, amount: Double): EconomyResponse {
        val player = PlayerLookup.known(playerName) ?: return unknownPlayer(playerName)
        return withdrawPlayer(player, amount)
    }

    override fun withdrawPlayer(player: OfflinePlayer, amount: Double): EconomyResponse =
        withdraw(player, groupOf(player), amount)

    @Deprecated("Use OfflinePlayer variant")
    override fun withdrawPlayer(playerName: String, worldName: String, amount: Double): EconomyResponse {
        val player = PlayerLookup.known(playerName) ?: return unknownPlayer(playerName)
        return withdrawPlayer(player, worldName, amount)
    }

    override fun withdrawPlayer(player: OfflinePlayer, worldName: String, amount: Double): EconomyResponse =
        withdraw(player, groupOf(player, worldName), amount)

    // ═══════════════════════════════════════════════════════════════════
    // Deposit Methods
    // ═══════════════════════════════════════════════════════════════════

    @Deprecated("Use OfflinePlayer variant")
    override fun depositPlayer(playerName: String, amount: Double): EconomyResponse {
        val player = PlayerLookup.known(playerName) ?: return unknownPlayer(playerName)
        return depositPlayer(player, amount)
    }

    override fun depositPlayer(player: OfflinePlayer, amount: Double): EconomyResponse =
        deposit(player, groupOf(player), amount)

    @Deprecated("Use OfflinePlayer variant")
    override fun depositPlayer(playerName: String, worldName: String, amount: Double): EconomyResponse {
        val player = PlayerLookup.known(playerName) ?: return unknownPlayer(playerName)
        return depositPlayer(player, worldName, amount)
    }

    override fun depositPlayer(player: OfflinePlayer, worldName: String, amount: Double): EconomyResponse =
        deposit(player, groupOf(player, worldName), amount)

    // ═══════════════════════════════════════════════════════════════════
    // Account Creation Methods
    // ═══════════════════════════════════════════════════════════════════

    @Deprecated("Use OfflinePlayer variant")
    override fun createPlayerAccount(playerName: String): Boolean {
        // Accounts are created automatically
        return true
    }

    override fun createPlayerAccount(player: OfflinePlayer): Boolean {
        // Accounts are created automatically
        return true
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun createPlayerAccount(playerName: String, worldName: String): Boolean {
        // Accounts are created automatically
        return true
    }

    override fun createPlayerAccount(player: OfflinePlayer, worldName: String): Boolean {
        // Accounts are created automatically
        return true
    }

    // ═══════════════════════════════════════════════════════════════════
    // Bank Methods (Not Supported)
    // ═══════════════════════════════════════════════════════════════════

    override fun createBank(name: String, player: String): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun createBank(name: String, player: OfflinePlayer): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun deleteBank(name: String): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun bankBalance(name: String): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun bankHas(name: String, amount: Double): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun bankWithdraw(name: String, amount: Double): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun bankDeposit(name: String, amount: Double): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun isBankOwner(name: String, playerName: String): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun isBankOwner(name: String, player: OfflinePlayer): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    @Deprecated("Use OfflinePlayer variant")
    override fun isBankMember(name: String, playerName: String): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun isBankMember(name: String, player: OfflinePlayer): EconomyResponse {
        return EconomyResponse(
            0.0, 0.0,
            EconomyResponse.ResponseType.NOT_IMPLEMENTED,
            "Ashlar Inventories does not support banks"
        )
    }

    override fun getBanks(): List<String> = emptyList()
}
