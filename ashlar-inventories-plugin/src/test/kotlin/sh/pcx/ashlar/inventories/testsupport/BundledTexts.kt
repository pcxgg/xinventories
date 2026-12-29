package sh.pcx.ashlar.inventories.testsupport

import org.bukkit.configuration.file.YamlConfiguration
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import java.io.File

/** Every text of a shipped translation by key, with `{name}` placeholders as the services fill them. */
fun bundledTexts(code: String): Map<String, String> {
    val yaml = YamlConfiguration.loadConfiguration(File("src/main/resources/lang/$code.yml"))
    return yaml.getKeys(false).filter { it != "mortar" }.associateWith { MessagesConfig.toBraces(yaml.getString(it)!!, MessagesConfig.placeholders(it)) }
}
