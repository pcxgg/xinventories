package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.internal.model.legacy.model.GroupSettings
import sh.pcx.ashlar.inventories.internal.model.legacy.model.LocationRestoreMode
import sh.pcx.ashlar.inventories.internal.config.settings.Settings
import sh.pcx.ashlar.inventories.internal.config.settings.SettingsGen
import sh.pcx.ashlar.inventories.internal.lang.LangGen
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.mortar.bukkit.config.BukkitRegistries
import sh.pcx.mortar.bukkit.config.BukkitYaml
import sh.pcx.mortar.core.config.ConfigFile
import sh.pcx.mortar.core.config.Source
import sh.pcx.mortar.core.lang.Languages
import sh.pcx.mortar.model.yaml.LinePatcher
import org.bukkit.GameMode
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File

/**
 * The settings in force: config.yml ([mainConfig], from Mortar's [settingsFile]), groups.yml
 * ([groupsConfig], read and written here) and the messages ([messagesConfig], from Mortar's
 * language files).
 *
 * Mortar loads and reloads config.yml and lang/ itself and calls [loadAll] afterwards. Without
 * [mortarFile] (unit tests) this class loads them the same way on its own.
 */
class ConfigManager(
    private val plugin: PluginContext,
    private val mortarFile: ConfigFile<Settings>? = null,
    private val mortarLanguages: () -> Languages? = { null }
) {

    private val folder: File = plugin.plugin.dataFolder

    /** config.yml: read, checked, migrated and changed line by line by Mortar. */
    val settingsFile: ConfigFile<Settings> by lazy {
        mortarFile ?: run {
            LegacyConfig.prepare(folder.toPath(), Logging::warning)
            ConfigFile.builder(SettingsGen.SPEC, folder.toPath(), BukkitYaml.INSTANCE)
                .registries(BukkitRegistries.INSTANCE)
                .build()
        }
    }

    private var ownLanguages: Languages? = null

    var mainConfig: MainConfig = MainConfig()
        private set

    var groupsConfig: GroupsConfig = GroupsConfig()
        private set

    var messagesConfig: MessagesConfig = MessagesConfig()
        private set

    private val groupsFile: File = File(folder, "groups.yml")

    /**
     * What the last [loadAll] found wrong with the files (one line each), for the console and the
     * reload command. Empty when every file was read.
     */
    var problems: List<String> = emptyList()
        private set

    /**
     * False when config.yml or groups.yml could not be read at startup and there is no last-good
     * copy to start from. The plugin must not run then: the defaults would open the wrong storage
     * backend or put every world in one group.
     */
    var usable: Boolean = true
        private set

    /** Whether a load has put settings in force; a later load (a reload) never replaces them with broken ones. */
    private var inForce = false

    /**
     * Loads the configuration files.
     *
     * Every file is parsed strictly: a file that is not valid YAML never turns into defaults. A
     * file that loads is copied to `<name>.last-good.yml`. At startup a broken file is replaced
     * by its last-good copy; without one, a broken config.yml or groups.yml makes the plugin
     * [unusable][usable]. On a reload the settings of a broken file stay in force.
     *
     * @return true when every file was read as it is
     */
    fun loadAll(): Boolean {
        val found = mutableListOf<String>()
        problems = found
        return try {
            val groups = readStrict(groupsFile, resource = "groups.yml")
            val broken = listOfNotNull(
                (if (inForce) readStrict(File(folder, "config.yml")) else null) as? FileRead.Broken, groups as? FileRead.Broken
            )
            broken.forEach { found += "${it.file.name} cannot be read: ${it.error}" }
            if (inForce && broken.isNotEmpty()) {
                found.forEach { Logging.severe(it) }
                Logging.severe("Reload cancelled: every setting in force is kept until the file is fixed")
                return false
            }
            val configRead = loadSettings(found)
            if (!usable || !loadGroupsConfig(groups, found)) {
                usable = false
                return false
            }
            loadMessages()
            inForce = true
            configRead && groups !is FileRead.Broken
        } catch (e: Exception) {
            Logging.error("Failed to load configuration", e)
            found += "Failed to load configuration: ${e.message}"
            false
        }
    }

    /** Reads the files again; what a file that cannot be read holds stays in force (see [loadAll]). */
    fun reloadAll(): Boolean = loadAll()

    /** Whether config.yml or groups.yml is not valid YAML now: a reload must not start then. */
    fun brokenFiles(): Boolean =
        readStrict(File(folder, "config.yml")) is FileRead.Broken || readStrict(groupsFile, resource = "groups.yml") is FileRead.Broken

    /** config.yml, as Mortar has it. False when the settings do not come from the file as it is now. */
    private fun loadSettings(found: MutableList<String>): Boolean {
        val file = settingsFile
        if (mortarFile == null) {
            if (inForce) file.reload() else file.load()
            file.snapshot().problems().forEach { Logging.warning(it.toString()) }
        }
        val snapshot = file.snapshot()
        usable = snapshot.source() != Source.DEFAULTS
        snapshot.problems().map { it.toString() }.filter { it !in found }.forEach { found += it }
        if (!usable) {
            Logging.severe(
                "config.yml cannot be read and there is no earlier copy to start from. Ashlar Inventories will not start: " +
                    "the defaults could open the wrong storage backend. Fix config.yml and restart the server."
            )
            return false
        }
        mainConfig = SettingsMapping(folder) { message ->
            Logging.warning("config.yml: $message")
            found += "config.yml: $message"
        }.mainConfig(snapshot.settings())
        Logging.setDebug(mainConfig.debug)
        return snapshot.source() == Source.FILE
    }

    /** The messages of every language, from Mortar's language files. */
    private fun loadMessages() {
        val languages = mortarLanguages() ?: run {
            LegacyMessageFiles.convert(folder.toPath(), Logging::info)
            val settings = settingsFile.settings().language.languages()
            Languages.load(LangGen.BUNDLE.bundleSpec(), folder.toPath(), settings) { Logging.warning(it) }.also { ownLanguages = it }
        }
        messagesConfig = MessagesConfig.from(languages)
    }

    /**
     * Writes the players whose data never expires into config.yml (`expiration.excluded-players`).
     *
     * @return false when the file could not be changed
     */
    fun saveExcludedPlayers(uuids: List<String>): Boolean = writeSetting(listOf("expiration", "excluded-players"), uuids)

    /**
     * Writes the shared slots of [updatedConfig] into config.yml. An entry without an enforced item
     * keeps the one the file has for the same slots.
     */
    fun saveMainConfig(updatedConfig: MainConfig) {
        val before = mainConfig.sharedSlots.slots
        val slots = updatedConfig.sharedSlots.slots.map { entry ->
            linkedMapOf<String, Any>().apply {
                entry.slot?.let { put("slot", it) }
                entry.slots?.let { put("slots", it) }
                put("mode", entry.mode)
                val item = entry.item ?: before.find { it.slot == entry.slot && it.slots == entry.slots }?.item
                item?.let {
                    put("item", linkedMapOf<String, Any>("type" to it.type, "amount" to it.amount).apply {
                        it.displayName?.let { name -> put("display-name", name) }
                        it.lore?.let { lore -> put("lore", lore) }
                    })
                }
            }
        }
        writeSetting(listOf("shared-slots", "enabled"), updatedConfig.sharedSlots.enabled)
        writeSetting(listOf("shared-slots", "slots"), slots)
    }

    /** Changes one key of config.yml in place (the owner's comments stay) and puts the file in force. */
    @Synchronized
    private fun writeSetting(path: List<String>, value: Any): Boolean {
        val file = settingsFile.path()
        val key = path.joinToString(".")
        return try {
            when (val result = LinePatcher.set(java.nio.file.Files.readString(file), path, value)) {
                is LinePatcher.Patched -> {
                    writeAtomically(file.toFile(), result.text())
                    settingsFile.reload()
                    loadSettings(mutableListOf())
                }
                is LinePatcher.Refused -> {
                    Logging.warning("config.yml: $key could not be written (${result.reason()}, line ${result.line()}); change it in the file")
                    false
                }
                else -> false
            }
        } catch (e: java.io.IOException) {
            Logging.error("config.yml: $key could not be written", e)
            false
        }
    }

    /** A configuration file as [readStrict] found it. */
    private sealed interface FileRead {
        val file: File

        /** The file parsed. */
        class Ok(override val file: File, val yaml: YamlConfiguration, val text: String) : FileRead

        /** The file does not exist (and has no bundled copy to write). */
        class Missing(override val file: File) : FileRead

        /** The file exists but is not valid YAML, or cannot be read. */
        class Broken(override val file: File, val error: String) : FileRead
    }

    /**
     * Reads [file] strictly (unlike `YamlConfiguration.loadConfiguration`, which turns a file it
     * cannot parse into an empty one). A missing file is written from the bundled [resource]
     * first, when there is one.
     */
    private fun readStrict(file: File, resource: String? = null): FileRead {
        if (!file.exists() && resource != null) plugin.plugin.saveResource(resource, false)
        if (!file.exists()) return FileRead.Missing(file)
        return try {
            val text = file.readText(Charsets.UTF_8)
            FileRead.Ok(file, YamlConfiguration().apply { loadFromString(text) }, text)
        } catch (e: Exception) {
            FileRead.Broken(file, firstLine(e.message ?: e.javaClass.simpleName))
        }
    }

    private fun firstLine(text: String): String = text.lineSequence().first().trim()

    /** The copy of [file] kept from the last time it loaded: `groups.last-good.yml` for groups.yml. */
    fun lastGoodFile(file: File): File = File(file.parentFile, "${file.nameWithoutExtension}.last-good.yml")

    /** Keeps [read] as the last-good copy of its file. Failing to is reported, never fatal. */
    private fun saveLastGood(read: FileRead.Ok) {
        try {
            writeAtomically(lastGoodFile(read.file), read.text)
        } catch (e: Exception) {
            Logging.warning("Could not save ${lastGoodFile(read.file).name} (the fallback for a broken ${read.file.name}): ${e.message}")
        }
    }

    /** The last-good copy of [broken]'s file, when there is one and it parses. */
    private fun readLastGood(broken: FileRead.Broken, found: MutableList<String>): FileRead.Ok? {
        val copy = lastGoodFile(broken.file)
        if (!copy.isFile) return null
        return when (val read = readStrict(copy)) {
            is FileRead.Ok -> read
            is FileRead.Broken -> null.also { found += "${copy.name} cannot be read either: ${read.error}" }
            is FileRead.Missing -> null
        }
    }

    /**
     * Writes [config] to groups.yml and makes it the loaded model.
     *
     * The caller passes the groups as they are now (GroupService.saveToConfig passes its own), so
     * every change made at runtime reaches the file. The existing file is updated in place, key by
     * key, so the comments on the keys that stay are kept; a group that no longer exists is
     * removed. A group's settings are written only where the group sets them itself
     * ([GroupConfig.explicitSettings]): a setting it does not set stays unset and keeps following
     * the defaults (and, in a group with a parent, the parent). The file is written to a temporary
     * file and moved over groups.yml, so a crash mid-write never leaves half a file. An unreadable
     * groups.yml is copied aside before it is replaced.
     *
     * @return true when the file was written
     */
    @Synchronized
    fun saveGroupsConfig(config: GroupsConfig): Boolean {
        groupsConfig = config
        return try {
            val yaml = YamlConfiguration()
            if (groupsFile.exists()) {
                try {
                    yaml.load(groupsFile)
                } catch (e: Exception) {
                    val aside = File(groupsFile.parentFile, "groups.yml.unreadable-${System.currentTimeMillis()}")
                    groupsFile.copyTo(aside, overwrite = true)
                    Logging.warning("groups.yml could not be read (${e.message}); kept a copy as ${aside.name} and wrote a new one")
                }
            }
            writeGroups(yaml, config)
            writeAtomically(groupsFile, yaml.saveToString())
            Logging.debug { "Saved groups configuration" }
            true
        } catch (e: Exception) {
            Logging.error("Failed to save groups configuration", e)
            false
        }
    }

    private fun writeGroups(yaml: YamlConfiguration, config: GroupsConfig) {
        val groupsSection = yaml.getConfigurationSection("groups") ?: yaml.createSection("groups")
        groupsSection.getKeys(false)
            .filter { it !in config.groups && groupsSection.isConfigurationSection(it) }
            .forEach { groupsSection.set(it, null) }

        config.groups.forEach { (name, group) ->
            val section = groupsSection.getConfigurationSection(name) ?: groupsSection.createSection(name)
            put(section, "worlds", group.worlds)
            put(section, "patterns", group.patterns)
            put(section, "priority", group.priority)
            put(section, "parent", group.parent)
            put(section, "regions", group.regions.ifEmpty { null })
            writeSubsection(section, "settings", groupSettingValues(group.settings, group.explicitSettings))
            writeSubsection(section, "conditions", group.conditions?.let(::conditionValues))
            writeSubsection(section, "template", group.template?.let(::templateValues))
            writeSubsection(section, "restrictions", group.restrictions?.let(::restrictionValues))
        }

        put(yaml, "default-group", config.defaultGroup)
        writeSubsection(
            yaml, "global-settings", linkedMapOf(
                "notify-on-switch" to config.globalSettings.notifyOnSwitch,
                "switch-sound" to config.globalSettings.switchSound,
                "switch-sound-volume" to config.globalSettings.switchSoundVolume.toDouble(),
                "switch-sound-pitch" to config.globalSettings.switchSoundPitch.toDouble()
            )
        )
    }

    /**
     * Sets [key] to [value], keeping the comment on an existing key. A null value removes the key,
     * except a key already written as null (`parent: null`), which stays as the owner wrote it.
     */
    private fun put(section: ConfigurationSection, key: String, value: Any?) {
        if (value == null) {
            if (section.get(key) != null) section.set(key, null)
            return
        }
        section.set(key, if (value is Set<*>) value.toList() else value)
    }

    /**
     * Writes [values] (dotted keys allowed) into the subsection [key] of [parent], in place. Keys of
     * the subsection that [values] does not list are removed. A null map removes the subsection; an
     * empty one leaves no subsection behind unless the file had one.
     */
    private fun writeSubsection(
        parent: ConfigurationSection,
        key: String,
        values: Map<String, Any?>?
    ) {
        if (values == null) {
            if (parent.contains(key)) parent.set(key, null)
            return
        }
        val existed = parent.isConfigurationSection(key)
        val section = parent.getConfigurationSection(key) ?: parent.createSection(key)
        section.getKeys(true)
            .filter { path -> values.keys.none { it == path || it.startsWith("$path.") } }
            .forEach { section.set(it, null) }
        values.forEach { (path, value) -> put(section, path, value) }
        section.getKeys(false)
            .filter { section.isConfigurationSection(it) && section.getConfigurationSection(it)!!.getKeys(false).isEmpty() }
            .forEach { section.set(it, null) }
        if (!existed && section.getKeys(false).isEmpty()) parent.set(key, null)
    }

    private fun writeAtomically(target: File, content: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(content, Charsets.UTF_8)
        try {
            java.nio.file.Files.move(
                temp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE
            )
        } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(temp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun conditionValues(conditions: ConditionsConfig): Map<String, Any?> = linkedMapOf(
        "permission" to conditions.permission,
        "cron" to conditions.cron,
        "require-all" to conditions.requireAll,
        "schedule" to conditions.schedule?.map { schedule ->
            linkedMapOf("start" to schedule.start, "end" to schedule.end, "timezone" to schedule.timezone)
                .filterValues { it != null }
        },
        "placeholder.placeholder" to conditions.placeholder?.placeholder,
        "placeholder.operator" to conditions.placeholder?.operator,
        "placeholder.value" to conditions.placeholder?.value,
        "placeholders" to conditions.placeholders?.map { placeholder ->
            linkedMapOf("placeholder" to placeholder.placeholder, "operator" to placeholder.operator, "value" to placeholder.value)
        }
    )

    private fun templateValues(template: TemplateConfigSection): Map<String, Any?> = linkedMapOf(
        "enabled" to template.enabled,
        "template-name" to template.templateName,
        "apply-on" to template.applyOn,
        "allow-reset" to template.allowReset,
        "clear-inventory-first" to template.clearInventoryFirst
    )

    private fun restrictionValues(restrictions: RestrictionConfigSection): Map<String, Any?> = linkedMapOf(
        "mode" to restrictions.mode,
        "on-violation" to restrictions.onViolation,
        "notify-player" to restrictions.notifyPlayer,
        "notify-admins" to restrictions.notifyAdmins,
        "blacklist" to restrictions.blacklist.ifEmpty { null },
        "whitelist" to restrictions.whitelist.ifEmpty { null },
        "strip-on-exit" to restrictions.stripOnExit.ifEmpty { null }
    )

    /**
     * Loads groups.yml, or its last-good copy at startup when it cannot be read. A broken
     * groups.yml is never read as "no groups".
     *
     * @return false when there is nothing safe to load from
     */
    private fun loadGroupsConfig(read: FileRead, found: MutableList<String>): Boolean {
        val yaml = when (read) {
            is FileRead.Missing -> YamlConfiguration()
            is FileRead.Ok -> read.yaml.also { saveLastGood(read) }
            is FileRead.Broken -> {
                val lastGood = readLastGood(read, found)
                if (lastGood == null) {
                    Logging.severe(
                        "groups.yml cannot be read (${read.error}) and there is no ${lastGoodFile(read.file).name} " +
                            "to start from. Ashlar Inventories will not start: without its groups every world would " +
                            "share one inventory. Fix groups.yml and restart the server."
                    )
                    return false
                }
                Logging.severe(
                    "groups.yml cannot be read (${read.error}). Starting from the last groups that loaded " +
                        "(${lastGoodFile(read.file).name}); fix groups.yml, then run /ashinv reload. Group changes " +
                        "made by command meanwhile are written to groups.yml, and the broken file is kept aside."
                )
                lastGood.yaml
            }
        }
        loadGroupsConfig(yaml)
        return true
    }

    private fun loadGroupsConfig(yaml: YamlConfiguration) {
        val groups = mutableMapOf<String, GroupConfig>()

        yaml.getConfigurationSection("groups")?.getKeys(false)?.forEach { name ->
            val section = yaml.getConfigurationSection("groups.$name")
            if (section != null) {
                groups[name] = loadGroupConfig(section)
            }
        }

        groupsConfig = GroupsConfig(
            groups = groups.ifEmpty {
                mapOf("survival" to GroupConfig(
                    worlds = listOf("world", "world_nether", "world_the_end"),
                    settings = defaultGroupSettings()
                ))
            },
            defaultGroup = yaml.getString("default-group", "survival")!!,
            globalSettings = GlobalSettings(
                notifyOnSwitch = yaml.getBoolean("global-settings.notify-on-switch", true),
                switchSound = yaml.getString("global-settings.switch-sound"),
                switchSoundVolume = yaml.getDouble("global-settings.switch-sound-volume", 0.5).toFloat(),
                switchSoundPitch = yaml.getDouble("global-settings.switch-sound-pitch", 1.2).toFloat()
            )
        )

        Logging.debug { "Loaded ${groups.size} groups from configuration" }
    }

    private fun loadGroupConfig(section: ConfigurationSection): GroupConfig {
        val (settings, explicit) = loadGroupSettingsWithExplicit(section.getConfigurationSection("settings"))
        return GroupConfig(
            worlds = section.getStringList("worlds"),
            patterns = section.getStringList("patterns"),
            priority = section.getInt("priority", 0),
            parent = section.getString("parent"),
            settings = settings,
            conditions = loadConditionsConfig(section.getConfigurationSection("conditions")),
            template = loadTemplateConfig(section.getConfigurationSection("template")),
            restrictions = loadRestrictionsConfig(section.getConfigurationSection("restrictions")),
            explicitSettings = explicit,
            regions = section.getStringList("regions")
        )
    }

    private fun loadConditionsConfig(section: ConfigurationSection?): ConditionsConfig? {
        if (section == null) return null

        val scheduleConfigs = section.getMapList("schedule").mapNotNull { map ->
            val start = map["start"] as? String ?: return@mapNotNull null
            val end = map["end"] as? String ?: return@mapNotNull null
            val timezone = map["timezone"] as? String
            ScheduleConfig(start, end, timezone)
        }.takeIf { it.isNotEmpty() }

        val placeholderConfig = section.getConfigurationSection("placeholder")?.let {
            PlaceholderConfig(
                placeholder = it.getString("placeholder") ?: return@let null,
                operator = it.getString("operator") ?: return@let null,
                value = it.getString("value") ?: return@let null
            )
        }

        val placeholderConfigs = section.getMapList("placeholders").mapNotNull { map ->
            val placeholder = map["placeholder"] as? String ?: return@mapNotNull null
            val operator = map["operator"] as? String ?: return@mapNotNull null
            val value = map["value"] as? String ?: return@mapNotNull null
            PlaceholderConfig(placeholder, operator, value)
        }.takeIf { it.isNotEmpty() }

        return ConditionsConfig(
            permission = section.getString("permission"),
            schedule = scheduleConfigs,
            cron = section.getString("cron"),
            placeholder = placeholderConfig,
            placeholders = placeholderConfigs,
            requireAll = section.getBoolean("require-all", true)
        )
    }

    private fun loadTemplateConfig(section: ConfigurationSection?): TemplateConfigSection? {
        if (section == null) return null

        return TemplateConfigSection(
            enabled = section.getBoolean("enabled", false),
            templateName = section.getString("template-name"),
            applyOn = section.getString("apply-on", "NONE")!!,
            allowReset = section.getBoolean("allow-reset", false),
            clearInventoryFirst = section.getBoolean("clear-inventory-first", true)
        )
    }

    private fun loadRestrictionsConfig(section: ConfigurationSection?): RestrictionConfigSection? {
        if (section == null) return null

        return RestrictionConfigSection(
            mode = section.getString("mode", "NONE")!!,
            onViolation = section.getString("on-violation", "REMOVE")!!,
            notifyPlayer = section.getBoolean("notify-player", true),
            notifyAdmins = section.getBoolean("notify-admins", true),
            blacklist = section.getStringList("blacklist"),
            whitelist = section.getStringList("whitelist"),
            stripOnExit = section.getStringList("strip-on-exit")
        )
    }

    /**
     * The settings a group has for every setting it does not set in groups.yml: config.yml's
     * `player:` section over the built-in defaults.
     */
    fun defaultGroupSettings(): GroupSettings = mainConfig.player.toGroupSettings()

    private fun loadGroupSettings(section: ConfigurationSection?): GroupSettings {
        val d = defaultGroupSettings()
        if (section == null) return d

        return GroupSettings(
            saveHealth = section.getBoolean("save-health", d.saveHealth),
            saveHunger = section.getBoolean("save-hunger", d.saveHunger),
            saveSaturation = section.getBoolean("save-saturation", d.saveSaturation),
            saveExhaustion = section.getBoolean("save-exhaustion", d.saveExhaustion),
            saveExperience = section.getBoolean("save-experience", d.saveExperience),
            savePotionEffects = section.getBoolean("save-potion-effects", d.savePotionEffects),
            saveEnderChest = section.getBoolean("save-ender-chest", d.saveEnderChest),
            saveGameMode = section.getBoolean("save-gamemode", d.saveGameMode),
            separateGameModeInventories = section.getBoolean("separate-gamemode-inventories", d.separateGameModeInventories),
            clearOnDeath = section.getBoolean("clear-on-death", d.clearOnDeath),
            clearOnJoin = section.getBoolean("clear-on-join", d.clearOnJoin),
            separateEconomy = section.getBoolean("separate-economy", d.separateEconomy),
            saveStatistics = section.getBoolean("save-statistics", d.saveStatistics),
            saveAdvancements = section.getBoolean("save-advancements", d.saveAdvancements),
            saveRecipes = section.getBoolean("save-recipes", d.saveRecipes),
            saveInventory = section.getBoolean("save-inventory", d.saveInventory),
            saveFlying = section.getBoolean("save-flying", d.saveFlying),
            saveAllowFlight = section.getBoolean("save-allow-flight", d.saveAllowFlight),
            saveDisplayName = section.getBoolean("save-display-name", d.saveDisplayName),
            saveFallDistance = section.getBoolean("save-fall-distance", d.saveFallDistance),
            saveFireTicks = section.getBoolean("save-fire-ticks", d.saveFireTicks),
            saveMaximumAir = section.getBoolean("save-maximum-air", d.saveMaximumAir),
            saveRemainingAir = section.getBoolean("save-remaining-air", d.saveRemainingAir),
            saveAbsorption = section.getBoolean("save-absorption", d.saveAbsorption),
            saveHeldSlot = section.getBoolean("save-held-slot", d.saveHeldSlot),
            saveFreezeTicks = section.getBoolean("save-freeze-ticks", d.saveFreezeTicks),
            saveAttributes = section.getBoolean("save-attributes", d.saveAttributes),
            savePersistentData = section.getBoolean("save-persistent-data", d.savePersistentData),
            persistentDataAllow = section.getStringList("persistent-data-namespaces.allow").map { it.lowercase() },
            persistentDataDeny = section.getStringList("persistent-data-namespaces.deny").map { it.lowercase() },
            saveRespawnPoint = section.getBoolean("save-respawn-point", d.saveRespawnPoint),
            saveLocation = section.getBoolean("save-location", d.saveLocation),
            restoreLocation = parseRestoreLocation(section),
            enforceGameMode = parseEnforcedGameMode(section)
        )
    }

    private fun parseRestoreLocation(section: ConfigurationSection): LocationRestoreMode {
        val raw = section.getString("restore-location") ?: return LocationRestoreMode.NEVER
        return LocationRestoreMode.parse(raw) ?: LocationRestoreMode.NEVER.also {
            Logging.warning(
                "Unknown restore-location '$raw' in group settings (${section.currentPath}); " +
                    "use never, at-spawn or always. Using never."
            )
        }
    }

    private fun parseEnforcedGameMode(section: ConfigurationSection): GameMode? {
        val raw = section.getString("enforce-gamemode")?.trim()
        if (raw.isNullOrEmpty() || raw.equals("none", ignoreCase = true)) return null
        return GameMode.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: null.also {
            Logging.warning(
                "Unknown enforce-gamemode '$raw' in group settings (${section.currentPath}); not enforcing one."
            )
        }
    }

    /**
     * Loads group settings and returns both the settings and which fields were explicitly set.
     * This enables proper inheritance merging where only explicitly set values override parent.
     */
    fun loadGroupSettingsWithExplicit(section: ConfigurationSection?): Pair<GroupSettings, Set<String>> {
        if (section == null) return defaultGroupSettings() to emptySet()

        val explicit = mutableSetOf<String>()
        val keys = section.getKeys(false)

        GROUP_SETTING_KEYS.forEach { (configKey, propName) ->
            if (keys.contains(configKey)) {
                explicit.add(propName)
            }
        }
        if (section.isSet("persistent-data-namespaces.allow")) explicit.add("persistentDataAllow")
        if (section.isSet("persistent-data-namespaces.deny")) explicit.add("persistentDataDeny")

        return loadGroupSettings(section) to explicit
    }

    /**
     * The settings a group sets itself ([explicit] property names), as groups.yml keys and values.
     * The settings it does not set are left out, so they stay unset in the file.
     */
    private fun groupSettingValues(settings: GroupSettings, explicit: Set<String>): Map<String, Any?> {
        val values = linkedMapOf<String, Any?>()
        GROUP_SETTING_KEYS.forEach { (key, property) ->
            if (property in explicit) values[key] = groupSettingValue(settings, property)
        }
        if ("persistentDataAllow" in explicit) values["persistent-data-namespaces.allow"] = settings.persistentDataAllow
        if ("persistentDataDeny" in explicit) values["persistent-data-namespaces.deny"] = settings.persistentDataDeny
        return values
    }

    /** One setting as groups.yml writes it. */
    private fun groupSettingValue(settings: GroupSettings, property: String): Any = when (property) {
        "restoreLocation" -> settings.restoreLocation.name.lowercase().replace('_', '-')
        // "none" rather than no key: a child that sets it overrides an enforcing parent.
        "enforceGameMode" -> settings.enforceGameMode?.name ?: "none"
        else -> GroupSettings::class.java.getDeclaredField(property).let { field ->
            field.isAccessible = true
            field.get(settings)
        }
    }
}

/** Group setting keys in groups.yml and the GroupSettings property each sets. */
private val GROUP_SETTING_KEYS = mapOf(
    "save-health" to "saveHealth",
    "save-hunger" to "saveHunger",
    "save-saturation" to "saveSaturation",
    "save-exhaustion" to "saveExhaustion",
    "save-experience" to "saveExperience",
    "save-potion-effects" to "savePotionEffects",
    "save-ender-chest" to "saveEnderChest",
    "save-gamemode" to "saveGameMode",
    "separate-gamemode-inventories" to "separateGameModeInventories",
    "clear-on-death" to "clearOnDeath",
    "clear-on-join" to "clearOnJoin",
    "separate-economy" to "separateEconomy",
    "save-statistics" to "saveStatistics",
    "save-advancements" to "saveAdvancements",
    "save-recipes" to "saveRecipes",
    "save-inventory" to "saveInventory",
    "save-flying" to "saveFlying",
    "save-allow-flight" to "saveAllowFlight",
    "save-display-name" to "saveDisplayName",
    "save-fall-distance" to "saveFallDistance",
    "save-fire-ticks" to "saveFireTicks",
    "save-maximum-air" to "saveMaximumAir",
    "save-remaining-air" to "saveRemainingAir",
    "save-absorption" to "saveAbsorption",
    "save-held-slot" to "saveHeldSlot",
    "save-freeze-ticks" to "saveFreezeTicks",
    "save-attributes" to "saveAttributes",
    "save-persistent-data" to "savePersistentData",
    "save-respawn-point" to "saveRespawnPoint",
    "save-location" to "saveLocation",
    "restore-location" to "restoreLocation",
    "enforce-gamemode" to "enforceGameMode"
)
