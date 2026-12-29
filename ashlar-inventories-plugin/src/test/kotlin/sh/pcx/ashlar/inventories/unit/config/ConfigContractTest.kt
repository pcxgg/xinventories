package sh.pcx.ashlar.inventories.unit.config

import org.junit.jupiter.api.DisplayName
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.config.settings.SettingsGen
import sh.pcx.ashlar.inventories.testsupport.released
import sh.pcx.mortar.bukkit.config.BukkitRegistries
import sh.pcx.mortar.model.config.Registries
import sh.pcx.mortar.model.config.ConfigSpec
import sh.pcx.mortar.testkit.ConfigSchemaContract

/** The kit's config contract, with the config.yml of every released layout. */
@DisplayName("Config contract (config.yml)")
class ConfigContractTest : ConfigSchemaContract<Settings>() {
    override fun spec(): ConfigSpec<Settings> = SettingsGen.SPEC
    override fun registries(): Registries = BukkitRegistries.INSTANCE
    override fun oldFiles(): Map<String, String> = listOf("1.1.0", "1.3.0", "main").associateWith { released(it, "config.yml") }
}
