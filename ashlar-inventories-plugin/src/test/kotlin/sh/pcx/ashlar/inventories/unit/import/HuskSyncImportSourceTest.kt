package sh.pcx.ashlar.inventories.unit.import

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import io.mockk.every
import io.mockk.mockk
import org.bukkit.GameMode
import org.bukkit.Material
import sh.pcx.ashlar.inventories.internal.config.ImportSourceConfig
import sh.pcx.ashlar.inventories.internal.config.ImportSourcesConfig
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.SqlServerConfig
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.MockBukkit
import org.xerial.snappy.Snappy
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.import.HuskSyncImportSource
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.sql.DriverManager
import java.util.UUID
import java.util.logging.Logger

/**
 * HuskSync import against an SQLite database with HuskSync's two tables, holding snapshots built
 * to HuskSync 3/4's layout (no real HuskSync data was available). Items are decoded by a fake that
 * records the compounds it gets, since MockBukkit cannot run Paper's data converter.
 */
@DisplayName("HuskSync import")
class HuskSyncImportSourceTest {

    @TempDir
    lateinit var dir: File

    private val uuid = UUID.fromString("00000000-0000-0000-0000-00000000f4f4")
    private val decoded = mutableListOf<Map<String, Any>>()
    private lateinit var plugin: PluginContext
    private lateinit var dbUrl: String

    @BeforeEach
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("HuskSyncImportSourceTest"))
        dbUrl = "jdbc:sqlite:${File(dir, "husksync.db").absolutePath}"
        val config = MainConfig(importSources = ImportSourcesConfig(husksync = ImportSourceConfig("MYSQL", SqlServerConfig(host = "db.example"))))
        val dataFolder = File(dir, "plugins/Ashlar-Inventories").apply { mkdirs() }
        plugin = mockk(relaxed = true) {
            every { this@mockk.configManager.mainConfig } returns config
            every { this@mockk.plugin.dataFolder } returns dataFolder
        }
        DriverManager.getConnection(dbUrl).use { conn ->
            conn.createStatement().use {
                it.execute("CREATE TABLE husksync_users (uuid char(36) NOT NULL UNIQUE, username varchar(16) NOT NULL)")
                it.execute(
                    "CREATE TABLE husksync_user_data (version_uuid char(36) NOT NULL, player_uuid char(36) NOT NULL, " +
                        "timestamp datetime NOT NULL, save_cause varchar(32) NOT NULL, pinned boolean NOT NULL DEFAULT FALSE, " +
                        "data longblob NOT NULL)"
                )
                it.execute("INSERT INTO husksync_users VALUES ('$uuid', 'Wanderer')")
            }
        }
    }

    @AfterEach
    fun tearDown() {
        MockBukkit.unmock()
    }

    private fun source(serverVersion: String = "1.21.4") = HuskSyncImportSource(
        plugin,
        connect = { DriverManager.getConnection(dbUrl) },
        decodeItem = { tag ->
            decoded += tag
            ItemStack(Material.matchMaterial(tag["id"] as String)!!, (tag["count"] as Number).toInt())
        },
        serverVersion = { serverVersion },
        serverDataVersion = { 4189 }
    )

    private fun snapshot(
        mcVersion: String = "1.21.4",
        format: Int = 5,
        platform: String = "bukkit",
        inventory: String = """{items:{size:41,items:[{id:"minecraft:diamond",count:3},{},""" +
            """{Slot:36,id:"minecraft:iron_boots",count:1},{Slot:39,id:"minecraft:iron_helmet",count:1},""" +
            """{Slot:40,id:"minecraft:shield",count:1}]},held_item_slot:0}"""
    ): String {
        val data = JsonObject().apply {
            addProperty("husksync:inventory", inventory)
            addProperty("husksync:ender_chest", """{size:27,items:[{Slot:5,id:"minecraft:emerald",count:7}]}""")
            addProperty("husksync:health", """{"health":14.5,"health_scale":20.0,"is_health_scaled":false}""")
            addProperty("husksync:hunger", """{"food_level":17,"saturation":2.5,"exhaustion":0.25}""")
            addProperty("husksync:experience", """{"total_experience":350,"exp_level":12,"exp_progress":0.5}""")
            addProperty("husksync:game_mode", """{"game_mode":"ADVENTURE"}""")
            addProperty("husksync:flight_status", """{"allow_flight":true,"is_flying":false}""")
            addProperty(
                "husksync:attributes",
                """{"attributes":[{"name":"minecraft:max_health","baseValue":24.0,"modifiers":[]}]}"""
            )
            addProperty(
                "husksync:potion_effects",
                JsonArray().apply {
                    add(JsonObject().apply {
                        addProperty("type", "minecraft:speed"); addProperty("amplifier", 1); addProperty("duration", 600)
                        addProperty("is_ambient", false); addProperty("show_particles", true); addProperty("has_icon", true)
                    })
                }.toString()
            )
        }
        return JsonObject().apply {
            addProperty("id", UUID.randomUUID().toString())
            addProperty("pinned", false)
            addProperty("timestamp", "2026-01-01T00:00:00Z")
            addProperty("save_cause", "DISCONNECT")
            addProperty("server_name", "survival")
            addProperty("minecraft_version", mcVersion)
            addProperty("platform_type", platform)
            addProperty("format_version", format)
            add("data", data)
        }.toString()
    }

    private fun store(json: String, timestamp: String, compress: Boolean = true) {
        val bytes = json.toByteArray().let { if (compress) Snappy.compress(it) else it }
        DriverManager.getConnection(dbUrl).use { conn ->
            conn.prepareStatement("INSERT INTO husksync_user_data VALUES (?, ?, ?, 'DISCONNECT', 0, ?)").use {
                it.setString(1, UUID.randomUUID().toString())
                it.setString(2, uuid.toString())
                it.setString(3, timestamp)
                it.setBytes(4, bytes)
                it.executeUpdate()
            }
        }
    }

    @Test
    @DisplayName("the newest compressed snapshot is imported with items in the right slots and the player's state")
    fun importsNewestSnapshot() {
        store(snapshot(inventory = """{items:{size:41,items:[{id:"minecraft:dirt",count:1}]}}"""), "2025-01-01 00:00:00")
        store(snapshot(), "2026-01-01 00:00:00")
        val source = source()

        assertTrue(source.isAvailable)
        assertEquals(listOf(uuid), source.getPlayers())
        val data = source.getPlayerData(uuid, "husksync", null)!!

        assertEquals("Wanderer", data.playerName)
        assertEquals(Material.DIAMOND, data.mainInventory[0]?.type)
        assertEquals(3, data.mainInventory[0]?.amount)
        assertEquals(setOf(0), data.mainInventory.keys)
        assertEquals(Material.IRON_BOOTS, data.armorInventory[0]?.type)
        assertEquals(Material.IRON_HELMET, data.armorInventory[3]?.type)
        assertEquals(Material.SHIELD, data.offhand?.type)
        assertEquals(Material.EMERALD, data.enderChest[5]?.type)
        assertEquals(14.5, data.health)
        assertEquals(24.0, data.maxHealth)
        assertEquals(17, data.foodLevel)
        assertEquals(12, data.level)
        assertEquals(350, data.totalExperience)
        assertEquals(0.5f, data.experience)
        assertEquals(GameMode.ADVENTURE, data.gameMode)
        assertTrue(data.allowFlight)
        assertEquals(1, data.potionEffects.size)
        assertEquals(600, data.potionEffects[0].duration)
        // Items carry the snapshot's data version so Paper upgrades them from there.
        assertTrue(decoded.all { it["DataVersion"] == 4189 && "Slot" !in it }, decoded.toString())
    }

    @Test
    @DisplayName("an uncompressed snapshot from an older release uses that release's data version")
    fun plainOlderSnapshot() {
        store(snapshot(mcVersion = "1.20.1"), "2026-01-01 00:00:00", compress = false)

        val data = source().getPlayerData(uuid, "husksync", GameMode.SURVIVAL)!!

        assertEquals(GameMode.SURVIVAL, data.gameMode, "the requested gamemode wins")
        assertTrue(decoded.isNotEmpty() && decoded.all { it["DataVersion"] == 3465 }, decoded.toString())
    }

    @Test
    @DisplayName("snapshots this importer cannot read are refused, not imported half-empty")
    fun refusesUnreadable() {
        val source = source()
        for (json in listOf(snapshot(format = 3), snapshot(platform = "fabric"), snapshot(mcVersion = "1.99"))) {
            store(json, "2026-01-01 00:00:00")
            assertNull(source.getPlayerData(uuid, "husksync", null), json)
            DriverManager.getConnection(dbUrl).use { it.createStatement().execute("DELETE FROM husksync_user_data") }
        }
        assertNull(source.getPlayerData(uuid, "other-group", null))
    }

    @Test
    @DisplayName("without a configured host, HuskSync's own config.yml is used; without either the source is unavailable")
    fun settingsFallback() {
        every { plugin.configManager.mainConfig } returns MainConfig()
        assertFalse(source().isAvailable)

        File(dir, "plugins/HuskSync").mkdirs()
        File(dir, "plugins/HuskSync/config.yml").writeText(
            """
            database:
              type: MARIADB
              credentials:
                host: maria.example
                port: 3307
                database: hs
                username: u
                password: p
                parameters: '?useSSL=false'
              table_names:
                users: hs_users
                user_data: hs_data
            """.trimIndent()
        )
        val settings = source().settings()!!
        assertEquals("maria.example", settings.database.config.host)
        assertEquals(3307, settings.database.config.port)
        assertEquals("useSSL=false", settings.database.config.properties)
        assertEquals("hs_users", settings.usersTable)
        assertEquals("hs_data", settings.userDataTable)
    }
}
