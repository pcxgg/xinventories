package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.config.MessagesConfig
import sh.pcx.ashlar.inventories.internal.pcxapi.LanguageFiles
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceClient
import java.util.Locale

/**
 * `/ashinv language download <code>`: fetches a translation of the messages from the PCX service,
 * checks it against its SHA-256 and saves it as `messages_<code>.yml`, the code in lower case with
 * an underscore (`pt-BR` -> `messages_pt_br.yml`; an edited copy is backed up first), and removes
 * another file for the same language (`messages_pt-br.yml`), even when the file is already current. Nothing changes until the admin sets `language` or reloads. Behind
 * `service.languages`.
 */
class LanguageCommand : Subcommand {

    override val name = "language"
    override val permission = "ashlar.inventories.language"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-language")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-language")

    override fun isEnabled(plugin: PluginContext): Boolean = plugin.configManager.mainConfig.service.languagesOn

    override fun offSwitch(plugin: PluginContext): String? =
        plugin.configManager.mainConfig.service.let { it.offSwitch("languages", it.languages) }

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        if (args.size != 2 || !args[0].equals("download", ignoreCase = true)) {
            messages.send(sender, "invalid-syntax", "usage" to usage(messages, sender))
            return true
        }
        val code = MessagesConfig.normalize(args[1])
        if (code == MessagesConfig.ENGLISH) {
            messages.send(sender, "language-english")
            return true
        }
        if (!ServiceClient.LANGUAGE_CODE.matches(code)) {
            messages.send(sender, "language-failed", "code" to args[1], "error" to messages.getRawFor(sender, "language-not-a-code"))
            return true
        }
        messages.send(sender, "language-downloading", "code" to code)
        val folder = plugin.plugin.dataFolder
        val saved = try {
            val file = plugin.serviceManager.pcxService.client.translation(code).await()
            withContext(Dispatchers.IO) { LanguageFiles.save(folder, code, file.text) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            messages.send(sender, "language-failed", "code" to code, "error" to ServiceFailures.describe(e))
            return true
        }
        val current = plugin.configManager.mainConfig.language == code
        when {
            saved.unchanged -> messages.send(sender, "language-unchanged", "file" to saved.file)
            current -> messages.send(sender, "language-saved-current", "file" to saved.file, "code" to code)
            else -> messages.send(sender, "language-saved", "file" to saved.file, "code" to code)
        }
        saved.removed.forEach { messages.send(sender, "language-duplicate-removed", "file" to it, "kept" to saved.file) }
        saved.backups.forEach { messages.send(sender, "language-backup", "backup" to it) }
        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> =
        if (args.size == 1) listOf("download").filter { it.startsWith(args[0].lowercase(Locale.ROOT)) } else emptyList()
}
