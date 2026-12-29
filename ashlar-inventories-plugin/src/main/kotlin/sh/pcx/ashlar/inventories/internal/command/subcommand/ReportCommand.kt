package sh.pcx.ashlar.inventories.internal.command.subcommand

import sh.pcx.ashlar.inventories.internal.service.MessageService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.pcxapi.ErrorReports
import sh.pcx.ashlar.inventories.internal.pcxapi.ServiceException
import java.io.File

/**
 * `/ashinv report [notes]` prepares an error report (the plugin's last error, config.yml with
 * secrets stripped, the notes) and shows what it holds; `/ashinv report confirm` sends the one this
 * sender prepared, within five minutes. Nothing is sent without the confirm. Behind
 * `service.reports`.
 */
class ReportCommand : Subcommand {

    override val name = "report"
    override val permission = "ashlar.inventories.report"
    override fun usage(messages: MessageService, sender: CommandSender?): String = messages.getRawFor(sender, "usage-report")
    override fun description(messages: MessageService, sender: CommandSender?): String =
        messages.getRawFor(sender, "description-report")

    override fun isEnabled(plugin: PluginContext): Boolean = plugin.configManager.mainConfig.service.reportsOn

    override fun offSwitch(plugin: PluginContext): String? =
        plugin.configManager.mainConfig.service.let { it.offSwitch("reports", it.reports) }

    override suspend fun execute(plugin: PluginContext, sender: CommandSender, args: Array<String>): Boolean {
        val messages = plugin.serviceManager.messageService
        val pcx = plugin.serviceManager.pcxService
        val requester = if (sender is Player) sender.uniqueId.toString() else "console"
        if (args.size == 1 && args[0].equals("confirm", ignoreCase = true)) {
            val waiting = pcx.reports.take(requester)
            if (waiting == null) {
                messages.send(sender, "report-nothing-pending")
                return true
            }
            messages.send(sender, "report-sending")
            try {
                val sent = pcx.client.report(waiting).await()
                messages.send(sender, "report-sent", "url" to sent.url)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                val cause = ServiceFailures.unwrap(e)
                if (cause is ServiceException && cause.kind == ServiceException.Kind.RATE_LIMITED) {
                    messages.send(sender, "report-rate-limited", "seconds" to cause.retryAfterSeconds.toString())
                } else {
                    messages.send(sender, "report-failed", "error" to ServiceFailures.describe(cause))
                }
            }
            return true
        }
        val notes = args.joinToString(" ")
        val folder = plugin.plugin.dataFolder
        val environment = pcx.environment()
        val report = try {
            withContext(Dispatchers.IO) {
                val config = File(folder, "config.yml").readText(Charsets.UTF_8)
                pcx.reports.prepare(requester, environment, config, notes)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            messages.send(sender, "report-failed", "error" to ServiceFailures.describe(e))
            return true
        }
        val errorLines = ServiceFailures.lines(report.error)
        messages.send(sender, "report-header")
        messages.sendRaw(
            sender, "report-summary", "plugin" to report.plugin, "version" to report.pluginVersion,
            "platform" to report.platform, "minecraft" to report.minecraftVersion, "java" to report.javaVersion
        )
        messages.sendRaw(sender, "report-error", "error" to (errorLines.firstOrNull() ?: ""), "lines" to errorLines.size.toString())
        messages.sendRaw(sender, "report-config", "lines" to ServiceFailures.lines(report.config).size.toString())
        if (report.notes.isNotEmpty()) messages.sendRaw(sender, "report-notes", "notes" to report.notes)
        messages.sendRaw(sender, "report-file", "file" to "plugins/${folder.name}/${ErrorReports.PREVIEW_FILE}")
        messages.send(sender, "report-confirm")
        return true
    }

    override fun tabComplete(plugin: PluginContext, sender: CommandSender, args: Array<String>): List<String> =
        if (args.size == 1) listOf("confirm").filter { it.startsWith(args[0].lowercase()) } else emptyList()
}
