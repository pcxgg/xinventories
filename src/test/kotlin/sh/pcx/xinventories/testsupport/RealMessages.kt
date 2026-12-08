package sh.pcx.xinventories.testsupport

import io.mockk.every
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import sh.pcx.xinventories.PluginContext
import sh.pcx.xinventories.internal.config.MessagesConfig
import sh.pcx.xinventories.internal.service.MessageService

/**
 * Gives a mocked plugin a real [MessageService] over the built-in English messages, so menus and
 * commands under test show the text a server shows. Returns the service.
 */
fun PluginContext.useRealMessages(config: MessagesConfig = MessagesConfig()): MessageService {
    every { configManager.messagesConfig } returns config
    val service = MessageService(this)
    every { serviceManager.messageService } returns service
    return service
}

/** [component] as the plain text a player reads. */
fun plain(component: Component?): String =
    component?.let { PlainTextComponentSerializer.plainText().serialize(it) }.orEmpty()
