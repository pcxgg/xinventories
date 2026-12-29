package sh.pcx.ashlar.inventories.testsupport

import io.mockk.every
import io.mockk.mockk
import org.bukkit.command.CommandSender
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.service.MessageService

/**
 * Gives a mocked plugin a real [MessageService] over the built-in English messages, so menus and
 * commands under test show the text a server shows. Returns the service.
 */
fun PluginContext.useRealMessages(config: MessagesConfig = MessagesConfig()): MessageService {
    // The managers are read outside `every`, so stubs a test made on them stay.
    val configManager = configManager
    every { configManager.messagesConfig } returns config
    val service = MessageService(this)
    val serviceManager = serviceManager
    every { serviceManager.messageService } returns service
    return service
}

/** [component] as the plain text a player reads. */
fun plain(component: Component?): String =
    component?.let { PlainTextComponentSerializer.plainText().serialize(it) }.orEmpty()

/** A console-like sender with every permission that records what it is sent, line by line, as plain text. */
fun recordingSender(lines: MutableList<String>): CommandSender = mockk(relaxed = true) {
    every { name } returns "CONSOLE"
    every { sendMessage(any<String>()) } answers { lines += firstArg<String>().split('\n') }
    every { sendMessage(any<Component>()) } answers { lines += plain(firstArg<Component>()).split('\n') }
    every { hasPermission(any<String>()) } returns true
}

/**
 * A [MessageService] that only answers raw English text from the built-in messages: for
 * reading a subcommand's [sh.pcx.ashlar.inventories.internal.command.subcommand.Subcommand.usage] and
 * description in tests that have no plugin to give one.
 */
fun englishRawMessages(): MessageService {
    val defaults = MessagesConfig.defaultMessages()
    return mockk(relaxed = true) {
        every { getRawFor(any(), any()) } answers { defaults[secondArg<String>()] ?: "Missing message: ${secondArg<String>()}" }
        every { getRaw(any()) } answers { defaults[firstArg<String>()] ?: "Missing message: ${firstArg<String>()}" }
    }
}
