package sh.pcx.ashlar.inventories.unit.import

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.internal.import.ImportService
import sh.pcx.ashlar.inventories.internal.model.ImportSource
import sh.pcx.ashlar.inventories.internal.model.ImportGroup
import sh.pcx.ashlar.inventories.internal.model.ImportMapping
import sh.pcx.ashlar.inventories.internal.model.ImportOptions
import sh.pcx.ashlar.inventories.internal.model.ImportedPlayerData
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.testsupport.runsOfflineWrites
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger

/** An import never puts one inventory over another, and says so when it did not take one over. */
class ImportSafetyTest {

    private val someone = UUID.randomUUID()
    private val saved = CopyOnWriteArrayList<PlayerData>()
    private lateinit var server: ServerMock
    private lateinit var plugin: MockedPlugin
    private lateinit var storage: StorageService
    private lateinit var service: ImportService

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("ImportSafetyTest"), false)
        plugin = mockk(relaxed = true)
        plugin.serviceManager.inventoryService.runsOfflineWrites()
        storage = mockk(relaxed = true) {
            every { storageGameMode(any(), any()) } returns null // one inventory for all gamemodes
            coEvery { hasPlayerData(any(), any(), any()) } returns false
            coEvery { loadPlayerDataForUpdate(any(), any(), any()) } returns null
            coEvery { savePlayerData(any(), any()) } answers { saved.add(firstArg()) }
        }
        val source = mockk<ImportSource>(relaxed = true) {
            every { id } returns "fake"
            every { name } returns "Fake"
            every { isAvailable } returns true
            every { getGroups() } returns listOf(ImportGroup("one", setOf("one")), ImportGroup("two", setOf("two")))
            every { getPlayers() } returns listOf(someone)
            every { getPlayerData(any(), any(), any()) } answers { imported(secondArg(), thirdArg()) }
        }
        service = ImportService(plugin, CoroutineScope(Dispatchers.Unconfined), storage, mockk(relaxed = true), mockk(relaxed = true)) { false }
        service.registerSource(source)
    }

    @AfterEach
    fun tearDown() = MockBukkit.unmock()

    /** [group]'s survival inventory holds 5 diamonds or 7 emeralds; the creative one of each, barriers. */
    private fun imported(group: String, gameMode: GameMode?): ImportedPlayerData = mockk(relaxed = true) {
        every { playerName } returns "Someone"
        every { balance } returns null
        every { toPlayerData(any()) } answers {
            PlayerData(someone, "Someone", firstArg(), gameMode ?: GameMode.SURVIVAL).apply {
                mainInventory[0] = when {
                    gameMode == GameMode.CREATIVE -> ItemStack(Material.BARRIER, 1)
                    group == "one" -> ItemStack(Material.DIAMOND, 5)
                    else -> ItemStack(Material.EMERALD, 7)
                }
            }
        }
    }

    private fun run(mapping: Map<String, String>, overwrite: Boolean = false) =
        runBlocking { service.executeImport("fake", ImportMapping("fake", mapping, ImportOptions(overwriteExisting = overwrite))) }

    @Test
    fun `of several inventories for one record the first survival one is taken, the others are named`() {
        val result = run(linkedMapOf("one" to "survival", "two" to "survival"))
        assertEquals(listOf(Material.DIAMOND to 5), saved.map { it.mainInventory.getValue(0).let { item -> item.type to item.amount } })
        assertTrue(result.warnings.any { "'two'" in it && "already has theirs" in it }, result.warnings.toString())
    }

    @Test
    fun `a record storage did not take is a failure, not a success`() {
        coEvery { storage.savePlayerData(any(), any()) } returns false
        val result = run(mapOf("one" to "survival"))
        assertFalse(result.success)
        assertEquals(0, result.playersImported)
        assertEquals(1, result.playersFailed)
    }

    @Test
    fun `the inventory an online player holds is not written over`() {
        val player = server.addPlayer()
        val source = service.getSource("fake")!!
        every { source.getPlayers() } returns listOf(player.uniqueId)
        coEvery { plugin.serviceManager.inventoryService.switchGuard } returns
            sh.pcx.ashlar.inventories.internal.service.PlayerSwitchGuard()
        every { plugin.serviceManager.inventoryService.getCurrentGroup(player) } returns "survival"
        val result = run(mapOf("one" to "survival"), overwrite = true)
        assertFalse(result.success)
        assertTrue(result.errors.any { "in use" in it.message }, result.errors.toString())
        coVerify(exactly = 0) { storage.savePlayerData(any(), any()) }
    }

    @Test
    fun `an inventory that appeared during the import is kept`() {
        coEvery { storage.hasPlayerData(any(), any(), GameMode.SURVIVAL) } returnsMany listOf(false, true)
        val result = run(mapOf("one" to "survival"))
        assertTrue(result.errors.any { "by now" in it.message }, result.errors.toString())
        assertTrue(saved.none { it.mainInventory.getValue(0).type == Material.DIAMOND })
    }
}
