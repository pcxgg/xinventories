package sh.pcx.ashlar.inventories.unit.config

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig

/** One file name per language: messages_<code>.yml with the code in lower case and an underscore. */
@DisplayName("Language file names")
class LanguageFileNamesTest {

    @Test
    fun `every spelling of a code gives the same file`() {
        assertEquals("messages_pt_br.yml", MessagesConfig.fileName("pt-BR"))
        assertEquals("messages_pt_br.yml", MessagesConfig.fileName("pt_br"))
        assertEquals("messages_de.yml", MessagesConfig.fileName("DE"))
    }

    @Test
    fun `a file name gives its language`() {
        assertEquals("pt_br", MessagesConfig.codeOf("messages_pt-br.yml"))
        assertEquals("de", MessagesConfig.codeOf("messages_de.yml"))
        assertNull(MessagesConfig.codeOf("messages.yml"))
        assertNull(MessagesConfig.codeOf("messages_de.yml.backup-20261207-120000"))
    }

    @Test
    fun `when two files claim a language, the one under the standard name is read`() {
        val choice = MessagesConfig.chooseLanguageFiles(
            listOf("messages_pt_br.yml", "messages_pt-br.yml", "messages_de.yml", "messages_fr.yml")
        )
        assertEquals(mapOf("de" to "messages_de.yml", "fr" to "messages_fr.yml", "pt_br" to "messages_pt_br.yml"), choice.files)
        assertEquals(listOf("messages_pt-br.yml"), choice.ignored)
    }

    @Test
    fun `a language only under another spelling is still read`() {
        val choice = MessagesConfig.chooseLanguageFiles(listOf("messages_pt-BR.yml"))
        assertEquals(mapOf("pt_br" to "messages_pt-BR.yml"), choice.files)
        assertEquals(emptyList<String>(), choice.ignored)
    }

    @Test
    fun `when only other spellings claim a language, the first by name is read whatever the listing order`() {
        val names = listOf("messages_pt-br.yml", "messages_pt-BR.yml")
        for (order in listOf(names, names.reversed())) {
            val choice = MessagesConfig.chooseLanguageFiles(order)
            assertEquals(mapOf("pt_br" to "messages_pt-BR.yml"), choice.files)
            assertEquals(listOf("messages_pt-br.yml"), choice.ignored)
        }
    }
}
