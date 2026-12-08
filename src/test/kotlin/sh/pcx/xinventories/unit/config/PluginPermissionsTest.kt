package sh.pcx.xinventories.unit.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Every permission node the code checks is declared in plugin.yml, so servers without a
 * permissions plugin get its documented default and permission plugins can list it.
 */
@DisplayName("plugin.yml permissions")
class PluginPermissionsTest {

    // Permission names contain dots, so paths use '/' instead.
    private val pluginYml = YamlConfiguration().apply {
        options().pathSeparator('/')
        load(File("src/main/resources/plugin.yml"))
    }
    private val declared = pluginYml.getConfigurationSection("permissions")!!.getKeys(false)

    private val usedInCode: Set<String> by lazy {
        val literal = Regex("\"(xinventories\\.(?:command|admin|gui|reset|lock|expiration|notify|changelog|language|report)[a-z.]*)\"")
        File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> literal.findAll(file.readText()).map { it.groupValues[1] } }
            .toSet()
    }

    @Test
    @DisplayName("every node checked in the code is declared")
    fun everyUsedNodeDeclared() {
        assertTrue(usedInCode.size > 30, "found ${usedInCode.size} nodes; is the source path right?")
        assertEquals(emptySet<String>(), usedInCode - declared, "checked in code but missing from plugin.yml")
    }

    @Test
    @DisplayName("the wildcard nodes grant every declared node of their family")
    fun wildcardsCoverTheirFamily() {
        for (family in listOf("xinventories.command.", "xinventories.admin.")) {
            val children = pluginYml.getConfigurationSection("permissions/${family}*/children")!!.getKeys(false)
            val members = declared.filter { it.startsWith(family) && !it.endsWith("*") }.toSet()
            assertEquals(emptySet<String>(), members - children, "not granted by $family*")
        }
    }

    @Test
    @DisplayName("xinventories.admin grants the PCX service nodes, which are op by default")
    fun serviceNodes() {
        for (node in listOf("xinventories.notify", "xinventories.changelog", "xinventories.language", "xinventories.report")) {
            assertEquals("op", pluginYml.getString("permissions/$node/default"), node)
            assertEquals(true, pluginYml.getBoolean("permissions/xinventories.admin/children/$node"), node)
        }
    }

    @Test
    @DisplayName("the old xinventories.gui node still opens the GUI")
    fun legacyGuiNode() {
        assertEquals(true, pluginYml.getBoolean("permissions/xinventories.gui/children/xinventories.command.gui"))
    }
}
