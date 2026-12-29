package sh.pcx.ashlar.inventories.testsupport

import io.mockk.every
import io.mockk.mockk
import sh.pcx.ashlar.inventories.internal.config.ConfigManager
import sh.pcx.ashlar.inventories.internal.config.settings.SettingsGen
import sh.pcx.mortar.bukkit.config.BukkitRegistries
import sh.pcx.mortar.bukkit.config.BukkitYaml
import sh.pcx.mortar.core.config.ConfigFile
import java.io.File
import java.nio.file.Files

/** config.yml as a new install gets it. */
fun freshConfig(): String {
    val folder = Files.createTempDirectory("ashinv-config")
    try {
        val file = ConfigFile.builder(SettingsGen.SPEC, folder, BukkitYaml.INSTANCE).registries(BukkitRegistries.INSTANCE).build()
        file.load()
        return Files.readString(file.path())
    } finally {
        folder.toFile().deleteRecursively()
    }
}

/** A file of a released xInventories, or of its last state (`main`), in src/test/resources/released. 1.2.x shipped 1.1.0's. */
fun released(version: String, file: String): String =
    ConfigManager::class.java.classLoader.getResource("released/$version/$file")!!.readText()

/** A mocked plugin whose data folder is [folder]; the only resource it saves is an empty file. */
fun pluginIn(folder: File): MockedPlugin {
    val plugin = mockk<MockedPlugin>(relaxed = true)
    every { plugin.plugin } returns plugin
    every { plugin.dataFolder } returns folder
    every { plugin.saveResource(any(), any()) } answers {
        val target = File(folder, firstArg<String>())
        if (!target.exists()) target.createNewFile()
    }
    return plugin
}
