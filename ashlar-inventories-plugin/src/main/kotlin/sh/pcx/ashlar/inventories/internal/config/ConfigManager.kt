package sh.pcx.ashlar.inventories.internal.config

import sh.pcx.ashlar.inventories.internal.config.migrations.Migration_3_to_4
import sh.pcx.ashlar.inventories.internal.storage.query.SqlSchema
import sh.pcx.ashlar.inventories.internal.util.ItemFormat
import sh.pcx.ashlar.inventories.PluginContext
import sh.pcx.ashlar.inventories.api.model.GroupSettings
import sh.pcx.ashlar.inventories.api.model.LocationRestoreMode
import org.bukkit.GameMode
import sh.pcx.ashlar.inventories.api.model.StorageType
import sh.pcx.ashlar.inventories.internal.model.ConflictStrategy
import sh.pcx.ashlar.inventories.internal.model.MergeRule
import sh.pcx.ashlar.inventories.internal.util.Logging
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File

/**
 * Manages loading and saving of all configuration files.
 */
class ConfigManager(private val plugin: PluginContext) {

    private companion object {
        /** Translations that ship in the jar (see README for which are machine-drafted). */
        val BUNDLED_LANGUAGES = listOf("de", "es", "fr")
    }

    var mainConfig: MainConfig = MainConfig()
        private set

    var groupsConfig: GroupsConfig = GroupsConfig()
        private set

    var messagesConfig: MessagesConfig = MessagesConfig()
        private set

    private val groupsFile: File = File(plugin.plugin.dataFolder, "groups.yml")
    private val messagesFile: File = File(plugin.plugin.dataFolder, "messages.yml")
    private val configFile: File = File(plugin.plugin.dataFolder, "config.yml")

    /**
     * The config migrator instance for handling version migrations.
     */
    val configMigrator: ConfigMigrator = ConfigMigrator(plugin)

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

    /** True while config.yml cannot be read and the settings in force came from elsewhere. */
    private var mainConfigBroken = false

    /**
     * Loads all configuration files.
     *
     * Every file is parsed strictly: a file that is not valid YAML never turns into defaults. A
     * file that loads is copied to `<name>.last-good.yml`. At startup a broken file is replaced
     * by its last-good copy; without one, a broken config.yml or groups.yml makes the plugin
     * [unusable][usable] (messages.yml falls back to the bundled messages). On a reload a broken
     * file cancels the reload and every setting in force is kept.
     *
     * @return true when every file was read as it is
     */
    fun loadAll(): Boolean {
        val found = mutableListOf<String>()
        problems = found
        return try {
            val config = readStrict(configFile)
            val groups = readStrict(groupsFile, resource = "groups.yml")
            val messages = readStrict(messagesFile, resource = "messages.yml")

            val broken = listOf(config, groups, messages).filterIsInstance<FileRead.Broken>()
            broken.forEach { found += "${it.file.name} cannot be read: ${it.error}" }
            if (config is FileRead.Broken) mainConfigBroken = true
            if (broken.isNotEmpty() && inForce) {
                found.forEach { Logging.severe(it) }
                Logging.severe("Reload cancelled: every setting in force is kept until the file is fixed")
                return false
            }

            if (!loadMainConfig(config, found) || !loadGroupsConfig(groups, found)) {
                usable = false
                return false
            }
            loadMessagesConfig(messages, found)
            inForce = true
            usable = true
            broken.isEmpty()
        } catch (e: Exception) {
            Logging.error("Failed to load configuration", e)
            found += "Failed to load configuration: ${e.message}"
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

    /** The copy of [file] kept from the last time it loaded: `config.last-good.yml` for config.yml. */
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
     * Applies config migrations to config.yml (which has just parsed) and returns the file as it
     * is afterwards.
     */
    private fun migrateConfig(read: FileRead.Ok): FileRead {
        when (val result = configMigrator.migrate(configFile)) {
            is MigrationResult.Success -> if (result.migrationsApplied > 0) {
                Logging.info("Config migration completed: v${result.fromVersion} -> v${result.toVersion}")
                return readStrict(configFile)
            }
            is MigrationResult.Failure -> {
                Logging.error("Config migration failed: ${result.error}")
                if (result.lastSuccessfulVersion != null) {
                    Logging.warning("Last successful migration version: ${result.lastSuccessfulVersion}")
                }
            }
        }
        return read
    }

    /**
     * Reloads all configuration files. A file that cannot be read cancels the reload and keeps
     * the settings in force (see [loadAll]).
     */
    fun reloadAll(): Boolean = loadAll()

    /**
     * Writes Bukkit's copy of config.yml (`plugin.config`) to the file. While config.yml cannot be
     * read, that copy holds the last-good settings: the broken file is copied aside first
     * (`config.yml.unreadable-<time>`) so the owner's edits are not lost.
     */
    fun saveBukkitConfig() {
        if (mainConfigBroken && configFile.exists()) {
            val aside = File(configFile.parentFile, "config.yml.unreadable-${System.currentTimeMillis()}")
            configFile.copyTo(aside, overwrite = true)
            Logging.warning("config.yml could not be read; kept a copy as ${aside.name} before writing the settings in force")
            mainConfigBroken = false
        }
        plugin.plugin.saveConfig()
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

    /** A database server section (`storage.mysql`, `storage.postgresql`) over [defaults]. */
    private fun sqlServerConfig(
        config: ConfigurationSection,
        path: String,
        defaults: SqlServerConfig,
    ) = SqlServerConfig(
        host = config.getString("$path.host", defaults.host)!!,
        port = config.getInt("$path.port", defaults.port),
        database = config.getString("$path.database", defaults.database)!!,
        username = config.getString("$path.username", defaults.username)!!,
        password = config.getString("$path.password", defaults.password)!!,
        pool = PoolConfig(
            maximumPoolSize = config.getInt("$path.pool.maximum-pool-size", defaults.pool.maximumPoolSize),
            minimumIdle = config.getInt("$path.pool.minimum-idle", defaults.pool.minimumIdle),
            connectionTimeout = config.getLong("$path.pool.connection-timeout", defaults.pool.connectionTimeout),
            idleTimeout = config.getLong("$path.pool.idle-timeout", defaults.pool.idleTimeout),
            maxLifetime = config.getLong("$path.pool.max-lifetime", defaults.pool.maxLifetime)
        ),
        useSsl = config.getBoolean("$path.use-ssl", defaults.useSsl),
        sslVerify = config.getConfigurationSection(path)?.let { Migration_3_to_4.sslVerify(it) } ?: defaults.sslVerify,
        properties = config.getString("$path.properties", defaults.properties)!!
    )

    private fun itemFormat(value: String): ItemFormat = ItemFormat.fromId(value) ?: run {
        problem(
            "storage.item-format: unknown format '$value' (${ItemFormat.entries.joinToString { it.id }}); using bukkit"
        )
        ItemFormat.BUKKIT
    }

    /** The configured table prefix, or the default (with a warning) when it is not usable in SQL. */
    private fun tablePrefix(value: String): String = try {
        SqlSchema.validatePrefix(value)
    } catch (e: IllegalArgumentException) {
        problem("storage.table-prefix: ${e.message}; using '${SqlSchema.DEFAULT_PREFIX}'")
        SqlSchema.DEFAULT_PREFIX
    }

    /**
     * Chooses what config.yml's settings come from: the file, its last-good copy at startup, or
     * (when there is no file at all) Bukkit's own copy. Bukkit's copy (`plugin.config`, which some
     * services read) is made to hold the same settings.
     *
     * @return false when there is nothing safe to load from
     */
    private fun loadMainConfig(read: FileRead, found: MutableList<String>): Boolean {
        val bukkit = plugin.plugin.config
        val config: org.bukkit.configuration.file.FileConfiguration = when (read) {
            is FileRead.Missing -> {
                if (inForce) plugin.plugin.reloadConfig()
                mainConfigBroken = false
                plugin.plugin.config
            }
            is FileRead.Ok -> {
                val current = migrateConfig(read)
                if (current !is FileRead.Ok) return loadMainConfig(current, found)
                saveLastGood(current)
                bukkit.loadFromString(current.text)
                mainConfigBroken = false
                current.yaml
            }
            is FileRead.Broken -> {
                mainConfigBroken = true
                val lastGood = readLastGood(read, found)
                if (lastGood == null) {
                    Logging.severe(
                        "config.yml cannot be read (${read.error}) and there is no ${lastGoodFile(read.file).name} " +
                            "to start from. xInventories will not start: the defaults could open the wrong storage " +
                            "backend. Fix config.yml and restart the server."
                    )
                    return false
                }
                Logging.severe(
                    "config.yml cannot be read (${read.error}). Starting from the last configuration that " +
                        "loaded (${lastGoodFile(read.file).name}); fix config.yml, then run /xinv reload."
                )
                bukkit.loadFromString(lastGood.text)
                lastGood.yaml
            }
        }
        mainConfig = readMainConfig(config, found)
        Logging.setDebug(mainConfig.debug)
        Logging.debug { "Loaded main configuration" }
        return true
    }

    // What the config.yml read in progress found wrong with it; see [problem].
    private var readProblems: MutableList<String>? = null

    /** Reports a problem with a config.yml setting: in the console, and in [problems]. */
    private fun problem(message: String) {
        Logging.warning("config.yml: $message")
        readProblems?.add("config.yml: $message")
    }

    /**
     * The settings in [config] (config.yml). A value that cannot be used is reported (console and
     * [problems]) and replaced by its default; reading never fails over one value.
     */
    internal fun readMainConfig(config: org.bukkit.configuration.file.FileConfiguration, problems: MutableList<String>): MainConfig {
        readProblems = problems
        try {
            checkValueKinds(config)
            warnKeptUnverified(config)
            return buildMainConfig(config)
        } finally {
            readProblems = null
        }
    }

    /**
     * A file that was never migrated to version 4 (it could not be rewritten, or the settings came
     * from its last-good copy) keeps unchecked TLS where `use-ssl` is on: said once per section
     * and load, so no install is left unverified without a word.
     */
    private fun warnKeptUnverified(config: ConfigurationSection) {
        Migration_3_to_4.SECTIONS.forEach { path ->
            val section = config.getConfigurationSection(path) ?: return@forEach
            if (Migration_3_to_4.keptUnverified(section)) Logging.warning(Migration_3_to_4.keptWarning(path))
        }
    }

    /** The bundled config.yml, parsed once: the kind of value each setting takes. */
    private val bundledConfig: YamlConfiguration? by lazy {
        try {
            ConfigManager::class.java.classLoader.getResourceAsStream("config.yml")?.use { stream ->
                YamlConfiguration().apply { loadFromString(stream.readBytes().toString(Charsets.UTF_8)) }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Reports every setting whose value is of another kind than in the bundled config.yml: a
     * section or a list where a number, a switch or a text belongs, and the reverse. Bukkit reads
     * such a value as the setting's default (or as its text) without a word, so a typo or a lost
     * indentation would otherwise go unnoticed.
     */
    private fun checkValueKinds(config: ConfigurationSection) {
        val bundled = bundledConfig ?: return
        val values = config.getValues(true)
        for ((path, expected) in bundled.getValues(true)) {
            val found = values[path] ?: continue
            val want = ValueKind.of(expected) ?: continue
            val got = ValueKind.of(found) ?: continue
            if (!want.accepts(got)) {
                problem("'$path' should be ${want.text}, but is ${got.text}; it is not used. See the bundled config.yml")
            }
        }
    }

    /** The kinds of value a setting takes, as the bundled config.yml shows them. */
    private enum class ValueKind(val text: String) {
        SECTION("a section"), LIST("a list"), SWITCH("true or false"), NUMBER("a number"), TEXT("a text");

        /** Bukkit reads a number or a switch as text too, so text takes any single value. */
        fun accepts(found: ValueKind): Boolean =
            found == this || (this == TEXT && (found == NUMBER || found == SWITCH))

        companion object {
            fun of(value: Any?): ValueKind? = when (value) {
                null -> null
                is ConfigurationSection, is Map<*, *> -> SECTION
                is List<*> -> LIST
                is Boolean -> SWITCH
                is Number -> NUMBER
                else -> TEXT
            }
        }
    }

    private fun buildMainConfig(config: org.bukkit.configuration.file.FileConfiguration): MainConfig {
        val storageType = try {
            StorageType.valueOf(config.getString("storage.type", "YAML")!!.uppercase())
        } catch (e: Exception) {
            problem("storage.type: '${config.getString("storage.type")}' is not yaml, sqlite, mysql, mariadb or postgresql; using yaml")
            StorageType.YAML
        }

        return MainConfig(
            storage = StorageConfig(
                type = storageType,
                sqlite = SqliteConfig(
                    file = config.getString("storage.sqlite.file", "data/inventories.db")!!
                ),
                mysql = sqlServerConfig(config, "storage.mysql", SqlServerConfig()),
                postgresql = sqlServerConfig(config, "storage.postgresql", StorageConfig().postgresql),
                tablePrefix = tablePrefix(config.getString("storage.table-prefix", SqlSchema.DEFAULT_PREFIX)!!),
                itemFormat = itemFormat(config.getString("storage.item-format", ItemFormat.BUKKIT.id)!!),
                migrateItemFormat = config.getBoolean("storage.migrate-item-format", true)
            ),
            cache = CacheConfig(
                enabled = config.getBoolean("cache.enabled", true),
                maxSize = config.getInt("cache.max-size", 1000),
                ttlMinutes = config.getInt("cache.ttl-minutes", 30),
                writeBehindSeconds = config.getInt("cache.write-behind-seconds", 5)
            ),
            features = FeaturesConfig(
                separateGamemodeInventories = config.getBoolean("features.separate-gamemode-inventories", true),
                saveOnWorldChange = config.getBoolean("features.save-on-world-change", true),
                saveOnGamemodeChange = config.getBoolean("features.save-on-gamemode-change", true),
                asyncSaving = config.getBoolean("features.async-saving", true),
                clearOnDeath = config.getBoolean("features.clear-on-death", false),
                adminNotifications = config.getBoolean("features.admin-notifications", true)
            ),
            player = loadPlayerConfig(config),
            backup = BackupConfig(
                autoBackup = config.getBoolean("backup.auto-backup", true),
                intervalHours = config.getInt("backup.interval-hours", 24),
                maxBackups = config.getInt("backup.max-backups", 7),
                compression = config.getBoolean("backup.compression", true),
                directory = config.getString("backup.directory", "backups")!!
            ),
            performance = PerformanceConfig(
                batchSize = config.getInt("performance.batch-size", 100),
                threadPoolSize = config.getInt("performance.thread-pool-size", 4),
                saveDelayTicks = config.getInt("performance.save-delay-ticks", 1)
            ),
            versioning = VersioningConfig(
                enabled = config.getBoolean("versioning.enabled", true),
                maxVersionsPerPlayer = config.getInt("versioning.max-versions-per-player", 10),
                minIntervalSeconds = config.getInt("versioning.min-interval-seconds", 300),
                retentionDays = config.getInt("versioning.retention-days", 7),
                triggerOn = TriggerConfig(
                    worldChange = config.getBoolean("versioning.trigger-on.world-change", true),
                    disconnect = config.getBoolean("versioning.trigger-on.disconnect", true),
                    manual = config.getBoolean("versioning.trigger-on.manual", true)
                )
            ),
            deathRecovery = DeathRecoveryConfig(
                enabled = config.getBoolean("death-recovery.enabled", true),
                maxDeathsPerPlayer = config.getInt("death-recovery.max-deaths-per-player", 5),
                retentionDays = config.getInt("death-recovery.retention-days", 3),
                storeLocation = config.getBoolean("death-recovery.store-location", true),
                storeDeathCause = config.getBoolean("death-recovery.store-death-cause", true),
                storeKiller = config.getBoolean("death-recovery.store-killer", true)
            ),
            locking = LockingConfig(
                enabled = config.getBoolean("locking.enabled", true),
                defaultMessage = config.getString("locking.default-message", "<red>Your inventory is currently locked.")!!,
                allowAdminBypass = config.getBoolean("locking.allow-admin-bypass", true)
            ),
            sharedSlots = loadSharedSlotsConfig(config),
            economy = EconomyConfig(
                enabled = config.getBoolean("economy.enabled", true),
                separateByGroup = config.getBoolean("economy.separate-by-group", true)
            ),
            sync = loadSyncConfig(config),
            startup = StartupConfig(
                showBanner = config.getBoolean("startup.show-banner", true),
                showStats = config.getBoolean("startup.show-stats", true)
            ),
            audit = loadAuditConfig(config),
            antiDupe = loadAntiDupeConfig(config),
            groupChecks = GroupChecksConfig(
                regions = config.getBoolean("group-checks.regions", true),
                regionDebounceTicks = config.getInt("group-checks.region-debounce-ticks", 10).coerceIn(1, 200),
                conditionRecheckSeconds = config.getInt("group-checks.condition-recheck-seconds", 0).coerceAtLeast(0)
            ),
            webhooks = loadWebhookConfig(config),
            selfService = SelfServiceConfig(
                viewEnabled = config.getBoolean("self-service.view.enabled", false),
                deathRestoreEnabled = config.getBoolean("self-service.death-restore.enabled", false),
                deathRestoreCooldownSeconds = config.getLong("self-service.death-restore.cooldown-seconds", 600).coerceAtLeast(0),
                deathRestoreMaxAgeSeconds = config.getLong("self-service.death-restore.max-age-seconds", 600).coerceAtLeast(1),
                deathRestoreCost = config.getDouble("self-service.death-restore.cost", 0.0).coerceAtLeast(0.0)
            ),
            service = ServiceConfig.read(config),
            language = MessagesConfig.normalize(config.getString("language", MessagesConfig.ENGLISH)!!),
            perPlayerLanguage = config.getBoolean("per-player-language", false),
            configVersion = config.getInt("config-version", 1),
            metrics = config.getBoolean("metrics", true),
            debug = config.getBoolean("debug", false)
        )
    }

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
                            "to start from. xInventories will not start: without its groups every world would " +
                            "share one inventory. Fix groups.yml and restart the server."
                    )
                    return false
                }
                Logging.severe(
                    "groups.yml cannot be read (${read.error}). Starting from the last groups that loaded " +
                        "(${lastGoodFile(read.file).name}); fix groups.yml, then run /xinv reload. Group changes " +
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

    /**
     * Loads player configuration (global defaults) from the main config.
     */
    private fun loadPlayerConfig(config: org.bukkit.configuration.file.FileConfiguration): PlayerConfig {
        return PlayerConfig(
            saveHealth = config.getBoolean("player.save-health", true),
            saveHunger = config.getBoolean("player.save-hunger", true),
            saveSaturation = config.getBoolean("player.save-saturation", true),
            saveExhaustion = config.getBoolean("player.save-exhaustion", true),
            saveExperience = config.getBoolean("player.save-experience", true),
            savePotionEffects = config.getBoolean("player.save-potion-effects", true),
            saveEnderChest = config.getBoolean("player.save-ender-chest", true),
            saveInventory = config.getBoolean("player.save-inventory", true),
            saveGameMode = config.getBoolean("player.save-gamemode", false),
            saveFlying = config.getBoolean("player.save-flying", true),
            saveAllowFlight = config.getBoolean("player.save-allow-flight", true),
            saveFallDistance = config.getBoolean("player.save-fall-distance", true),
            saveFireTicks = config.getBoolean("player.save-fire-ticks", true),
            saveMaximumAir = config.getBoolean("player.save-maximum-air", true),
            saveRemainingAir = config.getBoolean("player.save-remaining-air", true),
            saveDisplayName = config.getBoolean("player.save-display-name", false),
            saveStatistics = config.getBoolean("player.save-statistics", false),
            saveAdvancements = config.getBoolean("player.save-advancements", false),
            saveRecipes = config.getBoolean("player.save-recipes", false)
        )
    }

    /**
     * Loads messages.yml, or at startup its last-good copy when it cannot be read; without one the
     * bundled messages are used.
     */
    private fun loadMessagesConfig(read: FileRead, found: MutableList<String>) {
        val yaml = when (read) {
            is FileRead.Missing -> YamlConfiguration()
            is FileRead.Ok -> read.yaml.also { saveLastGood(read) }
            is FileRead.Broken -> {
                val lastGood = readLastGood(read, found)
                if (lastGood != null) {
                    Logging.severe(
                        "messages.yml cannot be read (${read.error}). Using the last messages that loaded " +
                            "(${lastGoodFile(read.file).name}); fix messages.yml, then run /xinv reload."
                    )
                    lastGood.yaml
                } else {
                    Logging.severe(
                        "messages.yml cannot be read (${read.error}). Using the bundled messages; fix " +
                            "messages.yml, then run /xinv reload."
                    )
                    YamlConfiguration()
                }
            }
        }
        loadMessagesConfig(yaml, found)
    }

    private fun loadMessagesConfig(yaml: YamlConfiguration, found: MutableList<String>) {
        val messages = readMessages(yaml)

        // Merge with defaults (defaults take precedence for missing keys)
        val finalMessages = MessagesConfig.defaultMessages().toMutableMap()
        messages.forEach { (key, value) ->
            finalMessages[key] = value
        }

        val languages = loadLanguages(found)
        var defaultLanguage = mainConfig.language
        if (defaultLanguage != MessagesConfig.ENGLISH && defaultLanguage !in languages &&
            defaultLanguage.substringBefore('_') !in languages
        ) {
            Logging.warning("language: there is no messages_$defaultLanguage.yml; messages are in English (messages.yml)")
            defaultLanguage = MessagesConfig.ENGLISH
        }

        messagesConfig = MessagesConfig(
            prefix = yaml.getString("prefix", MessagesConfig().prefix)!!,
            messages = finalMessages,
            languages = languages,
            defaultLanguage = defaultLanguage,
            perPlayer = mainConfig.perPlayerLanguage
        )

        Logging.debug { "Loaded ${messages.size} custom messages and ${languages.size} translation(s): ${languages.keys.sorted()}" }
    }

    private fun readMessages(yaml: YamlConfiguration): Map<String, String> {
        val messages = mutableMapOf<String, String>()
        yaml.getConfigurationSection("messages")?.getKeys(true)?.forEach { key ->
            yaml.getString("messages.$key")?.let { messages[key] = it }
        }
        return messages
    }

    /**
     * The translations: every messages_<code>.yml in the plugin folder. The ones that ship with the
     * plugin are written there on first start (and when deleted), never over an edited copy.
     */
    private fun loadLanguages(found: MutableList<String>): Map<String, MessagesConfig.Language> {
        val folder = plugin.plugin.dataFolder
        for (code in BUNDLED_LANGUAGES) {
            if (!File(folder, "messages_$code.yml").exists()) {
                try {
                    plugin.plugin.saveResource("messages_$code.yml", false)
                } catch (e: IllegalArgumentException) {
                    Logging.debug { "No bundled messages_$code.yml: ${e.message}" }
                }
            }
        }
        val names = folder.listFiles { file -> file.isFile && MessagesConfig.codeOf(file.name) != null }
            ?.map { it.name } ?: return emptyMap()
        val choice = MessagesConfig.chooseLanguageFiles(names)
        for (ignored in choice.ignored) {
            val code = MessagesConfig.codeOf(ignored)!!
            Logging.warning(
                "$ignored is not read: ${choice.files[code]} already holds the '$code' messages. " +
                    "Keep one file per language (${MessagesConfig.fileName(code)})."
            )
        }
        val languages = linkedMapOf<String, MessagesConfig.Language>()
        for ((code, name) in choice.files) {
            val file = File(folder, name)
            when (val read = readStrict(file)) {
                is FileRead.Ok -> languages[code] = MessagesConfig.Language(read.yaml.getString("prefix"), readMessages(read.yaml))
                is FileRead.Broken -> {
                    // Keep the translation in force, if any; never an empty one in its place.
                    val previous = messagesConfig.languages[code]
                    val problem = "${file.name} cannot be read: ${read.error}"
                    found += problem
                    Logging.severe(
                        problem + if (previous != null) "; keeping the copy in force" else "; that language falls back to English"
                    )
                    if (previous != null) languages[code] = previous
                }
                is FileRead.Missing -> {}
            }
        }
        return languages
    }

    /**
     * Loads sync configuration from the main config.
     */
    private fun loadSyncConfig(config: org.bukkit.configuration.file.FileConfiguration): NetworkSyncConfig {
        val syncMode = try {
            SyncMode.valueOf(config.getString("sync.mode", "REDIS")!!.uppercase())
        } catch (e: Exception) {
            problem("sync.mode: '${config.getString("sync.mode")}' is not a sync mode; using REDIS")
            SyncMode.REDIS
        }

        val conflictStrategy = try {
            ConflictStrategy.valueOf(config.getString("sync.conflicts.strategy", "LAST_WRITE_WINS")!!.uppercase())
        } catch (e: Exception) {
            problem("sync.conflicts.strategy: '${config.getString("sync.conflicts.strategy")}' is not a conflict strategy; using LAST_WRITE_WINS")
            ConflictStrategy.LAST_WRITE_WINS
        }

        return NetworkSyncConfig(
            enabled = config.getBoolean("sync.enabled", false),
            mode = syncMode,
            serverId = config.getString("sync.server-id", "server-1")!!,
            redis = RedisSyncConfig(
                host = config.getString("sync.redis.host", "localhost")!!,
                port = config.getInt("sync.redis.port", 6379),
                password = config.getString("sync.redis.password", "")!!,
                channel = config.getString("sync.redis.channel", "xinventories:sync")!!,
                timeout = config.getInt("sync.redis.timeout", 5000)
            ),
            conflicts = ConflictSyncConfig(
                strategy = conflictStrategy,
                mergeRules = MergeRulesSyncConfig(
                    inventory = mergeRule(config, "sync.conflicts.merge-rules.inventory", "NEWER"),
                    experience = mergeRule(config, "sync.conflicts.merge-rules.experience", "HIGHER"),
                    health = mergeRule(config, "sync.conflicts.merge-rules.health", "CURRENT_SERVER"),
                    potionEffects = mergeRule(config, "sync.conflicts.merge-rules.potion-effects", "UNION")
                )
            ),
            transferLock = TransferLockSyncConfig(
                enabled = config.getBoolean("sync.transfer-lock.enabled", true),
                timeoutSeconds = config.getInt("sync.transfer-lock.timeout-seconds", 10)
            ),
            heartbeat = HeartbeatSyncConfig(
                intervalSeconds = config.getInt("sync.heartbeat.interval-seconds", 30),
                timeoutSeconds = config.getInt("sync.heartbeat.timeout-seconds", 90)
            ),
            proxyCompanion = config.getBoolean("sync.proxy-companion", false)
        )
    }

    private fun parseMergeRule(value: String?): MergeRule {
        return try {
            MergeRule.valueOf(value?.uppercase() ?: "NEWER")
        } catch (e: Exception) {
            MergeRule.NEWER
        }
    }

    /** The merge rule at [path]; an unknown one is reported and read as NEWER. */
    private fun mergeRule(config: ConfigurationSection, path: String, default: String): MergeRule {
        val value = config.getString(path, default)
        val rule = MergeRule.entries.find { it.name.equals(value, ignoreCase = true) }
        if (rule == null) problem("$path: '$value' is not a merge rule (${MergeRule.entries.joinToString()}); using NEWER")
        return rule ?: MergeRule.NEWER
    }

    /**
     * Loads audit configuration from the main config.
     */
    private fun loadAuditConfig(config: org.bukkit.configuration.file.FileConfiguration): AuditConfig {
        return AuditConfig(
            enabled = config.getBoolean("audit.enabled", true),
            retentionDays = config.getInt("audit.retention-days", 30),
            logViews = config.getBoolean("audit.log-views", false),
            logSaves = config.getBoolean("audit.log-saves", false)
        )
    }

    /**
     * Loads the webhooks section. A bad URL, action or colour is reported and replaced, never
     * fatal: webhooks are an extra, and the rest of the config must still load.
     */
    private fun loadWebhookConfig(config: org.bukkit.configuration.file.FileConfiguration): WebhookConfig {
        val defaults = WebhookConfig()
        val enabled = config.getBoolean("webhooks.enabled", false)
        var url = config.getString("webhooks.url", "")!!.trim()
        if (url.isNotEmpty() && !WebhookConfig.isValidUrl(url)) {
            problem("webhooks.url is not an http(s) URL; webhooks are off until it is fixed")
            url = ""
        }
        if (enabled && url.isEmpty()) problem("webhooks.enabled is true but webhooks.url is empty; webhooks are off")

        fun template(path: String, def: WebhookConfig.Template): WebhookConfig.Template {
            val colorText = config.getString("$path.color")
            val color = colorText?.let {
                WebhookConfig.parseColor(it) ?: def.color.also { _ ->
                    problem("$path.color: '$it' is not a colour such as \"#E67E22\"; using the default")
                }
            } ?: def.color
            return WebhookConfig.Template(
                config.getString("$path.title", def.title)!!,
                config.getString("$path.description", def.description)!!,
                color
            )
        }

        val actions = config.getStringList("webhooks.audit.actions").mapNotNull { name ->
            sh.pcx.ashlar.inventories.internal.model.AuditAction.fromName(name.trim())
                ?: null.also { problem("webhooks.audit.actions: unknown audit action '$name' ignored") }
        }.toSet()
        val severityText = config.getString("webhooks.dupe.min-severity", defaults.dupe.minSeverity.name)!!
        val severity = sh.pcx.ashlar.inventories.internal.service.DupeSeverity.entries
            .find { it.name.equals(severityText.trim(), ignoreCase = true) }
            ?: defaults.dupe.minSeverity.also {
                problem("webhooks.dupe.min-severity: '$severityText' is not LOW, MEDIUM or HIGH; using MEDIUM")
            }

        return WebhookConfig(
            enabled = enabled,
            url = url,
            username = config.getString("webhooks.username", defaults.username)!!.trim(),
            avatarUrl = config.getString("webhooks.avatar-url", "")!!.trim(),
            serverName = config.getString("webhooks.server-name", "")!!.trim(),
            maxPerMinute = config.getInt("webhooks.max-per-minute", defaults.maxPerMinute).coerceIn(1, 120),
            audit = WebhookConfig.AuditWebhook(
                enabled = config.getBoolean("webhooks.audit.enabled", true),
                actions = actions,
                template = template("webhooks.audit", defaults.audit.template)
            ),
            dupe = WebhookConfig.DupeWebhook(
                enabled = config.getBoolean("webhooks.dupe.enabled", true),
                minSeverity = severity,
                template = template("webhooks.dupe", defaults.dupe.template)
            )
        )
    }

    /**
     * Loads anti-dupe configuration from the main config.
     */
    private fun loadAntiDupeConfig(config: org.bukkit.configuration.file.FileConfiguration): AntiDupeConfig {
        val sensitivityStr = config.getString("anti-dupe.sensitivity", "MEDIUM") ?: "MEDIUM"
        val sensitivity = try {
            DupeSensitivity.valueOf(sensitivityStr.uppercase())
        } catch (e: Exception) {
            problem("anti-dupe.sensitivity: '$sensitivityStr' is not LOW, MEDIUM or HIGH; using MEDIUM")
            DupeSensitivity.MEDIUM
        }

        return AntiDupeConfig(
            enabled = config.getBoolean("anti-dupe.enabled", true),
            sensitivity = sensitivity,
            minSwitchIntervalMs = config.getLong("anti-dupe.min-switch-interval-ms", sensitivity.minSwitchIntervalMs),
            freezeOnDetection = config.getBoolean("anti-dupe.freeze-on-detection", false),
            notifyAdmins = config.getBoolean("anti-dupe.notify-admins", true),
            logDetections = config.getBoolean("anti-dupe.log-detections", true)
        )
    }

    /**
     * Saves the main configuration to config.yml.
     * Note: This only saves certain runtime-modifiable settings.
     */
    fun saveMainConfig(updatedConfig: MainConfig) {
        try {
            val config = plugin.plugin.config

            // Update shared slots configuration
            config.set("shared-slots.enabled", updatedConfig.sharedSlots.enabled)
            val slotsList = updatedConfig.sharedSlots.slots.map { entry ->
                val map = mutableMapOf<String, Any?>()
                entry.slot?.let { map["slot"] = it }
                entry.slots?.let { map["slots"] = it }
                map["mode"] = entry.mode
                entry.item?.let { item ->
                    val itemMap = mutableMapOf<String, Any?>(
                        "type" to item.type,
                        "amount" to item.amount
                    )
                    item.displayName?.let { itemMap["display-name"] = it }
                    item.lore?.let { itemMap["lore"] = it }
                    map["item"] = itemMap
                }
                map
            }
            config.set("shared-slots.slots", slotsList)

            // Save the config file
            saveBukkitConfig()

            // Update the internal config reference
            mainConfig = updatedConfig

            Logging.debug { "Saved main configuration" }
        } catch (e: Exception) {
            Logging.error("Failed to save main configuration", e)
        }
    }

    /**
     * Loads shared slots configuration from the main config.
     */
    @Suppress("UNCHECKED_CAST")
    private fun loadSharedSlotsConfig(config: org.bukkit.configuration.file.FileConfiguration): SharedSlotsConfigSection {
        val enabled = config.getBoolean("shared-slots.enabled", true)
        val slotConfigs = mutableListOf<SharedSlotConfigEntry>()

        val slotsList = config.getList("shared-slots.slots") as? List<Map<String, Any?>>
        slotsList?.forEach { slotMap ->
            try {
                val slot = (slotMap["slot"] as? Number)?.toInt()
                val slots = (slotMap["slots"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }
                val mode = slotMap["mode"] as? String ?: "PRESERVE"

                val itemConfig = (slotMap["item"] as? Map<String, Any?>)?.let { itemMap ->
                    ItemConfigEntry(
                        type = itemMap["type"] as? String ?: return@let null,
                        amount = (itemMap["amount"] as? Number)?.toInt() ?: 1,
                        displayName = itemMap["display-name"] as? String,
                        lore = (itemMap["lore"] as? List<*>)?.mapNotNull { it as? String }
                    )
                }

                slotConfigs.add(SharedSlotConfigEntry(
                    slot = slot,
                    slots = slots,
                    mode = mode,
                    item = itemConfig
                ))
            } catch (e: Exception) {
                problem("shared-slots.slots: an entry could not be read (${e.message}); it is left out")
            }
        }

        return SharedSlotsConfigSection(
            enabled = enabled,
            slots = slotConfigs
        )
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
