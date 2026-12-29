package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.pcxapi.Secrets
import sh.pcx.ashlar.inventories.testsupport.freshConfig

@DisplayName("Secrets stripped from an error report's config")
class SecretsTest {

    @Test
    fun `passwords, accounts, addresses and links are stripped`() {
        val config = """
            # A comment that goes.
            debug: false
            webhooks:
              enabled: true
              url: "https://discord.com/api/webhooks/1/secret"
              username: "Bot"
            storage:
              type: "mysql"
              table-prefix: "x_"
              mysql:
                host: "db.example.org"
                port: 3306
                username: "root"
                password: "hunter2"
                properties:
                  sslKey: abc
                  serverTimezone: "UTC"
              pool:
                maximum-size: 2
            other:
              note: "contact admin@example.org"
              server: 10.0.0.5
              local: 127.0.0.1
              servers:
                - 192.168.1.20
                - lobby
              motd: |
                first line
                second line
              after: kept
        """.trimIndent()
        val stripped = Secrets.strip(config)
        for (secret in listOf(
            "discord.com", "hunter2", "db.example.org", "root", "abc", "Bot", "admin@example.org", "10.0.0.5",
            "192.168.1.20", "second line"
        )) {
            assertFalse(stripped.contains(secret), "$secret leaked:\n$stripped")
        }
        for (kept in listOf(
            "debug: false", "enabled: true", "type: \"mysql\"", "table-prefix: \"x_\"", "port: 3306",
            "serverTimezone: \"UTC\"", "maximum-size: 2", "local: 127.0.0.1", "- lobby", "after: kept"
        )) {
            assertTrue(stripped.contains(kept), "$kept lost:\n$stripped")
        }
        assertTrue(stripped.contains("password: ${Secrets.STRIPPED}"))
        assertFalse(stripped.contains("#"))
    }

    @Test
    fun `the bundled config keeps no password, host, url or redis secret`() {
        val stripped = Secrets.strip(freshConfig())
        for (line in stripped.lines()) {
            val key = line.trim().substringBefore(':')
            if (key in setOf("password", "host", "url", "username", "avatar-url")) {
                assertTrue(line.endsWith(Secrets.STRIPPED), line)
            }
        }
        assertTrue(stripped.contains("storage:"), "the sections stay readable")
    }

    @Test
    fun `a private section loses everything under it`() {
        assertEquals("credentials: ${Secrets.STRIPPED}\nafter: 1\n", Secrets.strip("credentials:\n  user: a\n  key: b\nafter: 1\n"))
    }

    @Test
    fun `keys are judged by their words not by substrings`() {
        assertTrue(Secrets.isPrivateKey("api-key"))
        assertTrue(Secrets.isPrivateKey("avatar-url"))
        assertTrue(Secrets.isPrivateKey("bot_token"))
        assertTrue(Secrets.isPrivateKey("dbPassword"))
        assertFalse(Secrets.isPrivateKey("keep-inventory"))
        assertFalse(Secrets.isPrivateKey("tooltip"))
        assertFalse(Secrets.isPrivateKey("table-prefix"))
    }

    @Test
    fun `an empty config is empty`() {
        assertEquals("", Secrets.strip(""))
        assertEquals("", Secrets.strip(null))
    }
}
