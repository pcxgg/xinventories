package sh.pcx.ashlar.inventories.unit.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.ashlar.inventories.internal.model.TemplateApplyTrigger
import sh.pcx.ashlar.inventories.internal.model.TemplateSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import sh.pcx.ashlar.inventories.internal.service.TemplateService
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.util.logging.Logger

/** Who joined a group before is on disk before the template replaces anything. */
@DisplayName("First-join templates")
class FirstJoinTemplateTest {

    @TempDir
    lateinit var folder: File
    private lateinit var player: PlayerMock
    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val group = InventoryGroup("arena", setOf("arena"), emptyList(), 0, null, GroupSettings.DEFAULT, false)
    private val settings = TemplateSettings(enabled = true, templateName = "kit", applyOn = TemplateApplyTrigger.FIRST_JOIN, clearInventoryFirst = true)

    @BeforeEach
    fun setUp() {
        player = MockBukkit.mock().addPlayer()
        Logging.init(Logger.getLogger("FirstJoinTemplateTest"), false)
        every { plugin.plugin.dataFolder } returns folder
        every { plugin.dispatcherFor(any()) } returns Dispatchers.Unconfined
        File(folder, "templates").mkdirs()
        File(folder, "templates/kit.yml").writeText("inventory:\n  0:\n    type: STONE\n    amount: 3\n")
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    /** A server that starts on what the last one left; it is never shut down properly. */
    private fun enter() = runBlocking {
        TemplateService(plugin, CoroutineScope(Dispatchers.Unconfined)).also { it.initialize() }.handleGroupEntry(player, group, settings)
    }

    private fun has(material: Material) = player.inventory.contents.filterNotNull().filter { it.type == material }.sumOf { it.amount }

    @Test
    fun `a server that was killed does not apply the template a second time`() {
        enter()
        assertEquals(3, has(Material.STONE))
        player.inventory.addItem(ItemStack(Material.DIAMOND, 5))
        enter()
        assertEquals(5, has(Material.DIAMOND))
        assertEquals(3, has(Material.STONE))
    }

    @Test
    fun `an unreadable first-joins file replaces nobody's inventory and is left as it is`() {
        val file = File(folder, "first-joins.yml")
        file.writeText("a: [b\n  c: }")
        player.inventory.addItem(ItemStack(Material.DIAMOND, 5))
        enter()
        assertEquals(5 to 0, has(Material.DIAMOND) to has(Material.STONE))
        assertTrue(file.readText().startsWith("a: [b"))
    }

    @Test
    fun `a first join that cannot be written down gets no template`() {
        File(folder, "first-joins.yml.tmp").mkdirs()
        File(folder, "first-joins.yml.tmp/x").writeText("")
        player.inventory.addItem(ItemStack(Material.DIAMOND, 5))
        enter()
        assertEquals(5 to 0, has(Material.DIAMOND) to has(Material.STONE))
    }
}
