package sh.pcx.ashlar.inventories.unit.pcxapi

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import sh.pcx.ashlar.inventories.internal.pcxapi.LanguageFiles
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.BeforeEach
import java.io.File
import java.io.IOException

/** Saving a downloaded translation without losing an admin's edits. */
@DisplayName("Downloaded language files")
class LanguageFilesTest {

    @TempDir
    lateinit var folder: File

    private val v1 = "no-permission: \"<red>Keine Berechtigung.\"\n"
    private val v2 = "no-permission: \"<red>Das darfst du nicht.\"\n"

    @BeforeEach
    fun langFolder() {
        File(folder, "lang").mkdirs()
    }

    private fun file() = File(folder, "lang/de.yml").readText()

    @Test
    fun `a new file is written with its header`() {
        val saved = LanguageFiles.save(folder, "de", v1)
        assertEquals("lang/de.yml", saved.file)
        assertTrue(saved.backups.isEmpty())
        assertTrue(file().startsWith(LanguageFiles.HEADER))
        assertTrue(file().endsWith(v1))
        assertFalse(LanguageFiles.edited(file()))
    }

    @Test
    fun `an unedited download is replaced without a backup`() {
        LanguageFiles.save(folder, "de", v1)
        val saved = LanguageFiles.save(folder, "de", v2)
        assertTrue(saved.backups.isEmpty())
        assertTrue(file().endsWith(v2))
        assertEquals(1, File(folder, "lang").list()!!.size, "no backup and no temporary file left")
    }

    @Test
    fun `an edited file is kept as a backup first`() {
        LanguageFiles.save(folder, "de", v1)
        File(folder, "lang/de.yml").writeText(file() + "reloaded: \"Mein Text\"\n")

        val saved = LanguageFiles.save(folder, "de", v2)

        val backup = saved.backups.single()
        assertTrue(backup.startsWith("lang/de.yml.backup-"), backup)
        assertTrue(File(folder, backup).readText().contains("Mein Text"))
        assertTrue(file().endsWith(v2))
    }

    @Test
    fun `a file the admin wrote themselves, or the bundled one, is kept as a backup`() {
        File(folder, "lang/de.yml").writeText("no-permission: \"selbst geschrieben\"\n")
        assertEquals(1, LanguageFiles.save(folder, "de", v1).backups.size)
    }

    @Test
    fun `the same download twice changes nothing`() {
        LanguageFiles.save(folder, "de", v1)
        assertTrue(LanguageFiles.save(folder, "de", v1).unchanged)
    }

    @Test
    fun `text that is not YAML is never written`() {
        assertThrows<IOException> { LanguageFiles.save(folder, "de", "a: [unclosed\n") }
        assertFalse(File(folder, "lang/de.yml").exists())
    }

    @Test
    fun `a code typed with a hyphen or capitals is saved under one name`() {
        assertEquals("lang/pt_br.yml", LanguageFiles.save(folder, "pt-BR", v1).file)
        assertEquals("lang/pt_br.yml", LanguageFiles.save(folder, "pt_br", v2).file)
        assertEquals(listOf("pt_br.yml"), File(folder, "lang").list()!!.toList())
    }

    @Test
    fun `another file for the same language is moved aside, an edited one kept as a backup`() {
        File(folder, "lang/pt-br.yml").writeText("no-permission: \"escrito a mao\"\n")

        val saved = LanguageFiles.save(folder, "pt_br", v1)

        assertFalse(File(folder, "lang/pt-br.yml").exists(), "only one file names the language")
        assertTrue(File(folder, "lang/pt_br.yml").readText().endsWith(v1))
        val backup = saved.backups.single()
        assertTrue(backup.startsWith("lang/pt-br.yml.backup-"), backup)
        assertTrue(File(folder, backup).readText().contains("escrito a mao"))
    }

    @Test
    fun `an unedited download under the other spelling is replaced without a backup`() {
        LanguageFiles.save(folder, "de", v1)
        File(folder, "lang/de.yml").renameTo(File(folder, "lang/DE.yml"))

        val saved = LanguageFiles.save(folder, "de", v1)

        assertFalse(saved.unchanged, "the other file had to go")
        assertTrue(saved.backups.isEmpty())
        assertEquals(listOf("de.yml"), File(folder, "lang").list()!!.toList())
    }

    @Test
    fun `a current file stays unchanged while another spelling of it is removed, an edited one backed up`() {
        LanguageFiles.save(folder, "pt_br", v1)
        File(folder, "lang/pt-br.yml").writeText("no-permission: \"escrito a mao\"\n")
        val before = File(folder, "lang/pt_br.yml").readText()

        val saved = LanguageFiles.save(folder, "pt_br", v1)

        assertTrue(saved.unchanged, "the standard file already held this text")
        assertEquals(listOf("lang/pt-br.yml"), saved.removed)
        assertEquals(before, File(folder, "lang/pt_br.yml").readText())
        assertFalse(File(folder, "lang/pt-br.yml").exists())
        val backup = saved.backups.single()
        assertTrue(backup.startsWith("lang/pt-br.yml.backup-"), backup)
        assertTrue(File(folder, backup).readText().contains("escrito a mao"))
    }

    @Test
    fun `a translation in the layout of 1_x is converted`() {
        LanguageFiles.save(
            folder, "de",
            "prefix: \"<gray>[Inv] \"\nmessages:\n  no-versions-found: \"<red>Nichts für {player} in {group}, siehe <seite>\"\n  gone-since: \"x\"\n"
        )
        val yaml = YamlConfiguration().apply { loadFromString(file()) }
        assertEquals(setOf("prefix", "no-versions-found"), yaml.getKeys(false))
        assertEquals("<red>Nichts für <player> in <group>, siehe \\<seite>", yaml.getString("no-versions-found"))
    }
}
