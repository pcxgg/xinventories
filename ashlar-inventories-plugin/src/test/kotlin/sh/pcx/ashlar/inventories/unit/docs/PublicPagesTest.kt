package sh.pcx.ashlar.inventories.unit.docs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File

/** The public pages and the testing guide against what the code and the build have. */
@DisplayName("Public pages")
class PublicPagesTest {

    private fun read(path: String) = File("..", path).readText()

    @Test
    fun `the SpigotMC page has the status command and the protected mode the README describes`() {
        val page = read("spigot-resource.bbcode")
        assertTrue(page.contains("/ashinv status"), "spigot-resource.bbcode lists /ashinv status")
        assertTrue(page.contains("database is down"), "spigot-resource.bbcode describes running while storage is down")
        assertTrue(read("README.md").contains("### When storage cannot be reached"))
    }

    @Test
    fun `docs TESTING_md counts the LocalMode environments e2e_gradle declares`() {
        val build = read("ashlar-inventories-plugin/e2e.gradle")
        val named = Regex("""envs\.create\('([a-z]+)'""").findAll(build).count()
        val looped = Regex("""\[(\w+): \[e2e\w+Port, e2e\w+RconPort], (\w+): \[e2e\w+Port, e2e\w+RconPort]]\.each""")
            .find(build)?.let { 2 } ?: 0
        val words = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        assertTrue(
            read("docs/TESTING.md").contains("`ashlar-inventories-plugin/e2e.gradle` declares ${words[named + looped]} LocalMode environments"),
            "docs/TESTING.md should say ${words[named + looped]} environments"
        )
        // local, imports, myworlds, outage, folia, spigot, mysql, and paper2 and paper3 in a loop
        // (the matrix rows and the proxy environment are made in loops and with ProxyMode, and
        // the page lists them apart).
        assertEquals(9, named + looped)
    }
}
