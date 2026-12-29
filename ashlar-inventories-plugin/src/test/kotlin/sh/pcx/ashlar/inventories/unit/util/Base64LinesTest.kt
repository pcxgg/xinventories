package sh.pcx.ashlar.inventories.unit.util

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder
import sh.pcx.ashlar.inventories.internal.util.Base64Lines
import kotlin.random.Random

/** The text of stored inventories, letter by letter what 1.x wrote with SnakeYAML's coder. */
@DisplayName("Base64 in lines")
class Base64LinesTest {

    @Test
    fun `it writes and reads what the coder of 1_x does`() {
        val separator = System.lineSeparator()
        for (size in listOf(0, 1, 2, 3, 56, 57, 58, 114, 5000)) {
            val bytes = Random(size).nextBytes(size)
            val old = Base64Coder.encodeLines(bytes)
            assertEquals(old.replace(separator, "\n"), Base64Lines.encode(bytes), "$size bytes")
            assertArrayEquals(bytes, Base64Lines.decode(old), "$size bytes")
            assertArrayEquals(bytes, Base64Coder.decodeLines(Base64Lines.encode(bytes)), "$size bytes")
        }
    }

    @Test
    fun `line breaks of any system are skipped, other text is refused`() {
        assertArrayEquals(byteArrayOf(1, 2, 3), Base64Lines.decode("AQ\r\nID\t \n"))
        assertThrows<IllegalArgumentException> { Base64Lines.decode("not base64!") }
    }
}
