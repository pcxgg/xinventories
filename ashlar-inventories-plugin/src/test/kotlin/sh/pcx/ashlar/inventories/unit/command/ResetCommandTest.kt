package sh.pcx.ashlar.inventories.unit.command

import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.bukkit.entity.Player
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.testsupport.MockedPlugin
import sh.pcx.ashlar.inventories.internal.command.subcommand.ResetCommand
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.service.GroupService
import sh.pcx.ashlar.inventories.internal.service.InventoryService
import sh.pcx.ashlar.inventories.internal.service.MessageService
import sh.pcx.ashlar.inventories.internal.service.TemplateService

@DisplayName("ResetCommand")
class ResetCommandTest {

    private val plugin = mockk<MockedPlugin>(relaxed = true)
    private val groupService = mockk<GroupService>(relaxed = true)
    private val inventoryService = mockk<InventoryService>(relaxed = true)
    private val messageService = mockk<MessageService>(relaxed = true)
    private val templateService = mockk<TemplateService>(relaxed = true)
    private val player = mockk<Player>(relaxed = true)

    @BeforeEach
    fun setUp() {
        every { plugin.serviceManager.groupService } returns groupService
        every { plugin.serviceManager.inventoryService } returns inventoryService
        every { plugin.serviceManager.messageService } returns messageService
        every { plugin.serviceManager.templateService } returns templateService
        every { inventoryService.getCurrentGroup(player) } returns "survival"
        every { groupService.getGroup("creative") } returns Group(name = "creative")
    }

    @Test
    @DisplayName("a player cannot reset to the template of a group they are not in")
    fun refusesOtherGroup() = runTest {
        assertTrue(ResetCommand().execute(plugin, player, arrayOf("creative")))

        verify { messageService.send(player, "reset-wrong-group", "group" to "creative", "current" to "survival") }
        coVerify(exactly = 0) { templateService.applyTemplate(any(), any(), any(), any(), any()) }
    }

    @Test
    @DisplayName("without an argument the reset targets the group the player is in")
    fun defaultsToCurrentGroup() = runTest {
        every { groupService.getGroup("survival") } returns null

        ResetCommand().execute(plugin, player, emptyArray())

        verify { messageService.send(player, "group-not-found", "group" to "survival") }
        verify(exactly = 0) { messageService.send(player, "reset-wrong-group", *anyVararg()) }
    }
}
