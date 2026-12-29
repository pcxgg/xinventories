package sh.pcx.ashlar.inventories.unit.util

import org.bukkit.Material
import org.bukkit.enchantments.Enchantment
import org.bukkit.inventory.ItemStack
import org.bukkit.util.io.BukkitObjectOutputStream
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.mockbukkit.mockbukkit.MockBukkit
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder
import sh.pcx.ashlar.inventories.internal.import.MpdbImportSource
import sh.pcx.ashlar.inventories.internal.import.PwiImportSource
import sh.pcx.ashlar.inventories.internal.util.InventorySerializer
import sh.pcx.ashlar.inventories.internal.util.Logging
import sh.pcx.ashlar.inventories.internal.util.SafeObjectInput
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InvalidClassException
import java.io.ObjectInputStream
import java.io.Serializable
import java.util.Base64
import java.util.logging.Logger

/** Java deserialization of Bukkit item streams accepts items and nothing else. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DisplayName("Restricted Bukkit object streams")
class SafeObjectInputTest {

    /** Stands in for a gadget class: anything outside the allowlist that runs code when read. */
    class Gadget : Serializable {
        private fun readObject(input: ObjectInputStream) {
            input.defaultReadObject()
            triggered = true
        }

        companion object {
            @Volatile
            var triggered = false
            private const val serialVersionUID = 1L
        }
    }

    @BeforeAll
    fun setUp() {
        MockBukkit.mock()
        Logging.init(Logger.getLogger("SafeObjectInputTest"), false)
    }

    @AfterAll
    fun tearDown() = MockBukkit.unmock()

    private fun stream(write: (BukkitObjectOutputStream) -> Unit): ByteArray =
        ByteArrayOutputStream().also { out -> BukkitObjectOutputStream(out).use(write) }.toByteArray()

    private fun item(): ItemStack = ItemStack(Material.DIAMOND_SWORD).apply {
        val meta = itemMeta!!
        @Suppress("DEPRECATION")
        meta.setDisplayName("Blade")
        @Suppress("DEPRECATION")
        meta.lore = listOf("one", "two")
        meta.addEnchant(Enchantment.SHARPNESS, 3, true)
        itemMeta = meta
    }

    @Test
    @DisplayName("ordinary items with meta still load in every reader")
    fun itemsStillLoad() {
        val map = InventorySerializer.deserializeInventoryMap(
            InventorySerializer.serializeInventoryMap(mapOf(0 to item(), 5 to ItemStack(Material.STONE, 64))),
            strict = true
        )
        assertEquals(item(), map[0])
        assertEquals(64, map[5]?.amount)
        assertEquals(item(), InventorySerializer.deserializeItemStack(InventorySerializer.serializeItemStack(item()), strict = true))
        assertEquals(item(), InventorySerializer.deserializeItemStacks(InventorySerializer.serializeItemStacks(arrayOf(item(), null)))[0])

        val mpdb = Base64.getEncoder().encodeToString(stream { it.writeInt(2); it.writeObject(item()); it.writeObject(null) })
        val decoded = MpdbImportSource.decodeBukkitStream(mpdb)
        assertEquals(item(), decoded[0])
    }

    @Test
    @DisplayName("a class outside the allowlist is rejected before it runs, in the item format reader")
    fun gadgetRejectedInItemFormat() {
        Gadget.triggered = false
        val data = Base64Coder.encodeLines(stream { it.writeInt(2); it.writeInt(0); it.writeObject(Gadget()); it.writeInt(1); it.writeObject(ItemStack(Material.STONE)) })
        val unreadable = mutableListOf<Exception>()

        val map = InventorySerializer.deserializeInventoryMap(data, strict = true) { unreadable += it }

        assertFalse(Gadget.triggered, "the gadget's readObject never ran")
        // The stream cannot resynchronise after a rejected object, so the entry after it goes too.
        assertTrue(unreadable.isNotEmpty(), "the gadget counts as an unreadable item")
        assertTrue(unreadable[0] is InvalidClassException, "rejected by the filter: ${unreadable[0]}")
        assertFalse(map.containsKey(0))

        val single = Base64Coder.encodeLines(stream { it.writeObject(Gadget()) })
        assertThrows(IllegalStateException::class.java) { InventorySerializer.deserializeItemStack(single, strict = true) }
        assertFalse(Gadget.triggered)
    }

    @Test
    @DisplayName("a class outside the allowlist is rejected in the MPDB import")
    fun gadgetRejectedInMpdb() {
        Gadget.triggered = false
        val mpdb = Base64.getEncoder().encodeToString(stream { it.writeInt(1); it.writeObject(Gadget()) })

        assertThrows(InvalidClassException::class.java) { MpdbImportSource.decodeBukkitStream(mpdb) }
        assertFalse(Gadget.triggered)
    }

    @Test
    @DisplayName("PerWorldInventory's legacy Base64 items load, and a class outside the allowlist is rejected")
    fun pwiLegacyItems() {
        val good = Base64.getEncoder().encodeToString(stream { it.writeObject(item()) })
        assertEquals(item(), PwiImportSource.decodeLegacyItem(good))
        assertEquals(null, PwiImportSource.decodeLegacyItem("AIR"))

        Gadget.triggered = false
        val evil = Base64.getEncoder().encodeToString(stream { it.writeObject(Gadget()) })
        assertThrows(InvalidClassException::class.java) { PwiImportSource.decodeLegacyItem(evil) }
        assertFalse(Gadget.triggered, "the gadget's readObject never ran")
    }

    @Test
    @DisplayName("oversized arrays and deep nesting are rejected")
    fun limits() {
        val bigArray = stream { it.writeObject(IntArray(SafeObjectInput.MAX_ARRAY_LENGTH.toInt() + 1)) }
        assertThrows(InvalidClassException::class.java) {
            SafeObjectInput.bukkitInput(ByteArrayInputStream(bigArray)).use { it.readObject() }
        }

        var nested: Any = "leaf"
        repeat(SafeObjectInput.MAX_DEPTH.toInt() + 5) { nested = arrayListOf(nested) }
        val deep = stream { it.writeObject(nested) }
        assertThrows(InvalidClassException::class.java) {
            SafeObjectInput.bukkitInput(ByteArrayInputStream(deep)).use { it.readObject() }
        }

        val fine = stream { it.writeObject(arrayListOf(mapOf("a" to 1), "b", 2.0)) }
        assertNotNull(SafeObjectInput.bukkitInput(ByteArrayInputStream(fine)).use { it.readObject() })
    }

    @Test
    @DisplayName("the allowlist")
    fun allowlist() {
        listOf(
            "org.bukkit.util.io.Wrapper", "java.lang.String", "java.lang.Integer", "java.util.LinkedHashMap",
            "java.util.Collections\$UnmodifiableMap", "com.google.common.collect.ImmutableMap\$SerializedForm"
        ).forEach { assertTrue(SafeObjectInput.isAllowed(it), it) }
        assertTrue(SafeObjectInput.extraAllowedPrefixes == setOf("org.mockbukkit."), "tests only add MockBukkit")
        listOf(
            "java.io.File", "java.net.URL", "java.lang.Runtime", "java.lang.reflect.Proxy",
            "org.apache.commons.collections.functors.InvokerTransformer",
            "com.google.common.collect.ImmutableMap.evil.Thing", "com.google.common.collect.Multimaps"
        ).forEach { assertFalse(SafeObjectInput.isAllowed(it), it) }
    }
}
