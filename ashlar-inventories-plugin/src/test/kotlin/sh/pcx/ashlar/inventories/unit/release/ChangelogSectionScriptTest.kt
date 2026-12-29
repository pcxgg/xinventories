package sh.pcx.ashlar.inventories.unit.release

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The release workflow takes the release notes from CHANGELOG.md with
 * .github/scripts/changelog-section.sh and stops when the section is missing, empty or Unreleased.
 */
class ChangelogSectionScriptTest {

    @TempDir
    lateinit var dir: File

    private val script = File("../.github/scripts/changelog-section.sh")

    private val changelog = """
        # Changelog

        ## [2.0.0] - Unreleased

        ### Added
        - next

        ## [1.9.0] - 2026-02-01

        ## [1.8.0] - 2026-01-01

        ### Fixed
        - a fix

        ## [1.7.0] - 2025-12-01

        - old
    """.trimIndent()

    private data class Result(val exit: Int, val out: String, val err: String)

    private fun run(version: String): Result {
        assumeTrue(File("/bin/bash").canExecute() || File("/usr/bin/bash").canExecute(), "needs bash")
        val file = File(dir, "CHANGELOG.md").apply { writeText(changelog) }
        val process = ProcessBuilder("bash", script.path, version, file.path).start()
        val out = process.inputStream.bufferedReader().readText()
        val err = process.errorStream.bufferedReader().readText()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        return Result(process.exitValue(), out, err)
    }

    @Test
    fun `prints the section up to the next version heading`() {
        val result = run("1.8.0")
        assertEquals(0, result.exit, result.err)
        assertEquals("### Fixed\n- a fix", result.out.trim())
    }

    @Test
    fun `the last section runs to the end of the file`() {
        val result = run("1.7.0")
        assertEquals(0, result.exit, result.err)
        assertEquals("- old", result.out.trim())
    }

    @Test
    fun `an empty section fails`() {
        val result = run("1.9.0")
        assertNotEquals(0, result.exit)
        assertTrue(result.err.contains("is empty"), result.err)
    }

    @Test
    fun `a section still marked Unreleased fails`() {
        val result = run("2.0.0")
        assertNotEquals(0, result.exit)
        assertTrue(result.err.contains("Unreleased"), result.err)
    }

    @Test
    fun `a version without a section fails, including a prefix of one`() {
        for (version in listOf("3.0.0", "1.8")) {
            val result = run(version)
            assertNotEquals(0, result.exit, version)
            assertTrue(result.err.contains("has no"), result.err)
        }
    }
}
