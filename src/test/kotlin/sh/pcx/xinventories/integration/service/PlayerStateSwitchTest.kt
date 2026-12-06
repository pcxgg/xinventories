package sh.pcx.xinventories.integration.service

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.bukkit.GameMode
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.MockBukkit
import org.mockbukkit.mockbukkit.ServerMock
import org.mockbukkit.mockbukkit.entity.PlayerMock
import sh.pcx.xinventories.XInventories
import sh.pcx.xinventories.api.model.GroupSettings
import sh.pcx.xinventories.api.model.StorageType
import sh.pcx.xinventories.internal.config.CacheConfig
import sh.pcx.xinventories.internal.config.FeaturesConfig
import sh.pcx.xinventories.internal.config.GroupsConfig
import sh.pcx.xinventories.internal.config.MainConfig
import sh.pcx.xinventories.internal.config.SqliteConfig
import sh.pcx.xinventories.internal.config.StorageConfig
import sh.pcx.xinventories.internal.model.Group
import sh.pcx.xinventories.internal.model.PlayerData
import sh.pcx.xinventories.internal.platform.BukkitPlatformScheduler
import sh.pcx.xinventories.internal.platform.PlatformScheduler
import sh.pcx.xinventories.internal.service.GroupService
import sh.pcx.xinventories.internal.service.InventoryService
import sh.pcx.xinventories.internal.service.MessageService
import sh.pcx.xinventories.internal.service.SharedSlotService
import sh.pcx.xinventories.internal.service.StorageService
import sh.pcx.xinventories.internal.util.Logging
import java.io.File
import java.nio.file.Path
import java.util.logging.Logger
import kotlin.coroutines.CoroutineContext

/**
 * The per-group player state features (location, respawn point, enforced gamemode, extra state)
 * through [InventoryService] over real storage, with MockBukkit players.
 */
@DisplayName("Per-group player state through switches")
class PlayerStateSwitchTest {

    @TempDir
    lateinit var tempDir: Path

    private lateinit var server: ServerMock
    lateinit var worldA: World
    lateinit var worldA2: World
    lateinit var worldB: World
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val storageServices = mutableListOf<StorageService>()
    val messages = mutableListOf<String>()

    /** Group settings for each test; alpha holds world_a and world_a2, beta holds world_b. */
    var alphaSettings = GroupSettings()
    var betaSettings = GroupSettings()

    private val groups
        get() = mapOf(
            "alpha" to Group("alpha", worlds = setOf("world_a", "world_a2"), settings = alphaSettings),
            "beta" to Group("beta", worlds = setOf("world_b"), settings = betaSettings)
        )

    private object Immediate : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    @BeforeEach
    fun setUp() {
        server = MockBukkit.mock()
        Logging.init(Logger.getLogger("PlayerStateSwitchTest"), debug = false)
        worldA = server.addSimpleWorld("world_a")
        worldA2 = server.addSimpleWorld("world_a2")
        worldB = server.addSimpleWorld("world_b")
    }

    @AfterEach
    fun tearDown() = runBlocking {
        storageServices.forEach { it.shutdown() }
        storageServices.clear()
        scope.cancel()
        MockBukkit.unmock()
    }

    inner class Fixture(type: StorageType, folder: File) {
        val config = MainConfig(
            storage = StorageConfig(type = type, sqlite = SqliteConfig(file = "data/inventories.db")),
            cache = CacheConfig(enabled = true, maxSize = 100, ttlMinutes = 30, writeBehindSeconds = 0),
            features = FeaturesConfig(asyncSaving = false, saveOnWorldChange = true, saveOnGamemodeChange = true)
        )
        val groupService = mockk<GroupService>(relaxed = true) {
            every { getGroup(any()) } answers { groups[firstArg<String>()] }
            every { getGroupForWorld(any<String>()) } answers { groupFor(firstArg()) }
            every { getGroupForWorld(any<World>()) } answers { groupFor(firstArg<World>().name) }
            every { getGroupForPlayer(any()) } answers { groupFor(firstArg<Player>().world.name) }
            every { getGroupForPlayer(any(), any()) } answers { groupFor(secondArg()) }
            every { getAllGroups() } answers { groups.values.toList() }
        }
        val messageService = mockk<MessageService>(relaxed = true) {
            every { send(any(), any(), *anyVararg()) } answers { messages.add(secondArg()) }
        }
        val plugin: XInventories = mockk(relaxed = true) {
            every { this@mockk.plugin } returns this@mockk
            every { dataFolder } returns folder
            every { this@mockk.server } returns this@PlayerStateSwitchTest.server
            every { isEnabled } returns true
            every { dispatcherFor(any()) } returns Immediate
            every { globalDispatcher } returns Immediate
            every { scheduler } answers {
                object : PlatformScheduler by BukkitPlatformScheduler(this@mockk) {
                    override fun isOwnedByCurrentThread(entity: Entity) = true
                    override fun isOwnedByCurrentThread(location: org.bukkit.Location) = true
                }
            }
            every { configManager.mainConfig } returns this@Fixture.config
            every { configManager.groupsConfig } returns GroupsConfig()
            every { serviceManager.groupService } returns groupService
            every { serviceManager.syncService } returns null
            every { serviceManager.sharedSlotService } answers { sharedSlots }
            every { serviceManager.inventoryService } answers { service }
        }
        val sharedSlots = SharedSlotService(plugin, scope)
        val storage = StorageService(plugin, scope)
        val service = InventoryService(plugin, scope, storage, groupService, messageService)

        private fun groupFor(world: String) = groups.values.first { world in it.worlds }

        suspend fun start() = also {
            storage.initialize()
            storageServices.add(storage)
        }

        fun tick() = server.scheduler.performTicks(2)

        suspend fun stored(player: Player, group: String, mode: GameMode = GameMode.SURVIVAL): PlayerData? {
            storage.clearCache()
            return storage.loadPlayerData(player.uniqueId, group, mode)
        }

        /** Teleports [player] and handles the world change as WorldChangeListener does. */
        suspend fun moveTo(player: PlayerMock, to: org.bukkit.Location) {
            val from = player.world.name
            player.teleport(to)
            service.handleWorldChange(player, from, to.world!!.name)
            tick()
        }
    }

    suspend fun fixture(type: StorageType, name: String) =
        Fixture(type, File(tempDir.toFile(), "$name-$type").apply { mkdirs() }).start()

    fun player(world: World): PlayerMock = server.addPlayer().also {
        it.teleport(world.spawnLocation)
        it.gameMode = GameMode.SURVIVAL
    }

    @ParameterizedTest
    @EnumSource(StorageType::class, names = ["YAML", "SQLITE"])
    @DisplayName("extra state this version does not know survives a switch away and back, and a quit")
    fun unknownExtraKeysKept(type: StorageType): Unit = runBlocking {
        val fx = fixture(type, "extra")
        val player = player(worldA)
        fx.storage.savePlayerData(PlayerData(player.uniqueId, player.name, "alpha", GameMode.SURVIVAL).apply {
            extra["from-a-newer-version"] = mapOf("value" to 3)
        })
        fx.service.handlePlayerJoin(player)
        fx.tick()

        fx.moveTo(player, worldB.spawnLocation)
        assertEquals(mapOf("value" to 3), fx.stored(player, "alpha")?.extra?.get("from-a-newer-version"))

        fx.moveTo(player, worldA.spawnLocation)
        fx.service.handlePlayerQuit(player, fx.service.capturePlayerData(player))
        assertEquals(mapOf("value" to 3), fx.stored(player, "alpha")?.extra?.get("from-a-newer-version"))
    }
}
