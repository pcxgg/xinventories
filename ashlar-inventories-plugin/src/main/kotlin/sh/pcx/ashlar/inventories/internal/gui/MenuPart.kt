package sh.pcx.ashlar.inventories.internal.gui

import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.storage.StorageUnavailableException
import sh.pcx.mortar.menus.FormValues
import java.time.Instant

/** What menus and the questions between them share: their words, their threads and their dialogs. */
abstract class MenuPart(protected val plugin: PluginContext) {

    /** Every word a menu shows comes from the messages files. */
    protected val messages = MenuMessages(plugin.serviceManager.messageService)

    /** [time] as every menu writes a date: the messages' pattern, the server's time zone, named. */
    protected fun dateTime(time: Instant): Words = messages.dateTime(time)

    /**
     * Runs [block] in the plugin's scope on [player]'s thread (an action started from a click);
     * storage being unavailable is reported to them instead of failing silently.
     */
    protected fun launchFor(player: Player, block: suspend () -> Unit) {
        plugin.scope.launch(plugin.dispatcherFor(player)) {
            try {
                block()
            } catch (e: StorageUnavailableException) {
                storageUnavailable(player)
            }
        }
    }

    protected fun storageUnavailable(player: Player) =
        messages.sendRaw(player, "storage-unavailable-command", "reason" to plugin.serviceManager.storageService.unavailableReason())

    /**
     * Runs [block] on the plugin's storage threads and returns its result to the caller's thread.
     * For reads inside [openAfterLoading] that block (JDBC without a dispatcher of its own, or
     * walking every stored player): the load itself runs on the viewer's thread.
     */
    protected suspend fun <T> offThread(block: suspend () -> T): T = withContext(plugin.storageDispatcher) { block() }

    /**
     * Asks [player] a yes or no question. Yes runs [yes]; no, or closing the question, runs [no].
     * [id] names the question; [title] and [body] say what would happen.
     */
    protected fun confirm(player: Player, id: String, title: Words, body: Words, confirm: Words = messages.get("gui-confirm"),
                          no: () -> Unit, yes: () -> Unit) =
        plugin.guiManager.confirm(player, GUIManager.Question(id, title, body, confirm, messages.get("gui-cancel"))) { if (it) yes() else no() }

    /**
     * Asks [player] to type or choose [fields], and hands [answer] what they gave: null when they
     * closed the form.
     */
    protected fun ask(player: Player, id: String, title: Words, vararg fields: Field, body: Words? = null, answer: (FormValues?) -> Unit) =
        plugin.guiManager.ask(player, GUIManager.Questions(id, title, body, fields.toList()), answer)
}
