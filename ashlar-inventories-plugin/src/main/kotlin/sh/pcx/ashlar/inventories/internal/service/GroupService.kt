package sh.pcx.ashlar.inventories.internal.service

import sh.pcx.ashlar.inventories.internal.util.LocalizedArgumentException
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupModifier
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.InventoryGroup
import sh.pcx.ashlar.inventories.internal.config.ConditionsConfig
import sh.pcx.ashlar.inventories.internal.config.GroupConfig
import sh.pcx.ashlar.inventories.internal.config.GroupsConfig
import sh.pcx.ashlar.inventories.internal.config.PlaceholderConfig
import sh.pcx.ashlar.inventories.internal.config.ScheduleConfig
import sh.pcx.ashlar.inventories.internal.config.RestrictionConfigSection
import sh.pcx.ashlar.inventories.internal.config.TemplateConfigSection
import sh.pcx.ashlar.inventories.internal.model.Group
import sh.pcx.ashlar.inventories.internal.model.GroupConditions
import sh.pcx.ashlar.inventories.internal.model.PlaceholderCondition
import sh.pcx.ashlar.inventories.internal.model.RestrictionConfig
import sh.pcx.ashlar.inventories.internal.model.RestrictionMode
import sh.pcx.ashlar.inventories.internal.model.RestrictionViolationAction
import sh.pcx.ashlar.inventories.internal.model.TemplateApplyTrigger
import sh.pcx.ashlar.inventories.internal.model.TemplateSettings
import sh.pcx.ashlar.inventories.internal.model.TimeRange
import sh.pcx.ashlar.inventories.internal.model.WorldPattern
import sh.pcx.ashlar.inventories.internal.model.RegionRef
import sh.pcx.ashlar.inventories.internal.hook.RegionProvider
import org.bukkit.Location
import sh.pcx.ashlar.inventories.internal.util.Logging
import org.bukkit.World
import org.bukkit.entity.Player
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Service for managing inventory groups.
 */
class GroupService(private val plugin: PluginContext) {

    private val groups = ConcurrentHashMap<String, Group>()

    /** Whether groups.yml or Ashlar Worlds says which worlds belong together. */
    internal val membership = WorldMembership(
        runCatching { File(File(plugin.plugin.dataFolder, "data"), WorldMembership.FILE_NAME) }.getOrNull()
    )

    /** Called after groups.yml or a group's worlds changed. */
    @Volatile
    internal var onChanged: () -> Unit = {}

    private var defaultGroupName: String = "survival"

    // The conditions each group was loaded with and the groups.yml entries they came from: saved
    // back as written while a group's conditions are unchanged.
    private val loadedConditions = ConcurrentHashMap<String, Pair<GroupConditions, ConditionsConfig>>()

    /**
     * Where region groups (groups.yml `regions`) look up the regions at a player's location: set by
     * ServiceManager once it has looked for WorldGuard. [RegionProvider.NONE] without it.
     */
    @Volatile
    var regionProvider: RegionProvider = RegionProvider.NONE

    @Volatile
    private var regionLookupFailed = false

    // Whether any group lists regions; read on every block a player moves, so kept here.
    @Volatile
    private var regionGroupsPresent = false

    /**
     * Initializes groups from configuration.
     */
    fun initialize() {
        membership.load()
        loadFromConfig()
        Logging.info("Loaded ${groups.size} inventory groups")
    }

    /**
     * Reloads groups from configuration.
     */
    fun reload() {
        groups.clear()
        loadedConditions.clear()
        clearSettingsCache()
        loadFromConfig()
        Logging.info("Reloaded ${groups.size} inventory groups")
        onChanged()
    }

    private fun loadFromConfig() {
        val config = plugin.configManager.groupsConfig

        config.groups.forEach { (name, groupConfig) ->
            val patterns = groupConfig.patterns.mapNotNull { WorldPattern.fromString(it) }
            val conditions = parseConditions(groupConfig.conditions)
            val templateSettings = parseTemplateSettings(groupConfig.template)
            val restrictionConfig = parseRestrictionConfig(groupConfig.restrictions)
            val regions = groupConfig.regions.mapNotNull { entry ->
                RegionRef.parse(entry) ?: null.also { Logging.warning("Group '$name': ignoring the empty region entry '$entry'") }
            }

            val group = Group(
                name = name,
                worlds = groupConfig.worlds.toSet(),
                patterns = patterns,
                priority = groupConfig.priority,
                parent = groupConfig.parent,
                settings = groupConfig.settings,
                isDefault = name == config.defaultGroup,
                conditions = conditions,
                templateSettings = templateSettings,
                restrictions = restrictionConfig,
                explicitSettings = groupConfig.explicitSettings,
                regions = regions
            )

            groups[name] = group
            if (conditions != null && groupConfig.conditions != null) {
                loadedConditions[name] = conditions to groupConfig.conditions
            }
            if (regions.isNotEmpty()) {
                Logging.debug { "Group '$name' is bound to regions: ${regions.joinToString()}" }
            }

            if (conditions?.hasConditions() == true) {
                Logging.debug { "Group '$name' has conditions: ${conditions.toDisplayString()}" }
            }
            if (templateSettings?.enabled == true) {
                Logging.debug { "Group '$name' has template: ${templateSettings.templateName ?: name}, trigger: ${templateSettings.applyOn}" }
            }
            if (restrictionConfig?.isEnabled() == true) {
                Logging.debug { "Group '$name' has restrictions: mode=${restrictionConfig.mode}" }
            }
        }

        defaultGroupName = config.defaultGroup
        regionGroupsPresent = groups.values.any { it.regions.isNotEmpty() }

        // Ensure default group exists
        if (!groups.containsKey(defaultGroupName)) {
            Logging.warning("Default group '$defaultGroupName' not found, creating empty group")
            groups[defaultGroupName] = Group(
                name = defaultGroupName,
                settings = defaultSettings(),
                isDefault = true
            )
        }

        // A group Ashlar Worlds named and somebody took out of the file.
        membership.groups.filter { groupNamed(it) == null }.forEach { groups[it] = Group(name = it, settings = defaultSettings()) }
    }

    /** [name], whatever its case: Ashlar Worlds writes its groups in lower case. */
    private fun groupNamed(name: String): Group? = groups[name] ?: groups.values.firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Creates those of [names] there are no groups for, with the default settings, in groups.yml too. */
    internal fun ensureGroups(names: Collection<String>) {
        val missing = names.distinct().filter { groupNamed(it) == null }.sorted()
        if (missing.isEmpty()) return
        missing.forEach { groups[it] = Group(name = it, settings = defaultSettings()) }
        Logging.info("Added the group(s) ${missing.joinToString()} of Ashlar Worlds to groups.yml with the default settings")
        saveToConfig()
    }

    /** Writes [worlds] (world to group, empty for none), what Ashlar Worlds said last, into groups.yml. */
    internal fun adopt(worlds: Map<String, String>) {
        ensureGroups(worlds.values.filter { it.isNotEmpty() })
        val names = plugin.plugin.server.worlds.associate { it.name.lowercase() to it.name }
        worlds.forEach { (world, group) ->
            val name = names[world] ?: world
            // In no group is the default group, also where a pattern would match.
            val target = if (group.isEmpty()) getDefaultGroup() else groupNamed(group)!!
            groups.values.forEach { if (it !== target) it.removeWorld(name) }
            target.addWorld(name)
        }
        saveToConfig()
    }

    /** The groups as the other PCX plugins may know them: which of [loaded] and of the listed worlds are in which. */
    internal fun sharedGroups(loaded: Collection<String>): Map<String, Set<String>> =
        (loaded + groups.values.filter { it.conditions?.hasConditions() != true }.flatMap { it.worlds }).distinct()
            .groupBy({ getGroupForWorld(it).name }, { it }).mapValues { it.value.toSet() }

    /** The worlds of [group] as they count now: groups.yml's, or Ashlar Worlds'. */
    fun worldsOf(group: Group): Set<String> =
        if (membership.state == WorldMembership.State.OWN) group.worlds
        else membership.worlds.filterValues { it.equals(group.name, ignoreCase = true) }.keys

    /** Why which worlds belong to a group cannot be changed here now; null when it can. */
    fun decidedElsewhere(): LocalizedArgumentException? =
        if (membership.state != WorldMembership.State.FOLLOWING) null
        else LocalizedArgumentException("failure-worlds-elsewhere", "Ashlar Worlds decides which worlds are in which group; change it there")

    /**
     * Parses template configuration into TemplateSettings model.
     */
    private fun parseTemplateSettings(config: TemplateConfigSection?): TemplateSettings? {
        if (config == null) return null

        val applyTrigger = try {
            TemplateApplyTrigger.valueOf(config.applyOn.uppercase())
        } catch (e: Exception) {
            TemplateApplyTrigger.NONE
        }

        return TemplateSettings(
            enabled = config.enabled,
            templateName = config.templateName,
            applyOn = applyTrigger,
            allowReset = config.allowReset,
            clearInventoryFirst = config.clearInventoryFirst
        )
    }

    /**
     * Parses restriction configuration into RestrictionConfig model.
     */
    private fun parseRestrictionConfig(config: RestrictionConfigSection?): RestrictionConfig? {
        if (config == null) return null

        val mode = try {
            RestrictionMode.valueOf(config.mode.uppercase())
        } catch (e: Exception) {
            RestrictionMode.NONE
        }

        val onViolation = try {
            RestrictionViolationAction.valueOf(config.onViolation.uppercase())
        } catch (e: Exception) {
            RestrictionViolationAction.REMOVE
        }

        return RestrictionConfig(
            mode = mode,
            onViolation = onViolation,
            notifyPlayer = config.notifyPlayer,
            notifyAdmins = config.notifyAdmins,
            blacklist = config.blacklist,
            whitelist = config.whitelist,
            stripOnExit = config.stripOnExit
        )
    }

    /**
     * Parses conditions configuration into GroupConditions model.
     */
    private fun parseConditions(config: ConditionsConfig?): GroupConditions? {
        if (config == null) return null

        val scheduleRanges = config.schedule?.mapNotNull { scheduleConfig ->
            TimeRange.fromStrings(scheduleConfig.start, scheduleConfig.end, scheduleConfig.timezone)
        }

        val placeholderCondition = config.placeholder?.let {
            PlaceholderCondition.fromConfig(it.placeholder, it.operator, it.value)
        }

        val placeholderConditions = config.placeholders?.mapNotNull {
            PlaceholderCondition.fromConfig(it.placeholder, it.operator, it.value)
        }

        return GroupConditions(
            permission = config.permission,
            schedule = scheduleRanges,
            cron = config.cron,
            placeholder = placeholderCondition,
            placeholders = placeholderConditions,
            requireAll = config.requireAll
        )
    }

    /**
     * Gets a group by name.
     */
    fun getGroup(name: String): Group? = groups[name]

    /**
     * Gets a group as the API model.
     */
    fun getGroupApi(name: String): InventoryGroup? = groups[name]?.let { it.toApiModel().copy(worlds = worldsOf(it)) }

    /**
     * Gets all groups.
     */
    fun getAllGroups(): List<Group> = groups.values.toList()

    /**
     * Gets all groups as API models.
     */
    fun getAllGroupsApi(): List<InventoryGroup> = groups.values.map { it.toApiModel().copy(worlds = worldsOf(it)) }

    /**
     * Gets the default group.
     */
    fun getDefaultGroup(): Group = groups[defaultGroupName]
        ?: throw IllegalStateException("Default group not configured")

    /**
     * Gets the default group as API model.
     */
    fun getDefaultGroupApi(): InventoryGroup = getDefaultGroup().toApiModel()

    /**
     * Gets the group for a world.
     * Resolution order: explicit assignment -> pattern match -> default group
     */
    fun getGroupForWorld(world: World): Group = getGroupForWorld(world.name)

    /**
     * Gets the group for a world by name. Groups with conditions are left out: they apply only to a
     * player who meets them, which [getGroupForPlayer] checks.
     */
    fun getGroupForWorld(worldName: String): Group {
        membership.groupOf(worldName)?.let { name ->
            return (if (name.isEmpty()) null else groupNamed(name)) ?: getDefaultGroup()
        }

        val unconditional = groups.values.filter { it.conditions?.hasConditions() != true }

        // Check explicit world assignments (highest priority first)
        val explicitMatches = unconditional
            .filter { it.worlds.contains(worldName) }
            .sortedByDescending { it.priority }

        if (explicitMatches.isNotEmpty()) {
            return explicitMatches.first()
        }

        // Check pattern matches
        val patternMatches = unconditional
            .filter { it.matchesPattern(worldName) }
            .sortedByDescending { it.priority }

        if (patternMatches.isNotEmpty()) {
            return patternMatches.first()
        }

        // Return default group
        return getDefaultGroup()
    }

    /**
     * Gets the group for a world as API model.
     */
    fun getGroupForWorldApi(world: World): InventoryGroup = getGroupForWorld(world).toApiModel()
    fun getGroupForWorldApi(worldName: String): InventoryGroup = getGroupForWorld(worldName).toApiModel()

    /**
     * Gets the group for a player, considering regions, conditions and the world.
     * Resolution order:
     * 1. Groups bound to a WorldGuard region the player stands in, whose conditions (if any) match
     *    (highest priority first)
     * 2. Groups with conditions that match the player (highest priority first)
     * 3. Explicit world assignment (highest priority first)
     * 4. Pattern match (highest priority first)
     * 5. Default group
     */
    fun getGroupForPlayer(player: Player): Group = getGroupForPlayer(player, player.world.name)

    /**
     * Gets the group for [player] in the world named [worldName] (which may not be the world the
     * player is in yet), considering conditions as [getGroupForPlayer] does.
     */
    fun getGroupForPlayer(player: Player, worldName: String): Group {
        if (membership.undecided(worldName)) {
            // Nobody can say: they keep what they hold (see WorldMembership).
            plugin.serviceManager.inventoryService.carriedGroup(player)?.let { return getGroup(it) ?: Group(name = it, settings = defaultSettings()) }
            return getGroupForWorld(worldName)
        }
        regionGroupFor(player, worldName)?.let { return it }

        val conditionEvaluator = plugin.serviceManager.conditionEvaluator

        // Get all groups that could match this world
        val worldMatchingGroups = groups.values.filter { group ->
            group.worlds.contains(worldName) ||
            group.matchesPattern(worldName) ||
            group.worlds.isEmpty() && group.patterns.isEmpty() && group.regions.isEmpty() // Groups with only conditions
        }

        // First, check groups with conditions (they have higher priority)
        val conditionalGroups = worldMatchingGroups
            .filter { it.conditions?.hasConditions() == true }
            .sortedByDescending { it.priority }

        for (group in conditionalGroups) {
            val result = conditionEvaluator.evaluateConditions(player, group)
            if (result.matches) {
                Logging.debug { "Player ${player.name} matched conditional group '${group.name}'" }
                return group
            }
        }

        // Fall back to world-based matching (existing logic)
        return getGroupForWorld(worldName)
    }

    /**
     * Whether more than the world decides who is in which group in [worldName]: a region, or conditions
     * of a group that could match there.
     */
    fun dependsOnPlayer(worldName: String): Boolean = membership.undecided(worldName) || hasActiveRegionGroups() || groups.values.any { group ->
        group.conditions?.hasConditions() == true && (group.worlds.contains(worldName) || group.matchesPattern(worldName) ||
            group.worlds.isEmpty() && group.patterns.isEmpty() && group.regions.isEmpty())
    }

    /** True when some group is bound to regions and region groups can work (WorldGuard, group-checks.regions). */
    fun hasActiveRegionGroups(): Boolean =
        regionGroupsPresent && regionProvider !== RegionProvider.NONE &&
            plugin.configManager.mainConfig.groupChecks.regions

    /**
     * The regions at [location], or none when no group is bound to regions (nothing to look up).
     * On the thread that owns the location. A failing lookup counts as "in no region" and is
     * logged once.
     */
    fun regionsAt(location: Location): Set<String> {
        if (!hasActiveRegionGroups()) return emptySet()
        return try {
            regionProvider.regionsAt(location)
        } catch (e: RuntimeException) {
            if (!regionLookupFailed) {
                regionLookupFailed = true
                Logging.error("Could not look up the regions at $location; region groups treat players as outside every region", e)
            }
            emptySet()
        }
    }

    /**
     * The region group [player] is in: the highest-priority group bound to a region at their
     * location whose conditions (if it has any) match. Only for the world they are in: a group
     * worked out for another world (before a teleport has finished) cannot know their regions there.
     */
    private fun regionGroupFor(player: Player, worldName: String): Group? {
        if (!hasActiveRegionGroups()) return null
        val location = player.location
        if (location.world?.name != worldName) return null
        val regionIds = regionsAt(location)
        if (regionIds.isEmpty()) return null
        return groups.values
            .filter { it.matchesRegion(worldName, regionIds) }
            .sortedByDescending { it.priority }
            .firstOrNull { group ->
                group.conditions?.hasConditions() != true ||
                    plugin.serviceManager.conditionEvaluator.evaluateConditions(player, group).matches
            }
            ?.also { Logging.debug { "Player ${player.name} is in region group '${it.name}'" } }
    }

    /**
     * Gets the reason why a player is in their current group.
     */
    fun getGroupMatchReason(player: Player): String {
        val worldName = player.world.name
        val conditionEvaluator = plugin.serviceManager.conditionEvaluator
        if (membership.undecided(worldName)) return "Held: Ashlar Worlds set the world groups and is not running (/ashinv group confirm)"

        regionGroupFor(player, worldName)?.let { group ->
            return "In a region of region group '${group.name}' (${group.regions.joinToString()})"
        }

        // Check conditional groups first
        val conditionalGroups = groups.values
            .filter { it.conditions?.hasConditions() == true }
            .filter {
                it.worlds.contains(worldName) ||
                it.matchesPattern(worldName) ||
                it.worlds.isEmpty() && it.patterns.isEmpty() && it.regions.isEmpty()
            }
            .sortedByDescending { it.priority }

        for (group in conditionalGroups) {
            val result = conditionEvaluator.evaluateConditions(player, group)
            if (result.matches) {
                return "Matched conditional group '${group.name}': ${result.matchedConditions.joinToString(", ")}"
            }
        }

        membership.groupOf(worldName)?.let { name ->
            return if (name.isEmpty()) "Default group '$defaultGroupName' (Ashlar Worlds has '$worldName' in no group)" else "World group '$name' of Ashlar Worlds"
        }

        // Check world-based matching
        val explicitMatch = groups.values
            .filter { it.worlds.contains(worldName) }
            .maxByOrNull { it.priority }

        if (explicitMatch != null) {
            return "Explicit world assignment to '${explicitMatch.name}'"
        }

        val patternMatch = groups.values
            .filter { it.matchesPattern(worldName) }
            .maxByOrNull { it.priority }

        if (patternMatch != null) {
            return "Pattern match to '${patternMatch.name}'"
        }

        return "Default group '${defaultGroupName}'"
    }

    /**
     * Creates a new group.
     */
    fun createGroup(
        name: String,
        settings: GroupSettings? = null,
        worlds: Set<String> = emptySet(),
        patterns: List<String> = emptyList(),
        priority: Int = 0,
        parent: String? = null
    ): Result<InventoryGroup> {
        if (groups.containsKey(name)) {
            return Result.failure(LocalizedArgumentException("failure-group-exists", "Group '$name' already exists", "group" to name))
        }

        val compiledPatterns = patterns.mapNotNull { WorldPattern.fromString(it) }
        if (compiledPatterns.size != patterns.size) {
            return Result.failure(LocalizedArgumentException("failure-group-bad-pattern", "Invalid regex pattern in patterns list"))
        }

        // Without settings the group follows the defaults; the settings given that differ from them
        // are the ones it sets itself (saved to groups.yml, overriding a parent's).
        val defaults = defaultSettings()
        val group = Group(
            name = name,
            worlds = worlds,
            patterns = compiledPatterns,
            priority = priority,
            parent = parent,
            settings = settings ?: defaults,
            isDefault = false,
            explicitSettings = settings?.let { changedSettings(defaults, it) } ?: emptySet()
        )

        groups[name] = group
        saveToConfig()

        Logging.info("Created group '$name'")
        return Result.success(group.toApiModel())
    }

    /**
     * Deletes a group.
     */
    fun deleteGroup(name: String): Result<Unit> {
        if (name == defaultGroupName) {
            return Result.failure(LocalizedArgumentException("failure-group-default", "Cannot delete the default group"))
        }

        if (!groups.containsKey(name)) {
            return Result.failure(LocalizedArgumentException("failure-group-not-found", "Group '$name' not found", "group" to name))
        }

        if (membership.groups.any { it.equals(name, ignoreCase = true) }) decidedElsewhere()?.let { return Result.failure(it) }

        groups.remove(name)
        saveToConfig()

        Logging.info("Deleted group '$name'")
        return Result.success(Unit)
    }

    /**
     * Modifies an existing group.
     */
    fun modifyGroup(name: String, modifier: GroupModifier.() -> Unit): Result<InventoryGroup> {
        val group = groups[name]
            ?: return Result.failure(LocalizedArgumentException("failure-group-not-found", "Group '$name' not found", "group" to name))

        val groupModifier = GroupModifierImpl(group) { ownSettings(it) }
        modifier(groupModifier)

        saveToConfig()

        Logging.info("Modified group '$name'")
        return Result.success(group.toApiModel())
    }

    /**
     * Assigns a world to a group.
     */
    fun assignWorldToGroup(worldName: String, groupName: String): Result<Unit> {
        decidedElsewhere()?.let { return Result.failure(it) }
        val group = groups[groupName]
            ?: return Result.failure(LocalizedArgumentException("failure-group-not-found", "Group '$groupName' not found", "group" to groupName))

        // Remove from other groups first
        groups.values.forEach { g ->
            if (g.name != groupName) {
                g.removeWorld(worldName)
            }
        }

        group.addWorld(worldName)
        saveToConfig()

        Logging.info("Assigned world '$worldName' to group '$groupName'")
        return Result.success(Unit)
    }

    /**
     * Removes a world's explicit assignment.
     */
    fun unassignWorld(worldName: String): Result<Unit> {
        decidedElsewhere()?.let { return Result.failure(it) }
        var found = false
        groups.values.forEach { group ->
            if (group.removeWorld(worldName)) {
                found = true
            }
        }

        if (found) {
            saveToConfig()
            Logging.info("Unassigned world '$worldName'")
        }

        return Result.success(Unit)
    }

    /**
     * Gets all explicit world-to-group assignments.
     */
    fun getWorldAssignments(): Map<String, String> {
        if (membership.state != WorldMembership.State.OWN) {
            return plugin.plugin.server.worlds.mapNotNull { world ->
                membership.groupOf(world.name)?.takeIf { it.isNotEmpty() }?.let { world.name to (groupNamed(it)?.name ?: it) }
            }.toMap()
        }
        val assignments = mutableMapOf<String, String>()
        groups.values.forEach { group ->
            group.worlds.forEach { world ->
                assignments[world] = group.name
            }
        }
        return assignments
    }

    /**
     * Adds a pattern to a group.
     */
    fun addPattern(groupName: String, pattern: String): Result<Unit> {
        decidedElsewhere()?.let { return Result.failure(it) }
        val group = groups[groupName]
            ?: return Result.failure(LocalizedArgumentException("failure-group-not-found", "Group '$groupName' not found", "group" to groupName))

        if (!group.addPattern(pattern)) {
            return Result.failure(LocalizedArgumentException("failure-pattern-invalid", "Invalid or duplicate pattern: $pattern", "pattern" to pattern))
        }

        saveToConfig()
        return Result.success(Unit)
    }

    /**
     * Removes a pattern from a group.
     */
    fun removePattern(groupName: String, pattern: String): Result<Unit> {
        decidedElsewhere()?.let { return Result.failure(it) }
        val group = groups[groupName]
            ?: return Result.failure(LocalizedArgumentException("failure-group-not-found", "Group '$groupName' not found", "group" to groupName))

        if (!group.removePattern(pattern)) {
            return Result.failure(LocalizedArgumentException("failure-pattern-not-found", "Pattern not found: $pattern", "pattern" to pattern))
        }

        saveToConfig()
        return Result.success(Unit)
    }

    /**
     * Gets patterns for a group.
     */
    fun getPatterns(groupName: String): List<String> {
        return groups[groupName]?.patternStrings ?: emptyList()
    }

    // ═══════════════════════════════════════════════════════════════════
    // World Group Inheritance
    // ═══════════════════════════════════════════════════════════════════

    // Cache for resolved settings to avoid repeated inheritance resolution
    private val resolvedSettingsCache = ConcurrentHashMap<String, GroupSettings>()

    /**
     * Resolves the effective settings for a group, including inherited settings.
     *
     * A group without a parent has its own settings. A child starts from its parent's resolved
     * settings and overrides only the ones it sets itself ([Group.explicitSettings]).
     *
     * @param groupName The name of the group
     * @return The resolved settings, or default settings if group not found
     */
    fun resolveSettings(groupName: String): GroupSettings {
        // Check cache first
        resolvedSettingsCache[groupName]?.let { return it }

        val group = getGroup(groupName) ?: return GroupSettings()

        // Check for circular inheritance
        val visited = mutableSetOf<String>()
        if (hasCircularInheritance(groupName, visited)) {
            Logging.warning("Circular inheritance detected for group '$groupName', using own settings")
            resolvedSettingsCache[groupName] = group.settings
            return group.settings
        }

        // A group without a parent runs with its own settings (unset ones are the defaults), the
        // same as effectiveSettings: a chain's root is what its children inherit from.
        val parentName = group.parent
        if (parentName == null) {
            resolvedSettingsCache[groupName] = group.settings
            return group.settings
        }

        // A child inherits every setting it does not set itself, also when it sets none.
        val merged = resolveSettings(parentName).merge(group.settings, group.explicitSettings)
        resolvedSettingsCache[groupName] = merged

        Logging.debug { "Resolved settings for '$groupName' (parent: '$parentName', explicit: ${group.explicitSettings.size} fields)" }
        return merged
    }

    /**
     * Checks if a group has circular inheritance.
     *
     * @param groupName The starting group name
     * @param visited Set of already visited group names
     * @return true if circular inheritance is detected
     */
    fun hasCircularInheritance(groupName: String, visited: MutableSet<String> = mutableSetOf()): Boolean {
        if (visited.contains(groupName)) {
            return true
        }

        val group = getGroup(groupName) ?: return false
        val parentName = group.parent ?: return false

        visited.add(groupName)
        return hasCircularInheritance(parentName, visited)
    }

    /**
     * Clears the resolved settings cache.
     * Should be called when group settings or inheritance changes.
     */
    fun clearSettingsCache() {
        resolvedSettingsCache.clear()
        Logging.debug { "Cleared resolved settings cache" }
    }

    /**
     * The settings a group has for every setting it does not set itself (and has no parent for):
     * config.yml's `player:` defaults.
     */
    fun defaultSettings(): GroupSettings = plugin.configManager.defaultGroupSettings()

    /**
     * Writes the groups as they are now (every change made at runtime: created, deleted and
     * modified groups, world assignments, patterns, settings, conditions, restrictions) to
     * groups.yml, so they survive a restart and a reload.
     */
    fun saveToConfig() {
        plugin.configManager.saveGroupsConfig(toGroupsConfig())
        clearSettingsCache() // Clear cache when config changes
        onChanged()
    }

    /** The groups as they are now, as the groups.yml model. */
    fun toGroupsConfig(): GroupsConfig {
        val current = plugin.configManager.groupsConfig
        return GroupsConfig(
            groups = groups.values.sortedBy { group ->
                // Keep the file's order; new groups go at the end.
                current.groups.keys.indexOf(group.name).let { if (it < 0) Int.MAX_VALUE else it }
            }.associateTo(LinkedHashMap()) { it.name to toGroupConfig(it) },
            defaultGroup = defaultGroupName,
            globalSettings = current.globalSettings
        )
    }

    private fun toGroupConfig(group: Group): GroupConfig = GroupConfig(
        worlds = group.worlds.toList(),
        patterns = group.patternStrings,
        priority = group.priority,
        parent = group.parent,
        settings = group.settings,
        conditions = group.conditions?.let { conditionsConfig(group.name, it) },
        template = group.templateSettings?.let {
            TemplateConfigSection(
                enabled = it.enabled,
                templateName = it.templateName,
                applyOn = it.applyOn.name,
                allowReset = it.allowReset,
                clearInventoryFirst = it.clearInventoryFirst
            )
        },
        restrictions = group.restrictions?.let {
            RestrictionConfigSection(
                mode = it.mode.name,
                onViolation = it.onViolation.name,
                notifyPlayer = it.notifyPlayer,
                notifyAdmins = it.notifyAdmins,
                blacklist = it.blacklist,
                whitelist = it.whitelist,
                stripOnExit = it.stripOnExit
            )
        },
        explicitSettings = group.explicitSettings,
        regions = group.regions.map { it.toString() }
    )

    /** [conditions] as groups.yml writes them: as loaded when unchanged, else from the model. */
    private fun conditionsConfig(groupName: String, conditions: GroupConditions): ConditionsConfig {
        loadedConditions[groupName]?.let { (loaded, written) -> if (loaded == conditions) return written }
        return ConditionsConfig(
            permission = conditions.permission,
            schedule = conditions.schedule?.map { range ->
                ScheduleConfig(
                    start = range.getStartZoned().toLocalDateTime().format(SCHEDULE_FORMAT),
                    end = range.getEndZoned().toLocalDateTime().format(SCHEDULE_FORMAT),
                    timezone = range.timezone.id
                )
            },
            cron = conditions.cron,
            placeholder = conditions.placeholder?.let { PlaceholderConfig(it.placeholder, it.operator.name, it.value) },
            placeholders = conditions.placeholders?.map { PlaceholderConfig(it.placeholder, it.operator.name, it.value) },
            requireAll = conditions.requireAll
        )
    }

    private companion object {
        /** The schedule time format groups.yml uses (TimeRange.fromStrings reads it). */
        val SCHEDULE_FORMAT: java.time.format.DateTimeFormatter =
            java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    }

    /**
     * Implementation of GroupModifier for modifying groups.
     */
    private class GroupModifierImpl(
        private val group: Group,
        private val effective: (Group) -> GroupSettings
    ) : GroupModifier {
        override fun addWorld(world: String) {
            group.addWorld(world)
        }

        override fun removeWorld(world: String) {
            group.removeWorld(world)
        }

        override fun setWorlds(worlds: Set<String>) {
            group.setWorlds(worlds)
        }

        override fun addPattern(pattern: String) {
            group.addPattern(pattern)
        }

        override fun removePattern(pattern: String) {
            group.removePattern(pattern)
        }

        override fun setPatterns(patterns: List<String>) {
            group.setPatterns(patterns)
        }

        override fun setPriority(priority: Int) {
            group.priority = priority
        }

        override fun setParent(parent: String?) {
            group.parent = parent
        }

        override fun modifySettings(modifier: GroupSettings.() -> GroupSettings) {
            // Starts from what the group runs with (inherited settings included); what is changed
            // is set by this group from now on, not inherited.
            val before = effective(group)
            group.settings = modifier(before)
            group.explicitSettings = group.explicitSettings + changedSettings(before, group.settings)
        }
    }
}

/** Names of the [GroupSettings] properties whose values differ between [a] and [b]. */
internal fun changedSettings(a: GroupSettings, b: GroupSettings): Set<String> =
    GroupSettings::class.java.declaredFields
        .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
        .filter { field ->
            field.isAccessible = true
            field.get(a) != field.get(b)
        }
        .map { it.name }
        .toSet()

/** The settings [group] has: its own, plus what it inherits from its parent chain ([GroupService.resolveSettings]). */
internal fun GroupService.ownSettings(group: Group): GroupSettings =
    if (group.parent == null) group.settings else resolveSettings(group.name)

/**
 * The settings [group] runs with: [ownSettings] without what Ashlar Worlds runs itself. Everything
 * that applies or saves a player's state reads settings through this.
 */
fun GroupService.effectiveSettings(group: Group): GroupSettings = withoutOwned(ownSettings(group), membership.owns)

/** [effectiveSettings] for the API model of a group. */
fun GroupService.effectiveSettings(group: InventoryGroup): GroupSettings =
    withoutOwned(if (group.parent == null) group.settings else resolveSettings(group.name), membership.owns)

/** [settings] with the behaviours in [owned] off: another plugin sets the gamemode, flight or respawn point. */
internal fun withoutOwned(settings: GroupSettings, owned: Set<String>): GroupSettings {
    if (owned.isEmpty()) return settings
    var out = settings
    if (WorldMembership.GAME_MODE in owned) out = out.copy(saveGameMode = false, enforceGameMode = null)
    if (WorldMembership.FLIGHT in owned) out = out.copy(saveFlying = false, saveAllowFlight = false)
    if (WorldMembership.RESPAWN in owned) out = out.copy(saveRespawnPoint = false)
    return out
}
