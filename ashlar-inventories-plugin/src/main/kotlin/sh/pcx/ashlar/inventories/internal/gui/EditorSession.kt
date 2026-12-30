package sh.pcx.ashlar.inventories.internal.gui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.gui.menu.PlayerDetailGUI
import sh.pcx.ashlar.inventories.internal.model.PlayerData
import sh.pcx.ashlar.inventories.internal.platform.createInventory
import sh.pcx.ashlar.inventories.internal.platform.messageLine
import sh.pcx.ashlar.inventories.internal.platform.stackOf
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.fit
import java.util.concurrent.atomic.AtomicReference

/**
 * One admin editing one stored inventory, in a chest whose slots 0-35 are the real items.
 *
 * What the admin takes or puts is theirs or the player's only once the edit is saved. A save
 * writes the changed slots, and only when they still hold what the editor last saw (see
 * [EditorTarget]). Refused, or cut short by a quit, a death or the plugin's stop, it is undone:
 * the admin gives back what they took and gets back what they put in, and the stored inventory is
 * as it was. Everything here runs on the admin's thread.
 */
class EditorSession(
    private val plugin: PluginContext,
    private val admin: Player,
    private val target: EditorTarget,
    private val data: PlayerData,
    private val ended: (EditorSession) -> Unit
) : InventoryHolder {

    /** Decides once whether a save is written or undone. */
    class Gate {
        private enum class State { WAITING, COMMITTED, ABANDONED }

        private val state = AtomicReference(State.WAITING)

        /** The save is about to be written. False: it was undone already and must not be. */
        fun commit(): Boolean = state.compareAndSet(State.WAITING, State.COMMITTED)

        /** The save is to be undone. False: it is written, or about to be. */
        fun abandon(): Boolean = state.compareAndSet(State.WAITING, State.ABANDONED)
    }

    private val messages = MenuMessages(plugin.serviceManager.messageService)
    private val title = messages.get("gui-editor-title", "player" to target.name)
    private val chest: Inventory =
        createInventory(this, SIZE, messageLine(Writing(plugin.serviceManager.messageService, admin).text(title)))
    private val buttons = HashMap<Int, (InventoryClickEvent) -> Unit>()

    /** What the stored inventory holds, as far as this editor knows. */
    private var known: Array<ItemStack?> = Array(StoredSlot.MAIN) { slot -> data.mainInventory[slot]?.takeUnless { it.type.isAir }?.clone() }

    /** Items "Clear Inventory" removed since the last save. */
    private val cleared = mutableListOf<ItemStack>()
    private var saving: Gate? = null
    private var closed = false
    private var over = false
    private var undone = false

    /** Completes when this editor is closed and its items are settled. */
    val done = CompletableDeferred<Unit>()

    override fun getInventory(): Inventory = chest

    fun open() {
        known.forEachIndexed { slot, item -> chest.setItem(slot, item?.clone()) }
        for (stored in StoredSlot.all.drop(StoredSlot.MAIN)) {
            val item = stored.of(data)
            val shown = if (item != null) {
                GUIItem(item, messages.lines("gui-editor-view-only"))
            } else {
                stored.placeholder(viewOnly = true)!!
            }
            chest.setItem(stored.slot, draw(shown))
        }
        for (slot in StoredSlot.OFFHAND + 1 until CONTROLS) chest.setItem(slot, draw(GUIComponents.filler()))
        drawControls()
        admin.openInventory(chest)
    }

    // ---- clicks ---------------------------------------------------------------------------------

    /** Whether the slots of this editor may change now: not once it is closed or while a save is on its way. */
    fun frozen(): Boolean = over || closed || saving != null

    fun editable(rawSlot: Int): Boolean = rawSlot in 0 until StoredSlot.MAIN

    /** A shift-click that would add to one of the editor's own items. */
    fun mergesIntoOwnItem(item: ItemStack?): Boolean =
        item != null && (StoredSlot.MAIN until SIZE).any { chest.getItem(it)?.isSimilar(item) == true }

    fun press(event: InventoryClickEvent) {
        if (!frozen()) buttons[event.rawSlot]?.invoke(event)
    }

    /** The chest may have changed: says so in the control row. */
    fun touched() {
        if (!frozen()) drawControls()
    }

    private fun drawControls() {
        val dirty = changes(contents()).isNotEmpty()
        for (slot in CONTROLS until SIZE) chest.setItem(slot, draw(GUIComponents.filler()))
        button(45, Material.LIME_WOOL, messages.get("gui-editor-save-changes"), messages.lines("gui-editor-save-changes-lore")
            .below(messages.lines(if (dirty) "gui-editor-unsaved" else "gui-editor-nothing-to-save"))) {
            if (changes(contents()).isEmpty()) messages.sendRaw(admin, "gui-editor-no-changes-chat") else save()
        }
        button(46, Material.ARROW, messages.get("gui-editor-back-2"), messages.lines("gui-editor-back-2-lore")) {
            // Another menu in its place closes this one, which saves.
            PlayerDetailGUI(plugin, target.id, target.name).open(admin)
        }
        button(47, Material.TNT, messages.get("gui-editor-clear-inventory"), messages.lines("gui-editor-clear-inventory-lore")) { event ->
            if (event.click == ClickType.SHIFT_LEFT || event.click == ClickType.SHIFT_RIGHT) {
                contents().filterNotNullTo(cleared)
                for (slot in 0 until StoredSlot.MAIN) chest.setItem(slot, null)
                drawControls()
                messages.sendRaw(admin, "gui-editor-cleared")
            } else {
                messages.sendRaw(admin, "gui-editor-clear-confirm")
            }
        }
        button(49, if (dirty) Material.YELLOW_WOOL else Material.GREEN_WOOL,
            messages.get(if (dirty) "gui-editor-unsaved-changes" else "gui-editor-no-changes"),
            messages.lines(if (dirty) "gui-editor-unsaved-changes-lore" else "gui-editor-no-changes-lore"))
        val help = messages.lines("gui-editor-instructions-lore")
        button(51, Material.BOOK, messages.get("gui-editor-instructions"),
            if (target.live) help.below(messages.lines("gui-editor-instructions-online", "player" to target.name)) else help)
        button(53, Material.BARRIER, messages.get("gui-editor-close"), messages.lines("gui-editor-close-lore")) { admin.closeInventory() }
    }

    private fun button(slot: Int, material: Material, name: Words, lore: Words, press: ((InventoryClickEvent) -> Unit)? = null) {
        chest.setItem(slot, draw(GUIItemBuilder(material).name(name).lore(lore).build()))
        if (press != null) buttons[slot] = press
    }

    private fun draw(item: GUIItem): ItemStack = stackOf(item.icon { Writing(plugin.serviceManager.messageService, admin) })

    // ---- saving ---------------------------------------------------------------------------------

    /** The chest closed, for whatever reason: saves what changed. */
    fun closed() {
        if (over || closed) return
        closed = true
        if (!putCursorAway()) {
            // No room for it anywhere: the game drops it now, so nothing here may still be open.
            val dirty = changes(contents()).isNotEmpty()
            interrupt()
            if (undone && dirty) messages.sendRaw(admin, "gui-editor-reverted")
            return
        }
        if (saving == null) save()
    }

    private fun save() {
        val edited = contents()
        val changed = changes(edited)
        if (changed.isEmpty()) return if (closed) end() else Unit
        val gate = Gate()
        saving = gate
        val edit = EditorTarget.Edit(changed, known, edited, gate)
        // Started on the admin's thread, so that a switch of their own inventory waits its turn behind it.
        plugin.scope.launch(plugin.dispatcherFor(admin)) {
            val outcome = try {
                inTurn { write(edit) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                EditorTarget.Outcome.Failed(e)
            }
            if (over) {
                if (!undone && outcome !is EditorTarget.Outcome.Saved) {
                    Logging.error("${admin.name}'s edit of ${target.name}'s '${target.group}' inventory failed after they left: $outcome. " +
                        "Check slots $changed of it and what ${admin.name} carries")
                }
                return@launch
            }
            withContext(plugin.dispatcherFor(admin)) { settled(edited, outcome) }
        }
    }

    private suspend fun inTurn(write: suspend () -> EditorTarget.Outcome): EditorTarget.Outcome =
        if (admin.uniqueId == target.id) write()
        else plugin.serviceManager.inventoryService.switchGuard.withLock(admin.uniqueId, write)

    /** Two admins editing each other would wait for each other forever: nobody waits longer than [PATIENCE_MS]. */
    private suspend fun write(edit: EditorTarget.Edit): EditorTarget.Outcome {
        val work = plugin.scope.async(plugin.storageDispatcher) { target.write(admin, edit) }
        withTimeoutOrNull(PATIENCE_MS) { work.join() }
        return if (!work.isCompleted && edit.gate.abandon()) EditorTarget.Outcome.NotNow else work.await()
    }

    private fun settled(edited: Array<ItemStack?>, outcome: EditorTarget.Outcome) {
        if (over) return
        saving = null
        when (outcome) {
            is EditorTarget.Outcome.Saved -> {
                known = edited
                cleared.clear()
                admin.saveData()
                if (outcome.applied) messages.sendRaw(admin, "gui-editor-saved-applied", "player" to target.name)
                else messages.sendRaw(admin, "gui-editor-saved")
                // Closed meanwhile with an item on the cursor that only the chest had room for: one more save.
                if (closed) save() else drawControls()
            }
            EditorTarget.Outcome.Changed -> {
                undo()
                messages.sendRaw(admin, "gui-editor-changed", "player" to target.name)
                if (!closed) admin.closeInventory()
            }
            EditorTarget.Outcome.NotNow -> refused { messages.sendRaw(admin, "gui-editor-not-now", "player" to target.name) }
            is EditorTarget.Outcome.Failed ->
                refused { messages.sendRaw(admin, "gui-editor-save-failed", "error" to messages.describe(admin, outcome.error)) }
        }
    }

    /** Still open, the edit stays in the chest and can be saved again. Closed, it is undone. */
    private fun refused(why: () -> Unit) {
        why()
        if (closed) {
            undo()
            messages.sendRaw(admin, "gui-editor-reverted")
        } else {
            drawControls()
        }
    }

    /**
     * The admin leaves, dies ([drops]: what they drop, null when they keep their inventory) or the
     * plugin stops: an edit that is not written yet is undone now, since nothing can be settled later.
     */
    fun interrupt(drops: MutableList<ItemStack>? = null) {
        if (over) return
        if (saving?.abandon() != false) undo(drops) else end()
    }

    private fun undo(drops: MutableList<ItemStack>? = null) {
        val tally = mutableListOf<Pair<ItemStack, IntArray>>()
        fun count(item: ItemStack?, by: Int) {
            if (item == null) return
            val entry = tally.firstOrNull { it.first.isSimilar(item) } ?: (item.clone() to intArrayOf(0)).also { tally += it }
            entry.second[0] += by * item.amount
        }
        known.forEach { count(it, 1) }
        contents().forEach { count(it, -1) }
        cleared.forEach { count(it, -1) }
        undone = true
        over = true
        try {
            for (slot in 0 until StoredSlot.MAIN) chest.setItem(slot, null)
            // First all of what they took goes, which makes room for what they put in.
            tally.filter { it.second[0] > 0 }.forEach { (item, n) -> takeBack(item, n[0], drops) }
            tally.filter { it.second[0] < 0 }.forEach { (item, n) -> giveBack(item, -n[0], drops) }
            admin.saveData()
        } finally {
            end()
        }
    }

    private fun takeBack(item: ItemStack, amount: Int, drops: MutableList<ItemStack>?) {
        var left = amount
        fun from(stack: ItemStack?): ItemStack? {
            if (left == 0 || stack == null || !stack.isSimilar(item)) return stack
            val taken = minOf(left, stack.amount)
            left -= taken
            return if (taken == stack.amount) null else stack.clone().also { it.amount -= taken }
        }
        admin.setItemOnCursor(from(admin.itemOnCursor.takeUnless { it.type.isAir }))
        if (drops == null) {
            admin.inventory.contents = Array(admin.inventory.contents.size) { from(admin.inventory.contents[it]) }
        } else {
            val kept = drops.mapNotNull(::from)
            drops.clear()
            drops += kept
        }
        if (left > 0) {
            Logging.error("${admin.name} no longer carries $left x ${item.type} taken from ${target.name}'s '${target.group}' " +
                "inventory in the editor. The edit was not saved, so the stored inventory still has them too")
        }
    }

    private fun giveBack(item: ItemStack, amount: Int, drops: MutableList<ItemStack>?) {
        val most = maxOf(1, item.maxStackSize)
        var left = amount
        while (left > 0) {
            val stack = item.clone().also { it.amount = minOf(left, most) }
            left -= stack.amount
            if (drops != null) {
                drops += stack
                continue
            }
            val slots = copyOfStorage()
            if (slots.fit(stack)) admin.inventory.storageContents = slots
            else admin.world.dropItem(admin.location, stack)
        }
    }

    /** What is on the cursor goes into the admin's inventory, or back into the chest. False when neither has room. */
    private fun putCursorAway(): Boolean {
        val held = admin.itemOnCursor.takeUnless { it.type.isAir }?.clone() ?: return true
        val own = copyOfStorage()
        if (own.fit(held)) {
            admin.setItemOnCursor(null)
            admin.inventory.storageContents = own
            return true
        }
        val free = (0 until StoredSlot.MAIN).firstOrNull { chest.getItem(it)?.type?.isAir ?: true } ?: return false
        admin.setItemOnCursor(null)
        chest.setItem(free, held)
        return true
    }

    private fun copyOfStorage(): Array<ItemStack?> =
        admin.inventory.storageContents.let { now -> Array(now.size) { now[it]?.clone() } }

    private fun end() {
        over = true
        ended(this)
        done.complete(Unit)
    }

    private fun contents(): Array<ItemStack?> =
        Array(StoredSlot.MAIN) { slot -> chest.getItem(slot)?.takeUnless { it.type.isAir }?.clone() }

    private fun changes(now: Array<ItemStack?>): List<Int> = now.indices.filterNot { sameStack(known[it], now[it]) }

    companion object {
        const val SIZE = 54
        private const val CONTROLS = 45
        private const val PATIENCE_MS = 5_000L

        /** The same items, or nothing in both. */
        fun sameStack(one: ItemStack?, other: ItemStack?): Boolean {
            val a = one?.takeUnless { it.type.isAir }
            val b = other?.takeUnless { it.type.isAir }
            return if (a == null || b == null) a == null && b == null else a.amount == b.amount && a.isSimilar(b)
        }
    }
}
