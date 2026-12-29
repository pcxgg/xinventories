package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.GameMode
import org.bukkit.configuration.ConfigurationSection
import sh.pcx.ashlar.inventories.internal.model.DeathRecord
import sh.pcx.ashlar.inventories.internal.model.InventoryVersion
import sh.pcx.ashlar.inventories.internal.model.VersionTrigger
import java.time.Instant
import java.util.UUID

/**
 * Inventory versions and death records as YAML: the layout YAML storage writes them in, also used
 * for the ones waiting for storage (`pending-history.yml`).
 */
object HistorySerializer {

    fun versionToYaml(version: InventoryVersion, section: ConfigurationSection) {
        section.set("id", version.id)
        section.set("playerUuid", version.playerUuid.toString())
        section.set("group", version.group)
        section.set("gameMode", version.gameMode?.name)
        section.set("timestamp", version.timestamp.toEpochMilli())
        section.set("trigger", version.trigger.name)
        section.set("metadata", version.metadata)
        PlayerDataSerializer.toYaml(version.data, section.createSection("data"))
    }

    /** The version in [section], or null when it is incomplete. */
    fun versionFromYaml(section: ConfigurationSection): InventoryVersion? {
        val id = section.getString("id") ?: return null
        val playerUuid = section.getString("playerUuid")?.let { UUID.fromString(it) } ?: return null
        val group = section.getString("group") ?: return null
        val gameMode = section.getString("gameMode")?.let {
            try { GameMode.valueOf(it) } catch (e: IllegalArgumentException) { null }
        }
        val timestamp = Instant.ofEpochMilli(section.getLong("timestamp"))
        val trigger = section.getString("trigger")?.let {
            try { VersionTrigger.valueOf(it) } catch (e: IllegalArgumentException) { VersionTrigger.MANUAL }
        } ?: VersionTrigger.MANUAL

        val metadata = section.getConfigurationSection("metadata")?.getValues(false)
            ?.mapValues { it.value.toString() } ?: emptyMap()

        val data = section.getConfigurationSection("data")?.let {
            PlayerDataSerializer.fromYamlSection(it, playerUuid, group, gameMode ?: GameMode.SURVIVAL)
        } ?: return null

        return InventoryVersion.fromStorage(id, playerUuid, group, gameMode, timestamp, trigger, data, metadata)
    }

    fun deathToYaml(record: DeathRecord, section: ConfigurationSection) {
        section.set("id", record.id)
        section.set("playerUuid", record.playerUuid.toString())
        section.set("timestamp", record.timestamp.toEpochMilli())
        section.set("world", record.world)
        section.set("x", record.x)
        section.set("y", record.y)
        section.set("z", record.z)
        section.set("deathCause", record.deathCause)
        section.set("killerName", record.killerName)
        section.set("killerUuid", record.killerUuid?.toString())
        section.set("group", record.group)
        section.set("gameMode", record.gameMode.name)
        PlayerDataSerializer.toYaml(record.inventoryData, section.createSection("inventoryData"))
    }

    /** The death record in [section], or null when it is incomplete. */
    fun deathFromYaml(section: ConfigurationSection): DeathRecord? {
        val id = section.getString("id") ?: return null
        val playerUuid = section.getString("playerUuid")?.let { UUID.fromString(it) } ?: return null
        val timestamp = Instant.ofEpochMilli(section.getLong("timestamp"))
        val world = section.getString("world") ?: "unknown"
        val x = section.getDouble("x")
        val y = section.getDouble("y")
        val z = section.getDouble("z")
        val deathCause = section.getString("deathCause")
        val killerName = section.getString("killerName")
        val killerUuid = section.getString("killerUuid")?.let { UUID.fromString(it) }
        val group = section.getString("group") ?: "default"
        val gameMode = section.getString("gameMode")?.let { GameMode.valueOf(it) } ?: GameMode.SURVIVAL

        val inventoryData = section.getConfigurationSection("inventoryData")?.let {
            PlayerDataSerializer.fromYamlSection(it, playerUuid, group, gameMode)
        } ?: return null

        return DeathRecord.fromStorage(
            id, playerUuid, timestamp, world, x, y, z,
            deathCause, killerName, killerUuid, group, gameMode, inventoryData
        )
    }
}
