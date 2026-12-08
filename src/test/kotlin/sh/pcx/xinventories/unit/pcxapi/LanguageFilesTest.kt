package sh.pcx.xinventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import sh.pcx.xinventories.internal.pcxapi.LanguageFiles
import java.io.File
import java.io.IOException

/** Saving a downloaded translation without losing an admin's edits. */
@DisplayName("Downloaded language files")
class LanguageFilesTest {

    @TempDir
    lateinit var folder: File

    private val v1 = "messages:\n  no-permission: \"<red>Keine Berechtigung.\"\n"
    private val v2 = "messages:\n  no-permission: \"<red>Das darfst du nicht.\"\n"

    private fun file() = File(folder, "messages_de.yml").readText()

    @Test
    fun `a new file is written with its header`() {
        val saved = LanguageFiles.save(folder, "de", v1)
        assertEquals("messages_de.yml", saved.file)
        assertNull(saved.backup)
        assertTrue(file().startsWith(LanguageFiles.HEADER))
        assertTrue(file().endsWith(v1))
        assertFalse(LanguageFiles.edited(file()))
    }

    @Test
    fun `an unedited download is replaced without a backup`() {
        LanguageFiles.save(folder, "de", v1)
        val saved = LanguageFiles.save(folder, "de", v2)
        assertNull(saved.backup)
        assertTrue(file().endsWith(v2))
        assertEquals(1, folder.listFiles()!!.size, "no backup and no temporary file left")
    }

    @Test
    fun `an edited file is kept as a backup first`() {
        LanguageFiles.save(folder, "de", v1)
        File(folder, "messages_de.yml").writeText(file() + "  reloaded: \"Mein Text\"\n")

        val saved = LanguageFiles.save(folder, "de", v2)

        assertTrue(saved.backup!!.startsWith("messages_de.yml.backup-"), saved.backup)
        assertTrue(File(folder, saved.backup!!).readText().contains("Mein Text"))
        assertTrue(file().endsWith(v2))
    }

    @Test
    fun `a file the admin wrote themselves, or the bundled one, is kept as a backup`() {
        File(folder, "messages_de.yml").writeText("messages:\n  no-permission: \"selbst geschrieben\"\n")
        assertNotNull(LanguageFiles.save(folder, "de", v1).backup)
    }

    @Test
    fun `the same download twice changes nothing`() {
        LanguageFiles.save(folder, "de", v1)
        assertTrue(LanguageFiles.save(folder, "de", v1).unchanged)
    }

    @Test
    fun `text that is not YAML is never written`() {
        assertThrows<IOException> { LanguageFiles.save(folder, "de", "a: [unclosed\n") }
        assertFalse(File(folder, "messages_de.yml").exists())
    }
}
