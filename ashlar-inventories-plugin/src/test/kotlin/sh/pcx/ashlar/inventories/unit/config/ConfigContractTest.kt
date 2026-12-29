package sh.pcx.ashlar.inventories.unit.config

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.ConfigMigrator
import sh.pcx.ashlar.inventories.internal.import.HuskSyncImportSource
import sh.pcx.ashlar.inventories.internal.import.MpdbImportSource
import sh.pcx.ashlar.inventories.internal.service.ExpirationService
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.testkit.BukkitYaml
import sh.pcx.ashlar.inventories.testkit.ConfigContract
import sh.pcx.ashlar.inventories.testkit.RecordingYaml
import java.io.File
import java.util.logging.Logger

/** The kit's config contract on config.yml and ConfigManager, which reads it. */
@DisplayName("Config contract (config.yml)")
class ConfigContractTest : ConfigContract() {

    @TempDir
    lateinit var dataFolder: File

    private lateinit var plugin: XInventories
    private val scope = CoroutineScope(SupervisorJob())
    private lateinit var configManager: ConfigManager

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ConfigContractTest").apply { useParentHandlers = false }, false)
        plugin = mockk(relaxed = true)
        every { plugin.plugin } returns plugin
        every { plugin.dataFolder } returns dataFolder
        configManager = ConfigManager(plugin)
    }

    override fun bundled(): Map<*, *> = BukkitYaml.toMap(BukkitYaml.resource("config.yml"))

    /**
     * ConfigManager reads most of config.yml; the expiration settings and the import sources'
     * databases are read from Bukkit's copy of the file (`plugin.config`) by ExpirationService and
     * the HuskSync and MySQLPlayerDataBridge importers, so they read the same file here.
     */
    override fun read(file: Map<*, *>, asked: MutableSet<String>): List<String> {
        val problems = mutableListOf<String>()
        val yaml = RecordingYaml.of(file, asked)
        every { plugin.config } returns yaml
        configManager.readMainConfig(yaml, problems)
        ExpirationService(plugin, scope, mockk(relaxed = true), mockk(relaxed = true)).reload()
        HuskSyncImportSource(plugin).settings()
        MpdbImportSource(plugin).settings()
        return problems
    }

    /** The importers read the rest of their database settings only once a host is set. */
    override fun variants(bundled: Map<*, *>): List<Map<*, *>> = listOf(
        bundled,
        with(with(bundled, "import-sources.husksync.host", "db.example"), "import-sources.mpdb.host", "db.example")
    )

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    override fun migrationSteps(): List<IntArray> =
        ConfigMigrator(plugin).getRegisteredMigrations().map { intArrayOf(it.fromVersion, it.toVersion) }

    override fun currentVersion(): Int = ConfigMigrator.CURRENT_VERSION

    override fun versionKey(): String = ConfigMigrator.VERSION_KEY
}
