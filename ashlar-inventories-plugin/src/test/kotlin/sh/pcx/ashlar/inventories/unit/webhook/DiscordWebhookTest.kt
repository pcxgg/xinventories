package sh.pcx.ashlar.inventories.unit.webhook

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.WebhookConfig
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.webhook.DiscordWebhook
import java.util.Collections
import java.util.logging.Logger

@DisplayName("Discord webhook sender")
class DiscordWebhookTest {

    private val posted = Collections.synchronizedList(mutableListOf<String>())
    private val answers = ArrayDeque<Pair<Int, String>>()
    private var now = 0L
    private lateinit var webhook: DiscordWebhook
    private val config = WebhookConfig(enabled = true, url = "https://discord.example/api/webhooks/1/x", maxPerMinute = 3)
    private val template = WebhookConfig.Template("{player} did it", "**{player}** {what}", 0x123456)

    @BeforeEach
    fun setUp() {
        Logging.init(Logger.getLogger("DiscordWebhookTest"), false)
        webhook = DiscordWebhook(
            transport = { _, json -> posted += json; synchronized(answers) { answers.removeFirstOrNull() } ?: (204 to "") },
            clock = { now }
        )
    }

    @AfterEach
    fun tearDown() = webhook.close(5_000)

    private fun send(player: String = "Steve") = webhook.send(config, "test", template, mapOf("player" to player, "what" to "x"))

    @Test
    fun `the body is an embed with mentions off and escaped values`() {
        val body = DiscordWebhook.body(config, template, mapOf("player" to "@everyone *bold*\n\"q\"", "what" to "ok"))
        assertTrue(body.contains("\"allowed_mentions\":{\"parse\":[]}"), body)
        assertTrue(body.contains("\"username\":\"Ashlar Inventories\""), body)
        assertTrue(body.contains("\"color\":1193046"), body)
        assertTrue(body.contains("\"title\":\"\\\\@everyone \\\\*bold\\\\* \\\"q\\\" did it\""), body)
        assertFalse(body.contains("footer"), body)
    }

    @Test
    fun `unknown placeholders stay as written`() {
        assertEquals("a {nope} b", DiscordWebhook.fill("a {nope} {x}", mapOf("x" to "b")))
    }

    @Test
    fun `at most max-per-minute messages go out, and the next one says how many were dropped`() {
        repeat(3) { assertTrue(send()) }
        assertFalse(send())
        assertFalse(send())
        now += 60_000
        assertTrue(send())
        webhook.close(5_000)
        assertEquals(4, posted.size)
        assertFalse(posted[2].contains("footer"))
        assertTrue(posted[3].contains("2 earlier message(s) were not sent"), posted[3])
    }

    @Test
    fun `nothing is sent while webhooks are off or have no URL`() {
        assertFalse(webhook.send(config.copy(enabled = false), "t", template, emptyMap()))
        assertFalse(webhook.send(config.copy(url = ""), "t", template, emptyMap()))
        webhook.close(5_000)
        assertTrue(posted.isEmpty())
    }

    @Test
    fun `a rate-limited post is retried once after Discord's retry_after`() {
        answers += 429 to "{\"retry_after\": 0.05}"
        assertTrue(send())
        webhook.close(5_000)
        assertEquals(2, posted.size)
    }

    @Test
    fun `a failing transport drops the message without throwing`() {
        val failing = DiscordWebhook(transport = { _, _ -> throw java.io.IOException("down") }, clock = { now })
        assertTrue(failing.send(config, "t", template, emptyMap()))
        failing.close(5_000)
    }

    @Test
    fun `retry_after is read in seconds`() {
        assertEquals(1500, DiscordWebhook.retryAfterMs("{\"retry_after\":1.5}"))
        assertEquals(1000, DiscordWebhook.retryAfterMs(null))
    }

    @Test
    fun `colours and URLs are checked`() {
        assertEquals(0xE67E22, WebhookConfig.parseColor("#E67E22"))
        assertEquals(0xE67E22, WebhookConfig.parseColor("E67E22"))
        assertEquals(42, WebhookConfig.parseColor("42"))
        assertNull(WebhookConfig.parseColor("red"))
        assertNull(WebhookConfig.parseColor("#1000000"))
        assertTrue(WebhookConfig.isValidUrl("https://discord.com/api/webhooks/1/abc"))
        assertFalse(WebhookConfig.isValidUrl("discord.com/api"))
        assertFalse(WebhookConfig.isValidUrl("ftp://x/y"))
    }
}
