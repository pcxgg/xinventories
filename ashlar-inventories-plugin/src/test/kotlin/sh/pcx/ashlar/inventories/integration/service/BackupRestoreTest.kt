package sh.pcx.ashlar.inventories.integration.service

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import sh.pcx.ashlar.inventories.internal.config.BackupConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqliteConfig
import sh.pcx.ashlar.inventories.internal.config.StorageConfig
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.StorageType
import sh.pcx.ashlar.inventories.internal.service.BackupService
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.PendingJournal
import sh.pcx.ashlar.inventories.internal.service.StorageService
import sh.pcx.ashlar.inventories.internal.service.SyncService
import sh.pcx.ashlar.inventories.internal.storage.SqliteStorage
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.PlayerDataSerializer
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import java.io.File
import java.nio.file.Path
import java.util.UUID
import java.util.logging.Logger
import java.util.zip.GZIPOutputStream

/** A backup put back over real SQLite storage, judged by what storage then holds. */
@DisplayName("Restoring a backup")
class BackupRestoreTest {

    @TempDir
    lateinit var folder: Path

    private lateinit var server: ServerMock
    private lateinit var storage: StorageService
    private lateinit var service: BackupService
    private lateinit var plugin: MockedPlugin
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ann = UUID.randomUUID()
    private val ben = UUID.randomUUID()
    private val combined = GroupSettings(separateGameModeInventories = false)
    private val groups = mutableMapOf(
        "alpha" to Group("alpha", settings = combined),
        "beta" to Group("beta", settings = combined)
    )
    private var sync: SyncService? = null

    @BeforeEach
    fun setUp(): Unit = runBlocking {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("BackupRestoreTest"), debug = false)
        val groupService = mockk<GroupService>(relaxed = true) { every { getGroup(any()) } answers { groups[firstArg<String>()] } }
        lateinit var inventories: InventoryService
        plugin = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder.toFile()
            every { this@mockk.server } returns this@BackupRestoreTest.server
            every { configManager.mainConfig } returns MainConfig(
                storage = StorageConfig(type = StorageType.SQLITE, sqlite = SqliteConfig(file = "data.db")),
                backup = BackupConfig(autoBackup = false, compression = false, maxBackups = 1, directory = "backups")
            )
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } answers { sync }
            every { serviceManager.inventoryService } answers { inventories }
        }
        storage = StorageService(plugin, scope)
        inventories = InventoryService(plugin, scope, storage, groupService, mockk(relaxed = true))
        storage.initialize(SqliteStorage(plugin, "data.db"), File(folder.toFile(), PendingJournal.FILE_NAME))
        service = BackupService(plugin, scope, storage).also { it.initialize() }
    }

    @AfterEach
    fun tearDown() {
        runBlocking { storage.shutdown() }
        scope.cancel()
        MockBukkit.unmock()
    }

    private fun record(uuid: UUID, group: String, diamonds: Int, change: PlayerData.() -> Unit = {}) =
        PlayerData(uuid, "Player", group, GameMode.SURVIVAL).apply {
            mainInventory[0] = ItemStack(Material.DIAMOND, diamonds)
            change()
        }

    private suspend fun store(vararg records: PlayerData) = records.forEach { assertTrue(storage.savePlayerDataImmediate(it)) }

    /** From storage itself, past the cache. */
    private suspend fun stored(uuid: UUID, group: String) = storage.storage.loadPlayerData(uuid, group, null)

    private suspend fun diamonds(uuid: UUID, group: String) =
        stored(uuid, group)?.mainInventory?.values?.filter { it.type == Material.DIAMOND }?.sumOf { it.amount }

    private fun backupFiles() = File(folder.toFile(), "backups").listFiles().orEmpty().map { it.name }

    @Test
    fun `everything a record holds comes back, as its newest version`(): Unit = runBlocking {
        store(
            record(ann, "alpha", 5) { balances["alpha"] = 12.5; allowFlight = true; level = 7; extra["note"] = "a: b\n\nc" },
            record(ann, "beta", 6),
            record(ben, "alpha", 7)
        )
        val id = service.createBackup("first").getOrThrow().id
        store(record(ann, "alpha", 1), record(ben, "alpha", 2))
        val before = stored(ann, "alpha")!!.version

        val report = service.restore(id).getOrThrow()

        assertEquals(listOf(2, 3, 0), listOf(report.players, report.records, report.skipped.size))
        assertEquals(listOf(5, 6, 7), listOf(diamonds(ann, "alpha"), diamonds(ann, "beta"), diamonds(ben, "alpha")))
        val back = stored(ann, "alpha")!!
        assertEquals(12.5, back.balances["alpha"])
        assertTrue(back.allowFlight)
        assertEquals(7, back.level)
        assertEquals("a: b\n\nc", back.extra["note"])
        assertTrue(back.version > before, "newer than what it replaced")
        assertEquals(5, storage.loadPlayerData(ann, "alpha", null)!!.mainInventory[0]!!.amount)
    }

    @Test
    fun `what was stored is backed up first, and the backup being restored is kept`(): Unit = runBlocking {
        store(record(ann, "alpha", 5))
        val id = service.createBackup("first").getOrThrow().id
        store(record(ann, "alpha", 1))

        service.restore(id).getOrThrow()

        val safety = service.listBackups().single { it.id != id }
        assertTrue(safety.name.startsWith("before-restore-of-$id"), backupFiles().toString())
        assertTrue(backupFiles().any { id in it && "before" !in it }, "max-backups is 1")
        service.restore(safety.id).getOrThrow()
        assertEquals(1, diamonds(ann, "alpha"))
    }

    @Test
    fun `a player who is online keeps what they have`(): Unit = runBlocking {
        val player = server.addPlayer()
        store(record(player.uniqueId, "alpha", 5), record(ann, "alpha", 6))
        val id = service.createBackup("first").getOrThrow().id
        store(record(player.uniqueId, "alpha", 1), record(ann, "alpha", 1))

        val report = service.restore(id).getOrThrow()

        assertEquals(listOf(player.uniqueId), report.skipped)
        assertEquals(1, diamonds(player.uniqueId, "alpha"))
        assertEquals(6, diamonds(ann, "alpha"))
    }

    @Test
    fun `with sync, a player another server holds is skipped and the others are locked meanwhile`(): Unit = runBlocking {
        store(record(ann, "alpha", 5), record(ben, "alpha", 6))
        val id = service.createBackup("first").getOrThrow().id
        store(record(ann, "alpha", 1), record(ben, "alpha", 1))
        val redis = mockk<SyncService>(relaxed = true) {
            every { isEnabled } returns true
            every { isReachable } returns true
            coEvery { acquireLock(ann, any()) } returns false
            coEvery { acquireLock(ben, any()) } returns true
        }
        sync = redis

        val report = service.restore(id).getOrThrow()

        assertEquals(listOf(ann), report.skipped)
        assertEquals(1, diamonds(ann, "alpha"))
        assertEquals(6, diamonds(ben, "alpha"))
        coVerify(exactly = 0) { redis.releaseLock(ann) }
        coVerify(exactly = 1) { redis.publishHandoff(ben, any()) }
        coVerify(exactly = 1) { redis.releaseLock(ben) }
    }

    /** The file as 1.3.0 and 1.3.1 wrote it. */
    private fun oldBackup(id: String, vararg records: PlayerData, count: Int? = null): File {
        val text = buildString {
            append("# xInventories Backup\n# Created: 2026-01-01T00:00:00Z\n# Storage Type: YAML\nbackup-info:\n")
            append("  id: $id\n  name: old\n  timestamp: 1767225600000\n  storage-type: YAML\n")
            if (count != null) append("  player-count: $count\n")
            append("players:\n")
            records.groupBy { it.uuid }.forEach { (uuid, own) ->
                append("  $uuid:\n")
                own.forEach { data ->
                    append("    ${PlayerDataSerializer.slotKey(data)}:\n")
                    append(PlayerDataSerializer.snapshotToYamlString(data.toSnapshot()).lines().joinToString("\n") { "      $it" })
                    append("\n")
                }
            }
        }
        return File(folder.toFile(), "backups/old_$id.yml").apply { writeText(text) }
    }

    @Test
    fun `a 1_3 backup restores the inventory and leaves what it did not hold`(): Unit = runBlocking {
        oldBackup("aaaa1111", record(ann, "alpha", 5) { combined = true }, record(ben, "beta", 6) { combined = true })
        store(record(ann, "alpha", 1) { balances["alpha"] = 90.0; allowFlight = true })

        val report = service.restore("aaaa1111").getOrThrow()

        assertEquals(2, report.records)
        assertEquals(5, diamonds(ann, "alpha"))
        assertEquals(90.0, stored(ann, "alpha")!!.balances["alpha"], "money is not in such a backup")
        assertTrue(stored(ann, "alpha")!!.allowFlight)
        assertEquals(6, diamonds(ben, "beta"))
    }

    private suspend fun assertRefused(id: String, because: String) {
        val files = backupFiles().size
        val error = service.restore(id).exceptionOrNull()
        assertTrue(because in error?.message.orEmpty(), "$error")
        assertEquals(1, diamonds(ann, "alpha"), "nothing was changed")
        assertNull(stored(ben, "alpha"))
        assertEquals(files, backupFiles().size)
    }

    @Test
    fun `a backup that was cut short or damaged is refused whole`(): Unit = runBlocking {
        store(record(ann, "alpha", 1))
        val good = oldBackup("aaaa1111", record(ann, "alpha", 5) { combined = true }, record(ben, "alpha", 6) { combined = true }, count = 2)
        val text = good.readText()
        fun variant(id: String, content: String) = File(good.parentFile, "x_$id.yml").writeText(content)

        variant("aaaa2222", text.substring(0, text.indexOf("  $ben:")))
        assertRefused("aaaa2222", "holds 2 players and has 1")
        variant("aaaa3333", text.substring(0, text.indexOf("    alpha_DEFAULT:", text.indexOf("  $ben:"))))
        assertRefused("aaaa3333", "ends before $ben")
        variant("aaaa4444", text.replace("uuid: $ben", "uuid: $ann"))
        assertRefused("aaaa4444", "belongs to")
        variant("aaaa5555", text.replace("DIAMOND", "NO_SUCH_THING").replace("diamond", "no_such_thing"))
        assertRefused("aaaa5555", "cannot be read")
        variant("aaaa6666", "something: else\n")
        assertRefused("aaaa6666", "not a backup")

        val packed = java.io.ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
        File(good.parentFile, "x_aaaa7777.gz").writeBytes(packed.copyOf(packed.size / 2))
        assertRefused("aaaa7777", "")
    }

    @Test
    fun `two gamemodes' inventories for a group that keeps one now are not merged by guess`(): Unit = runBlocking {
        store(record(ann, "alpha", 1))
        oldBackup("aaaa1111", record(ann, "alpha", 5), PlayerData(ann, "Player", "alpha", GameMode.CREATIVE))
        assertRefused("aaaa1111", "keeps one inventory")
    }
}
