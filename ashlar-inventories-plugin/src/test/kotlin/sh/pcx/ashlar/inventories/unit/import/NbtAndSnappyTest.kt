package sh.pcx.ashlar.inventories.unit.import

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.xerial.snappy.Snappy
import sh.pcx.ashlar.inventories.internal.import.Nbt
import sh.pcx.ashlar.inventories.internal.import.NbtList
import sh.pcx.ashlar.inventories.internal.import.SnappyDecoder
import kotlin.random.Random

@DisplayName("Importer formats: SNBT and Snappy")
class NbtAndSnappyTest {

    @Test
    @DisplayName("SNBT: an item compound with every tag type")
    fun parsesItemCompound() {
        val text = """{id:"minecraft:diamond_sword", count: 1b, Slot: 3s, big: 4L, f: 1.5f, d: 2.25d, plain: 0.5,
            |n: 7, flag: true, name: 'it\'s', bare: stone_1.x, list: [1, 2, 3], empty: [],
            |bytes: [B; 1b, 2b], ints: [I; 1, -2], longs: [L; 5L], "quoted key": {tag: {}}}""".trimMargin()

        @Suppress("UNCHECKED_CAST")
        val nbt = Nbt.parseSnbt(text) as Map<String, Any>

        assertEquals("minecraft:diamond_sword", nbt["id"])
        assertEquals(1.toByte(), nbt["count"])
        assertEquals(3.toShort(), nbt["Slot"])
        assertEquals(4L, nbt["big"])
        assertEquals(1.5f, nbt["f"])
        assertEquals(2.25, nbt["d"])
        assertEquals(0.5, nbt["plain"])
        assertEquals(7, nbt["n"])
        assertEquals(1.toByte(), nbt["flag"])
        assertEquals("it's", nbt["name"])
        assertEquals("stone_1.x", nbt["bare"])
        assertEquals(listOf(1, 2, 3), (nbt["list"] as NbtList).items)
        assertEquals(0, (nbt["empty"] as NbtList).elementType)
        assertArrayEquals(byteArrayOf(1, 2), nbt["bytes"] as ByteArray)
        assertArrayEquals(intArrayOf(1, -2), nbt["ints"] as IntArray)
        assertArrayEquals(longArrayOf(5), nbt["longs"] as LongArray)
        assertEquals(mapOf("tag" to emptyMap<String, Any>()), nbt["quoted key"])
    }

    @Test
    @DisplayName("SNBT parsed and written as binary NBT reads back the same")
    fun binaryRoundTrip() {
        @Suppress("UNCHECKED_CAST")
        val nbt = Nbt.parseSnbt("""{id:"minecraft:stone",count:64,components:{"minecraft:custom_name":'"x"'}}""")
            as Map<String, Any>
        val back = Nbt.readGzipped(Nbt.writeGzipped(nbt).inputStream())
        assertEquals(nbt, back)
    }

    @Test
    @DisplayName("SNBT: malformed text is rejected")
    fun rejectsMalformed() {
        assertThrows(IllegalArgumentException::class.java) { Nbt.parseSnbt("{a:1") }
        assertThrows(IllegalArgumentException::class.java) { Nbt.parseSnbt("{a:1} x") }
        assertThrows(IllegalArgumentException::class.java) { Nbt.parseSnbt("[1, \"a\"]") }
    }

    @Test
    @DisplayName("Snappy: what snappy-java compresses decodes to the same bytes")
    fun snappyMatchesReference() {
        val random = Random(7)
        val samples = listOf(
            ByteArray(0),
            "hello".toByteArray(),
            """{"data":{"husksync:inventory":"{items:{size:41,items:[]}}"}}""".repeat(200).toByteArray(),
            ByteArray(100_000) { (it % 251).toByte() },
            ByteArray(70_000) { random.nextInt().toByte() }
        )
        samples.forEach { sample ->
            assertArrayEquals(sample, SnappyDecoder.decompress(Snappy.compress(sample)))
        }
    }

    @Test
    @DisplayName("Snappy: truncated or garbage input is an error, not a wrong result")
    fun snappyRejectsGarbage() {
        val compressed = Snappy.compress("abcabcabcabcabcabcabc".repeat(10).toByteArray())
        assertThrows(IllegalArgumentException::class.java) {
            SnappyDecoder.decompress(compressed.copyOf(compressed.size - 2))
        }
        assertTrue(runCatching { SnappyDecoder.decompress("{\"id\":1}".toByteArray()) }.isFailure)
    }
}
