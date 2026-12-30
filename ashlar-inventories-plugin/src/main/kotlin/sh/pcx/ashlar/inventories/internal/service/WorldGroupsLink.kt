package sh.pcx.ashlar.inventories.internal.service

import org.bukkit.World
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.world.WorldLoadEvent
import org.bukkit.event.world.WorldUnloadEvent
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.event.InventorySwitchEvent.SwitchReason
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle
import sh.pcx.ashlar.inventories.internal.service.WorldMembership.State
import sh.pcx.ashlar.inventories.internal.util.Logging

/**
 * Keeps [WorldMembership] and the world groups the PCX plugins share (`worldgroups.v1`) in step: this
 * plugin's groups are shared while groups.yml decides, and Ashlar Worlds' are taken over while it does.
 * Everything here runs on the global thread.
 */
class WorldGroupsLink(private val plugin: PluginContext, private val shared: Shared) : Listener {

    /** The shared groups, as the broker has them. */
    interface Shared {
        /** The plugin id the groups come from, or empty: nobody's, or no answer. */
        fun editor(): String

        /** The group of [world], empty for none, null when there was no answer. */
        fun groupOf(world: World): String?
        fun owns(): Set<String>
        fun define(groups: Map<String, Set<String>>)
        fun withdraw()
    }

    private val groups get() = plugin.serviceManager.groupService
    private val membership get() = groups.membership
    @Volatile
    private var stopped = false
    private var defined: Map<String, Set<String>>? = null
    private var timer: TaskHandle? = null
    private var warning: TaskHandle? = null

    fun start() {
        plugin.plugin.server.pluginManager.registerEvents(this, plugin.plugin)
        groups.onChanged = ::soon
        refresh()
        if (membership.state == State.HOLDING) warnLater()
        // Every change is told; this is for an answer that failed.
        timer = plugin.scheduler.runGlobalTimer(REFRESH_TICKS, REFRESH_TICKS) { refresh() }
    }

    fun stop() {
        stopped = true
        HandlerList.unregisterAll(this)
        groups.onChanged = {}
        timer?.cancel()
        warning?.cancel()
    }

    /** [refresh] on the global thread. Any thread. */
    fun soon() {
        if (stopped) return
        plugin.scheduler.runGlobal { refresh() }
    }

    fun refresh(worlds: List<World> = plugin.plugin.server.worlds) {
        if (shared.editor() == WorldMembership.EDITOR) {
            defined = null
            shared.withdraw()
            val said = worlds.associate { it.name to shared.groupOf(it) }
            groups.ensureGroups(said.values.filterNotNull().filter { it.isNotEmpty() })
            val before = membership.state
            // Nothing reads the same as no answer: it is one while the provider still answers after it.
            val owns = shared.owns().takeIf { it.isNotEmpty() || shared.editor() == WorldMembership.EDITOR }
            if (!membership.follow(said, owns)) return
            if (before != State.FOLLOWING) Logging.info("Ashlar Worlds decides which worlds share an inventory: ${describe()}")
            warning?.cancel()
            recheckPlayers()
            return
        }
        if (membership.lost()) {
            Logging.info("Ashlar Worlds no longer says which worlds share an inventory: inventories are held as they are")
            warnLater()
        }
        if (membership.state == State.HOLDING) return
        val own = groups.sharedGroups(worlds.map { it.name })
        if (own != defined) {
            defined = own
            shared.define(own)
        }
    }

    /**
     * An admin's word after Ashlar Worlds is gone: from now on groups.yml decides, with [takeLast] after
     * the groups Ashlar Worlds set last were written into it. False when nothing is held.
     */
    fun confirm(takeLast: Boolean): Boolean {
        if (membership.state != State.HOLDING) return false
        if (takeLast) groups.adopt(membership.worlds)
        membership.confirmed()
        warning?.cancel()
        Logging.info("groups.yml decides which worlds share an inventory" + if (takeLast) ", with the groups Ashlar Worlds set last" else "")
        refresh()
        recheckPlayers()
        return true
    }

    private fun recheckPlayers() = plugin.plugin.server.onlinePlayers.forEach {
        plugin.serviceManager.groupCheckService.check(it, SwitchReason.CONDITION)
    }

    private fun describe(): String = membership.worlds.entries.groupBy({ it.value.ifEmpty { "no group" } }, { it.key })
        .toSortedMap().entries.joinToString("; ") { (group, worlds) -> "$group = ${worlds.sorted().joinToString()}" }

    /** After a moment, as it may only be starting or reloading. */
    private fun warnLater() {
        warning?.cancel()
        warning = plugin.scheduler.runGlobalLater(WARN_AFTER_TICKS) {
            if (membership.state != State.HOLDING) return@runGlobalLater
            Logging.warning("Ashlar Worlds set the world groups and is not running. Nobody's inventory is switched until it is back, " +
                "or until you run /ashinv group confirm file (groups.yml decides) or /ashinv group confirm last (its last groups).")
            plugin.serviceManager.messageService.alertAdmins("worlds-held-admin")
        }
    }

    // Before anybody can be in the world.
    @EventHandler(priority = EventPriority.LOWEST)
    fun onLoad(event: WorldLoadEvent) = refresh((plugin.plugin.server.worlds + event.world).distinct())

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onUnload(event: WorldUnloadEvent) = soon()

    private companion object {
        const val REFRESH_TICKS = 600L
        const val WARN_AFTER_TICKS = 200L
    }
}
