package sh.pcx.ashlar.inventories.unit.command

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.bukkit.command.CommandSender
import org.bukkit.plugin.PluginDescriptionFile
import org.bukkit.plugin.java.JavaPlugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.XInventories
import sh.pcx.ashlar.inventories.internal.command.subcommand.ChangelogCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.LanguageCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.ReportCommand
import sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand
import sh.pcx.ashlar.inventories.internal.config.MainConfig
import sh.pcx.ashlar.inventories.internal.config.ServiceConfig
import sh.pcx.ashlar.inventories.internal.pcxapi.ErrorReports
import sh.pcx.ashlar.inventories.internal.pcxapi.PcxService
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceClient
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.unit.pcxapi.PluginInfoTest
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import java.util.logging.Logger

/**
 * /xinv changelog, /xinv language download and /xinv report against a local HTTP server standing
 * in for api.pcx.sh.
 */
@DisplayName("PCX service commands")
class ServiceCommandsTest {

    @TempDir
    lateinit var folder: File

    /** One answer per path prefix: status, body, headers. */
    private data class Answer(val status: Int, val body: String, val headers: Map<String, String> = emptyMap())

    private lateinit var server: HttpServer
    private val answers = linkedMapOf<String, Answer>()
    private val requests = CopyOnWriteArrayList<String>()
    private val posted = AtomicReference<String>()

    private val plugin = mockk<XInventories>(relaxed = true)
    private val javaPlugin = mockk<JavaPlugin>(relaxed = true)
    private val messages = mockk<MessageService>(relaxed = true)
    private val console = mockk<CommandSender>(relaxed = true)
    private var config = MainConfig()
    private lateinit var pcx: PcxService

    /** Every message sent: key and placeholders. */
    private val sent = mutableListOf<Pair<String, Map<String, String>>>()
    private val keys get() = sent.map { it.first }

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("ServiceCommandsTest"), false)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { answer(it) }
        server.start()

        val description = PluginDescriptionFile("xInventories", "1.3.0", "sh.pcx.ashlar.inventories.XInventories")
        every { javaPlugin.description } returns description
        every { javaPlugin.dataFolder } returns folder
        every { javaPlugin.server.bukkitVersion } returns "26.3-R0.1-SNAPSHOT"
        every { javaPlugin.server.version } returns "test"
        every { plugin.plugin } returns javaPlugin
        every { plugin.configManager.mainConfig } answers { config }
        @Suppress("UNCHECKED_CAST")
        val capture: io.mockk.MockKAnswerScope<Unit, Unit>.(io.mockk.Call) -> Unit = {
            val placeholders = (it.invocation.args[2] as Array<Pair<String, String>>).toMap()
            sent += (it.invocation.args[1] as String) to placeholders
        }
        every { messages.send(any(), any(), *anyVararg()) } answers capture
        every { messages.sendRaw(any(), any(), *anyVararg()) } answers capture
        every { plugin.serviceManager.messageService } returns messages

        pcx = PcxService(plugin, "http://127.0.0.1:${server.address.port}")
        every { plugin.serviceManager.pcxService } returns pcx
    }

    @AfterEach
    fun tearDown() {
        pcx.client.close()
        server.stop(0)
    }

    private fun answer(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        requests += "${exchange.requestMethod} $path"
        if (exchange.requestMethod == "POST") posted.set(String(exchange.requestBody.readAllBytes(), Charsets.UTF_8))
        val answer = answers.entries.firstOrNull { path.startsWith(it.key) }?.value ?: Answer(404, "{}")
        answer.headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
        val bytes = answer.body.toByteArray(Charsets.UTF_8)
        exchange.sendResponseHeaders(answer.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
        exchange.close()
    }

    private fun run(command: Subcommand, vararg args: String) = runBlocking { command.execute(plugin, console, arrayOf(*args)) }

    private fun translation(text: String) = Answer(200, text, mapOf("X-Pcx-Sha256" to ServiceClient.sha256(text.toByteArray())))

    // ------------------------------------------------------------------ changelog

    @Test
    fun `changelog asks the service when nothing is known yet and lists the releases`() {
        answers["/v1/plugins/xinventories"] = Answer(200, PluginInfoTest.EXAMPLE)
        run(ChangelogCommand())
        assertEquals(
            listOf("changelog-header", "changelog-release", "changelog-note", "changelog-note", "changelog-release", "changelog-note"),
            keys
        )
        assertEquals(mapOf("version" to "1.3.0"), sent[0].second)
        assertEquals(mapOf("version" to "1.2.0", "date" to "2026-12-05"), sent[1].second)

        sent.clear()
        run(ChangelogCommand())
        assertEquals(1, requests.size, "the second time uses the answer it has")
        assertEquals("changelog-header", keys.first())
    }

    @Test
    fun `changelog says so when the service cannot be reached or lists nothing`() {
        run(ChangelogCommand())
        assertEquals(listOf("service-unreachable"), keys)

        answers["/v1/plugins/xinventories"] = Answer(200, """{"latest": "1.3.0", "changelog": []}""")
        sent.clear()
        run(ChangelogCommand())
        assertEquals(listOf("changelog-header", "changelog-empty"), keys)

        sent.clear()
        run(ChangelogCommand(), "extra")
        assertEquals(listOf("invalid-syntax"), keys)
    }

    // ------------------------------------------------------------------ language download

    @Test
    fun `a translation is downloaded, checked and saved, and the same one again changes nothing`() {
        val text = "messages:\n  no-permission: \"<red>Keine Berechtigung.\"\n"
        answers["/v1/plugins/xinventories/translations/pt_br"] = translation(text)

        run(LanguageCommand(), "download", "PT_BR")

        assertEquals(listOf("language-downloading", "language-saved"), keys)
        assertEquals(mapOf("file" to "messages_pt_br.yml", "code" to "pt_br"), sent[1].second)
        assertTrue(File(folder, "messages_pt_br.yml").readText().endsWith(text))

        sent.clear()
        run(LanguageCommand(), "download", "pt_br")
        assertEquals(listOf("language-downloading", "language-unchanged"), keys)
    }

    @Test
    fun `an up-to-date download still removes another spelling of the file and says so`() {
        val text = "messages:\n  no-permission: \"<red>Sem permissao.\"\n"
        answers["/v1/plugins/xinventories/translations/pt_br"] = translation(text)
        run(LanguageCommand(), "download", "pt_br")
        File(folder, "messages_pt-BR.yml").writeText("messages:\n  no-permission: \"escrito a mao\"\n")

        sent.clear()
        run(LanguageCommand(), "download", "pt_br")

        assertEquals(listOf("language-downloading", "language-unchanged", "language-duplicate-removed", "language-backup"), keys)
        assertEquals(mapOf("file" to "messages_pt-BR.yml", "kept" to "messages_pt_br.yml"), sent[2].second)
        assertFalse(File(folder, "messages_pt-BR.yml").exists())
        assertTrue(File(folder, sent[3].second.getValue("backup")).readText().contains("escrito a mao"))
    }

    @Test
    fun `replacing the language in use, or an edited file, says what happened`() {
        config = MainConfig(language = "de")
        File(folder, "messages_de.yml").writeText("messages:\n  no-permission: \"selbst geschrieben\"\n")
        answers["/v1/plugins/xinventories/translations/de"] = translation("messages:\n  no-permission: \"Nein.\"\n")

        run(LanguageCommand(), "download", "de")

        assertEquals(listOf("language-downloading", "language-saved-current", "language-backup"), keys)
        assertTrue(File(folder, sent[2].second.getValue("backup")).readText().contains("selbst geschrieben"))
    }

    @Test
    fun `english, a bad code, a missing translation and a tampered file are refused`() {
        run(LanguageCommand(), "download", "en")
        run(LanguageCommand(), "download", "../config")
        run(LanguageCommand(), "fetch", "de")
        assertEquals(listOf("language-english", "language-failed", "invalid-syntax"), keys)
        assertTrue(requests.isEmpty(), "nothing was asked")

        sent.clear()
        run(LanguageCommand(), "download", "xx")
        assertEquals(listOf("language-downloading", "language-failed"), keys)
        assertEquals("there is no 'xx' translation", sent[1].second["error"])

        answers["/v1/plugins/xinventories/translations/de"] = Answer(200, "messages: {}\n", mapOf("X-Pcx-Sha256" to "0".repeat(64)))
        sent.clear()
        run(LanguageCommand(), "download", "de")
        assertEquals("language-failed", keys.last())
        assertFalse(File(folder, "messages_de.yml").exists(), "nothing was saved")
    }

    // ------------------------------------------------------------------ report

    @Test
    fun `a report is shown first, written to the preview file, and sent only on confirm`() {
        File(folder, "config.yml").writeText("storage:\n  mysql:\n    password: \"hunter2\"\n    port: 3306\n")
        val logger = Logger.getAnonymousLogger().apply { useParentHandlers = false; addHandler(pcx.reports.handler()) }
        logger.log(java.util.logging.Level.SEVERE, "database gone", IllegalStateException("boom"))

        run(ReportCommand(), "after", "reload")

        assertEquals(
            listOf("report-header", "report-summary", "report-error", "report-config", "report-notes", "report-file", "report-confirm"),
            keys
        )
        assertTrue(requests.isEmpty(), "nothing is sent before the confirm")
        assertEquals("after reload", sent[4].second["notes"])
        assertTrue(sent[2].second.getValue("error").contains("database gone"))
        assertEquals("plugins/${folder.name}/${ErrorReports.PREVIEW_FILE}", sent[5].second["file"])
        val preview = File(folder, ErrorReports.PREVIEW_FILE).readText()
        assertFalse(preview.contains("hunter2"))

        answers["/v1/reports"] = Answer(201, """{"id":"abc","url":"https://paste.pcx.sh/abc","expires":"x"}""")
        sent.clear()
        run(ReportCommand(), "confirm")
        assertEquals(listOf("report-sending", "report-sent"), keys)
        assertEquals("https://paste.pcx.sh/abc", sent[1].second["url"])
        assertEquals(listOf("POST /v1/reports"), requests)
        assertFalse(posted.get().contains("hunter2"))
        assertTrue(posted.get().contains("\"notes\":\"after reload\""))

        sent.clear()
        run(ReportCommand(), "confirm")
        assertEquals(listOf("report-nothing-pending"), keys, "a report is sent once")
    }

    @Test
    fun `a rate-limited or failed report says so`() {
        File(folder, "config.yml").writeText("debug: false\n")
        answers["/v1/reports"] = Answer(429, "{}", mapOf("Retry-After" to "42"))
        run(ReportCommand())
        sent.clear()
        run(ReportCommand(), "confirm")
        assertEquals(listOf("report-sending", "report-rate-limited"), keys)
        assertEquals(mapOf("seconds" to "42"), sent[1].second)

        answers["/v1/reports"] = Answer(500, "{}")
        run(ReportCommand())
        sent.clear()
        run(ReportCommand(), "confirm")
        assertEquals(listOf("report-sending", "report-failed"), keys)
    }

    // ------------------------------------------------------------------ switches

    @Test
    fun `each command is there only while its switch and the master switch are on`() {
        val commands = listOf(ChangelogCommand(), LanguageCommand(), ReportCommand())
        assertTrue(commands.all { it.isEnabled(plugin) })
        config = MainConfig(service = ServiceConfig(changelog = false, languages = false, reports = false))
        assertTrue(commands.none { it.isEnabled(plugin) })
        config = MainConfig(service = ServiceConfig(enabled = false))
        assertTrue(commands.none { it.isEnabled(plugin) })
    }

    @Test
    fun `a switched-off command names the switch to turn on, the master switch first`() {
        val commands = listOf(ChangelogCommand(), LanguageCommand(), ReportCommand())
        assertEquals(listOf(null, null, null), commands.map { it.offSwitch(plugin) })
        config = MainConfig(service = ServiceConfig(changelog = false, languages = false, reports = false))
        assertEquals(
            listOf("service.changelog", "service.languages", "service.reports"),
            commands.map { it.offSwitch(plugin) }
        )
        config = MainConfig(service = ServiceConfig(enabled = false, reports = false))
        assertEquals(List(3) { "service.enabled" }, commands.map { it.offSwitch(plugin) })
    }

    @Test
    fun `a report names the Minecraft version, not Bukkit's version string`() {
        // No platform bridge answers in a unit test, so Bukkit's "26.3-R0.1-SNAPSHOT" is cut.
        assertEquals("26.3", pcx.minecraftVersion)
        assertEquals("26.3", pcx.environment().minecraftVersion)
        assertEquals("xinventories", pcx.environment().plugin)
        assertEquals("1.3.0", pcx.environment().pluginVersion)
    }

    @Test
    fun `the commands use their own permissions`() {
        assertEquals(
            listOf("xinventories.changelog", "xinventories.language", "xinventories.report"),
            listOf(ChangelogCommand(), LanguageCommand(), ReportCommand()).map { it.permission }
        )
    }
}
