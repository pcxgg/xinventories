package sh.pcx.ashlar.inventories.testsupport

import sh.pcx.ashlar.inventories.AshlarInventoriesBody
import sh.pcx.mortar.bukkit.Boot
import sh.pcx.mortar.bukkit.BukkitBody

/**
 * The plugin's body under its own id. Mortar's kit starts bodies under an id made from the plugin's
 * name (ashlarinventories), and the broker lets only `ashinv` offer the ashinv operations.
 */
class BodyAsAshinv : BukkitBody {
    val real = AshlarInventoriesBody()

    override fun enable(boot: Boot) = real.enable(Boot.fromShell(boot.host(), mapOf<String, Any>("mortar.id" to "ashinv")))

    override fun disable() = real.disable()
}
