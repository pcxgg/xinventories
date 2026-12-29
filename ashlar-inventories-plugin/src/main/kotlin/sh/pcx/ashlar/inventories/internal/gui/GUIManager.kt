package sh.pcx.ashlar.inventories.internal.gui

import org.bukkit.entity.Player
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.bukkit.menus.BukkitMenus
import sh.pcx.mortar.menus.CloseReason
import sh.pcx.mortar.menus.Confirmation
import sh.pcx.mortar.menus.Form
import sh.pcx.mortar.menus.FormValues
import sh.pcx.mortar.menus.MenuRequest
import sh.pcx.mortar.menus.MenuResult
import sh.pcx.mortar.menus.input.OptionInput
import sh.pcx.mortar.menus.input.TextInput
import sh.pcx.mortar.menus.plan.ChestPlan
import sh.pcx.mortar.menus.plan.PlanEvent
import sh.pcx.mortar.menus.session.MenuSession
import java.time.Duration
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Shows the plugin's menus through Mortar, which draws them, cancels every click and drag in them
 * and closes them. A player keeps one Mortar session from menu to menu, so the next menu replaces
 * the chest in place and the mouse stays where it is.
 */
class GUIManager(private val plugin: PluginContext, private val menus: () -> BukkitMenus) {

    private class Open(val gui: AbstractGUI, val session: MenuSession)

    private val open = ConcurrentHashMap<UUID, Open>()

    /** The inventory editors: the one kind of menu in which items really move. */
    val editors = Editors(plugin)

    /** Shows [gui] to [player] in place of whatever menu they have open. */
    fun open(player: Player, gui: AbstractGUI) = onThreadOf(player) {
        if (!player.isOnline) return@onThreadOf
        val before = open[player.uniqueId]?.takeIf { it.session.open() }
        val now = Open(gui, before?.session ?: menus().sessions().begin(player.uniqueId))
        open[player.uniqueId] = now
        if (before != null && before.gui !== gui) left(before.gui, player)
        show(player, now)
    }

    /** Draws [gui] again for everyone who has it open. */
    fun redraw(gui: AbstractGUI) {
        open.forEach { (id, shown) ->
            if (shown.gui !== gui) return@forEach
            val player = plugin.plugin.server.getPlayer(id) ?: return@forEach
            onThreadOf(player) { if (open[id] === shown) show(player, shown) }
        }
    }

    /** Closes the menu [player] has open, if any. */
    fun close(player: Player) {
        open[player.uniqueId]?.session?.close(CloseReason.PLUGIN)
    }

    /** The menu [player] has open, if any. */
    fun getOpenGUI(player: Player): AbstractGUI? = open[player.uniqueId]?.gui

    private fun show(player: Player, shown: Open) {
        val drawing = shown.gui.draw(player)
        val stamp = shown.session.stamp()
        shown.session.show(
            ChestPlan(stamp, drawing.title, drawing.rows, drawing.icons, drawing.buttons, emptySet(), Optional.empty())
        ) { event -> heard(player, shown, event) }
    }

    /** On the player's thread. */
    private fun heard(player: Player, shown: Open, event: PlanEvent) {
        when (event) {
            is PlanEvent.SlotClicked -> try {
                shown.gui.press(player, event.slot, event.click)
            } catch (e: Exception) {
                Logging.error("Error in ${shown.gui.javaClass.simpleName}, slot ${event.slot}, for ${player.name}", e)
            }
            is PlanEvent.Closed -> if (open.remove(player.uniqueId, shown)) left(shown.gui, player)
            is PlanEvent.Failed -> {
                Logging.error("Could not show ${shown.gui.javaClass.simpleName} to ${player.name}", event.error)
                shown.session.close(CloseReason.PLUGIN)
            }
            else -> Unit
        }
    }

    private fun left(gui: AbstractGUI, player: Player) {
        try {
            gui.onClose(player)
        } catch (e: Exception) {
            Logging.error("Error closing ${gui.javaClass.simpleName} for ${player.name}", e)
        }
    }

    // ---- questions ------------------------------------------------------------------------------

    /** What a yes or no question of the plugin says. */
    class Question(val id: String, val title: Words, val body: Words, val yes: Words, val no: Words)

    /**
     * Asks [player] a yes or no question, as a dialog where their client has them. [answer] runs on
     * their thread; closing the question is no. Nothing runs when they left, or when something else
     * took the question off their screen.
     */
    fun confirm(player: Player, question: Question, answer: (Boolean) -> Unit) = onThreadOf(player) {
        val text = { Writing(plugin.serviceManager.messageService, player) }
        val request = Confirmation(
            Optional.of("$ID:${question.id}"), text().text(question.title), text().lines(question.body), text().text(question.yes),
            text().text(question.no), Optional.empty(), ANSWER_TIME
        )
        request(player, request) { result -> if (result is MenuResult.Submitted) answer(result.value) }
    }

    /** What a form of the plugin asks for. */
    class Questions(val id: String, val title: Words, val body: Words?, val fields: List<Field>)

    /**
     * Asks [player] to fill in [form]. [answer] runs on their thread, with null when they closed it
     * without an answer; not at all when they left or something else took it off their screen.
     */
    fun ask(player: Player, form: Questions, answer: (FormValues?) -> Unit) = onThreadOf(player) {
        val text = { Writing(plugin.serviceManager.messageService, player) }
        val inputs = form.fields.map { field ->
            val label = text().text(field.label)
            if (field.options.isNotEmpty()) {
                OptionInput.of(field.key, label, field.options.map { (id, name) -> OptionInput.Option(id, text().text(name)) }, null)
            } else {
                TextInput.builder(field.key, label).maxLength(field.maxLength).initial(field.initial.take(field.maxLength))
                    .apply { if (field.required) required() }.build()
            }
        }
        val request = Form(
            Optional.of("$ID:${form.id}"), text().text(form.title), form.body?.let { text().lines(it) } ?: emptyList(), inputs,
            text().text(Words.of("gui-confirm")), Optional.of(text().text(Words.of("gui-cancel"))), Optional.empty(), ANSWER_TIME
        )
        request(player, request) { result ->
            when (result) {
                is MenuResult.Submitted -> answer(result.value)
                is MenuResult.TimedOut -> answer(null)
                is MenuResult.Cancelled -> if (result.reason in ASKED_OUT) answer(null)
                else -> Unit
            }
        }
    }

    /** The menu that asks is not told it closed: it comes back with the answer. */
    private fun <V : Any> request(player: Player, request: MenuRequest<V>, answered: (MenuResult<V>) -> Unit) {
        open.remove(player.uniqueId)
        menus().ask(player, request).thenOnPlayer { result ->
            if (result is MenuResult.Unavailable) {
                Logging.warning("Could not ask ${player.name} ${request.id().orElse("")}: ${result.detail}")
                plugin.serviceManager.messageService.sendRaw(player, "gui-load-failed")
            }
            if (player.isOnline) answered(result)
        }
    }

    private fun onThreadOf(player: Player, task: () -> Unit) {
        if (plugin.scheduler.isOwnedByCurrentThread(player)) task() else plugin.scheduler.runForEntity(player, null) { task() }
    }

    private companion object {
        const val ID = "ashinv"

        /** The player closed the form themselves. */
        val ASKED_OUT = setOf(CloseReason.ESCAPE, CloseReason.BUTTON, CloseReason.CANCEL_WORD)
        val ANSWER_TIME: Duration = Duration.ofMinutes(5)
    }
}

/** One thing a form asks for: typed text, or one of [options] (id and words) when there are any. */
class Field(
    val key: String, val label: Words, val maxLength: Int = 64, val initial: String = "", val required: Boolean = true,
    val options: List<Pair<String, Words>> = emptyList()
)
