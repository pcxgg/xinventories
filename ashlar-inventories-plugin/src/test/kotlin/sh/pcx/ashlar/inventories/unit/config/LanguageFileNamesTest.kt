package sh.pcx.ashlar.inventories.unit.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.pcxapi.LanguageFiles

/** One file name per language: lang/<code>.yml with the code in lower case and an underscore. */
@DisplayName("Language file names")
class LanguageFileNamesTest {

    @Test
    fun `every spelling of a code gives the same file`() {
        assertEquals("lang/pt_br.yml", LanguageFiles.fileName("pt-BR"))
        assertEquals("lang/pt_br.yml", LanguageFiles.fileName("pt_br"))
        assertEquals("lang/de.yml", LanguageFiles.fileName("DE"))
    }
}
