package sh.pcx.ashlar.inventories.unit.config

import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertTrue
import sh.pcx.ashlar.inventories.testsupport.released
import sh.pcx.mortar.testkit.BodyHarness
import java.io.File

/**
 * plugin.yml's permission families. That every node the code checks is declared, part of
 * ashlar.inventories.admin and has an explicit default is the kit's DescriptorContract (DescriptorContractTest).
 */
@DisplayName("plugin.yml permissions")
class PluginPermissionsTest {

    // Permission names contain dots, so paths use '/' instead.
    private val pluginYml = YamlConfiguration().apply {
        options().pathSeparator('/')
        load(File(System.getProperty(BodyHarness.DESCRIPTOR_PROPERTY)))
    }
    private val declared = pluginYml.getConfigurationSection("permissions")!!.getKeys(false)

    @Test
    @DisplayName("the wildcard nodes grant every declared node of their family")
    fun wildcardsCoverTheirFamily() {
        for (family in listOf("ashlar.inventories.command.", "ashlar.inventories.admin.")) {
            val children = pluginYml.getConfigurationSection("permissions/${family}*/children")!!.getKeys(false)
            val members = declared.filter { it.startsWith(family) && !it.endsWith("*") }.toSet()
            assertEquals(emptySet<String>(), members - children, "not granted by $family*")
        }
    }

    @Test
    @DisplayName("ashlar.inventories.admin grants the PCX service nodes, which are op by default")
    fun serviceNodes() {
        for (node in listOf("ashlar.inventories.notify", "ashlar.inventories.changelog", "ashlar.inventories.language", "ashlar.inventories.report")) {
            assertEquals("op", pluginYml.getString("permissions/$node/default"), node)
            assertEquals(true, pluginYml.getBoolean("permissions/ashlar.inventories.admin/children/$node"), node)
        }
    }

    @Test
    @DisplayName("the old gui node still opens the GUI")
    fun legacyGuiNode() {
        assertEquals(true, pluginYml.getBoolean("permissions/xinventories.gui/children/ashlar.inventories.gui"))
    }

    /** Every node 1.x declared, with its default and what it granted. */
    private fun old() = YamlConfiguration().apply {
        options().pathSeparator('/')
        loadFromString(released("main", "plugin.yml"))
    }.getConfigurationSection("permissions")!!

    private fun successor(node: String) = "ashlar.inventories." + node.removePrefix("xinventories.")

    /** Every node [node] grants, itself included. */
    private fun granted(node: String, seen: MutableSet<String> = linkedSetOf()): Set<String> {
        if (seen.add(node)) {
            pluginYml.getConfigurationSection("permissions/$node/children")?.getKeys(false)?.forEach { granted(it, seen) }
        }
        return seen
    }

    @Test
    @DisplayName("every node of 1.x has a successor with the same default, and grants it and all it granted")
    fun oldNodes() {
        for (version in listOf("1.3.0", "main")) {
            val old = YamlConfiguration().apply { options().pathSeparator('/'); loadFromString(released(version, "plugin.yml")) }
                .getConfigurationSection("permissions")!!
            for (node in old.getKeys(false)) {
                val new = successor(node)
                assertEquals(old.get("$node/default").toString(), pluginYml.get("permissions/$new/default").toString(), new)
                assertEquals("false", pluginYml.get("permissions/$node/default").toString(), "the old name grants nothing by itself: $node")
                val children = old.getConfigurationSection("$node/children")?.getKeys(false).orEmpty()
                assertEquals(emptySet<String>(), (children + node).map(::successor).toSet() - granted(node), node)
            }
        }
    }

    @Test
    @DisplayName("admin grants no bypass, and xinventories.* grants everything as a permission plugin's wildcard did")
    fun bypasses() {
        val bypasses = declared.filter { it.startsWith("ashlar.") && ("bypass" in it) && !it.endsWith("*") }.toSet()
        assertEquals(emptySet<String>(), granted("ashlar.inventories.admin") intersect bypasses)
        for (node in bypasses) assertEquals("false", pluginYml.get("permissions/$node/default").toString(), node)
        val all = old().getKeys(false).filter { !it.endsWith("*") }.map(::successor).toSet()
        assertEquals(emptySet<String>(), all - granted("xinventories.*"))
    }

    @Test
    @DisplayName("every node the code checks is declared, and admin has it unless it is a bypass")
    fun checkedNodes() {
        val node = Regex(""""(ashlar\.inventories\.[a-z0-9.-]*[a-z0-9])"""")
        val checked = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { file -> node.findAll(file.readText()).map { it.groupValues[1] } }.toSortedSet()
        assertTrue(checked.size > 40, checked.toString())
        assertEquals(emptySet<String>(), checked - declared.toSet())
        assertEquals(emptySet<String>(), checked.filter { "bypass" !in it }.toSet() - granted("ashlar.inventories.admin"))
    }

    @Test
    @DisplayName("Mortar's own nodes come with admin and notify")
    fun mortarNodes() {
        assertTrue(granted("ashlar.inventories.admin").containsAll(listOf("ashinv.admin", "ashinv.notify", "ashlar.admin.config", "ashlar.admin.status")))
        assertTrue("ashinv.notify" in granted("ashlar.inventories.notify"))
    }
}
