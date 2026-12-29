package sh.pcx.ashlar.inventories.unit.platform

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextColor
import org.bukkit.command.CommandSender
import org.bukkit.entity.Player
import org.bukkit.inventory.meta.ItemMeta
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import sh.pcx.ashlar.inventories.internal.platform.PlatformBridge
import sh.pcx.ashlar.inventories.internal.platform.PlatformKind
import sh.pcx.ashlar.inventories.internal.platform.ServerPlatform
import sh.pcx.ashlar.inventories.internal.platform.SpigotBridge
import sh.pcx.ashlar.inventories.internal.platform.displayName as platformDisplayName
import sh.pcx.ashlar.inventories.internal.platform.paper.PaperBridge
import sh.pcx.ashlar.inventories.internal.platform.sendMessage as platformSendMessage
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.io.File
import java.util.logging.Logger

@DisplayName("ServerPlatform")
class ServerPlatformTest {

    @AfterEach
    fun tearDown() {
        ServerPlatform.override(null)
    }

    @Nested
    @DisplayName("detection")
    inner class Detection {

        @Test
        fun `senders that are not audiences mean Spigot, whatever else is there`() {
            assertEquals(PlatformKind.SPIGOT, ServerPlatform.kindOf(sendersAreAudiences = false, regionisedServer = false))
            assertEquals(PlatformKind.SPIGOT, ServerPlatform.kindOf(sendersAreAudiences = false, regionisedServer = true))
        }

        @Test
        fun `audience senders mean Paper, plus the regionised server Folia`() {
            assertEquals(PlatformKind.PAPER, ServerPlatform.kindOf(sendersAreAudiences = true, regionisedServer = false))
            assertEquals(PlatformKind.FOLIA, ServerPlatform.kindOf(sendersAreAudiences = true, regionisedServer = true))
        }

        @Test
        fun `the Paper API on the test classpath is detected as Paper`() {
            assertEquals(PlatformKind.PAPER, ServerPlatform.detectKind())
        }

        @Test
        fun `a server without Adventure is Spigot`() {
            val noAdventure = object : ClassLoader(javaClass.classLoader) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (name.startsWith("net.kyori.")) throw ClassNotFoundException(name)
                    return super.loadClass(name, resolve)
                }
            }
            assertEquals(PlatformKind.SPIGOT, ServerPlatform.detectKind(noAdventure))
        }

        @Test
        fun `Paper and Folia load the Paper bridge, Spigot the Spigot one`() {
            val paper = ServerPlatform.load(PlatformKind.PAPER)
            assertTrue(paper is PaperBridge)
            assertEquals(PlatformKind.PAPER, paper.kind)
            assertEquals(PlatformKind.FOLIA, ServerPlatform.load(PlatformKind.FOLIA).kind)
            assertSame(SpigotBridge, ServerPlatform.load(PlatformKind.SPIGOT))
        }

        @Test
        fun `without the Paper classes it falls back to the Spigot bridge`() {
            Logging.init(Logger.getLogger("ServerPlatformTest"))
            val noPaperClasses = object : ClassLoader(javaClass.classLoader) {
                override fun loadClass(name: String, resolve: Boolean): Class<*> {
                    if (name == ServerPlatform.PAPER_BRIDGE_CLASS) throw ClassNotFoundException(name)
                    return super.loadClass(name, resolve)
                }
            }
            assertSame(SpigotBridge, ServerPlatform.load(PlatformKind.PAPER, noPaperClasses))
        }
    }

    @Nested
    @DisplayName("Spigot bridge")
    inner class Spigot {

        @Test
        fun `messages go out as legacy text with hex colours`() {
            val sender = mockk<CommandSender>(relaxed = true)
            val text = slot<String>()
            every { sender.sendMessage(capture(text)) } returns Unit

            SpigotBridge.sendMessage(
                sender,
                Component.text("Hi ", NamedTextColor.RED).append(Component.text("there", TextColor.color(0x123456)))
            )

            assertEquals("§cHi §x§1§2§3§4§5§6there", text.captured)
        }

        @Test
        fun `item names and lore are written and read as legacy text`() {
            val meta = mockk<ItemMeta>(relaxed = true)
            SpigotBridge.displayName(meta, Component.text("Sword", NamedTextColor.GOLD))
            verify { meta.setDisplayName("§6Sword") }

            every { meta.hasDisplayName() } returns true
            every { meta.displayName } returns "§6Sword"
            assertEquals(Component.text("Sword", NamedTextColor.GOLD), SpigotBridge.displayName(meta))

            SpigotBridge.lore(meta, listOf(Component.text("a"), Component.text("b", NamedTextColor.GRAY)))
            verify { meta.lore = listOf("a", "§7b") }

            every { meta.hasLore() } returns false
            assertNull(SpigotBridge.lore(meta))
        }

        @Test
        fun `an empty name stays a name on Spigot instead of showing the item's own name`() {
            // Found by the menu crawler: on Spigot 26.3 every filler pane of the menus showed
            // "Gray Stained Glass Pane" where Paper shows an empty name, because Spigot takes ""
            // as "no name".
            val meta = mockk<ItemMeta>(relaxed = true)
            SpigotBridge.displayName(meta, Component.empty())
            verify { meta.setDisplayName("§r") }

            every { meta.hasDisplayName() } returns true
            every { meta.displayName } returns "§r"
            assertEquals(Component.empty(), SpigotBridge.displayName(meta))
        }

        @Test
        fun `removing a name sets it to null`() {
            val meta = mockk<ItemMeta>(relaxed = true)
            SpigotBridge.displayName(meta, null)
            verify { meta.setDisplayName(null) }
        }

        @Test
        fun `teleports are synchronous on Spigot and asynchronous on Paper`() {
            val player = mockk<Player>(relaxed = true)
            val target = mockk<org.bukkit.Location>()
            every { player.teleport(target) } returns true
            assertTrue(SpigotBridge.teleport(player, target).getNow(false))

            val future = java.util.concurrent.CompletableFuture<Boolean>()
            every { player.teleportAsync(target) } returns future
            assertSame(future, PaperBridge(PlatformKind.FOLIA).teleport(player, target))
        }

        @Test
        fun `the byte item format is reported unsupported`() {
            assertFalse(SpigotBridge.supportsItemBytes)
            assertThrows<UnsupportedOperationException> { SpigotBridge.itemFromBytes(ByteArray(0)) }
            assertTrue(SpigotBridge.limitations().isNotEmpty())
        }
    }

    @Nested
    @DisplayName("extension functions")
    inner class Extensions {

        @Test
        fun `shared-code calls go through the current bridge`() {
            // Imported under other names: in this Paper-compiled test the Paper members would win.
            val bridge = mockk<PlatformBridge>(relaxed = true)
            ServerPlatform.override(bridge)
            val sender = mockk<Player>(relaxed = true)
            val meta = mockk<ItemMeta>(relaxed = true)
            val message = Component.text("x")

            sender.platformSendMessage(message)
            sender.platformSendMessage(Component.text().content("y"))
            meta.platformDisplayName(message)

            verify { bridge.sendMessage(sender, message) }
            verify { bridge.sendMessage(sender, Component.text("y")) }
            verify { bridge.displayName(meta, message) }
        }
    }

    @Nested
    @DisplayName("build guard")
    inner class BuildGuard {

        @Test
        fun `shared classes do not refer to Paper-only packages`() {
            // The main source set compiles against spigot-api; this catches paper-api creeping back
            // onto its classpath. Only the paper source set may refer to io.papermc / destroystokyo.
            val root = File(ServerPlatform::class.java.protectionDomain.codeSource.location.toURI())
            assertTrue(root.isDirectory, "expected the main classes directory, got $root")
            val offenders = root.walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .filter { file ->
                    val text = String(file.readBytes(), Charsets.ISO_8859_1)
                    "io/papermc/" in text || "com/destroystokyo/" in text
                }
                .map { it.relativeTo(root).path }
                .toList()
            assertEquals(emptyList<String>(), offenders)
        }
    }
}
