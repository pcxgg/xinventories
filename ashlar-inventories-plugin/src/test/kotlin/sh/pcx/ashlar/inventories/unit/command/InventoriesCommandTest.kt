package sh.pcx.ashlar.inventories.unit.command

import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.command.CommandManager
import sh.pcx.ashlar.inventories.internal.command.InventoriesCommand
import sh.pcx.ashlar.inventories.internal.command.InventoriesCommandGen
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.mortar.core.command.CommandTree
import sh.pcx.mortar.testkit.CommandTreeContract

/** `/ashinv`: Mortar's tree says of every subcommand what the subcommand itself does. */
@DisplayName("/ashinv")
class InventoriesCommandTest : CommandTreeContract() {

    private val tree = InventoriesCommandGen.tree(InventoriesCommand(mockk(relaxed = true)))

    override fun trees(): List<CommandTree> = listOf(tree)

    @Test
    fun `the names of 1_x are aliases`() {
        assertEquals("ashinv", tree.name())
        assertEquals(listOf("xinventories", "xinv", "xi"), tree.aliases())
    }

    @Test
    fun `every subcommand is in the tree with its aliases and permission, and nothing else is`() {
        val manager = CommandManager(mockk<MockedPlugin>(relaxed = true)).apply { initialize() }
        val expected = manager.getAllSubcommands().associate { it.name to (it.aliases.toSet() to it.permission) }
        val actual = tree.subs().associate { sub -> 
            val word = sub.tokens().first()
            // Without a permission of its own a subcommand needs the root's.
            word.name() to (word.alternates().toSet() to sub.permission().ifEmpty { tree.permission() })
        }
        assertEquals(expected.toSortedMap(), actual.toSortedMap())
    }

    @Test
    fun `a line is split into words as 1_x did`() {
        assertArrayEquals(emptyArray(), CommandManager.words(null))
        assertArrayEquals(emptyArray(), CommandManager.words("  "))
        assertArrayEquals(arrayOf("create", "x"), CommandManager.words(" create  x "))
        assertArrayEquals(arrayOf(""), CommandManager.typedWords(""))
        assertArrayEquals(arrayOf("create", ""), CommandManager.typedWords("create "))
        assertArrayEquals(arrayOf("create", "x"), CommandManager.typedWords("create x"))
    }
}
