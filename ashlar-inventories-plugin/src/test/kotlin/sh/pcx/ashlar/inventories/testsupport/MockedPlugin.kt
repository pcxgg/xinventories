package sh.pcx.ashlar.inventories.testsupport

import org.bukkit.plugin.java.JavaPlugin
import sh.pcx.ashlar.inventories.PluginContext

/** Only ever mocked: the plugin the server sees and what the services get of it, as one object. */
abstract class MockedPlugin : JavaPlugin(), PluginContext
