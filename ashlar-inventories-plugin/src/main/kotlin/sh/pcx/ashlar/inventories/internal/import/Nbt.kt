package sh.pcx.ashlar.inventories.internal.import

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** An NBT list, keeping its element type so it can be written back unchanged. */
internal class NbtList(val elementType: Int, val items: List<Any>)

/**
 * Minecraft's NBT, as the importers need it: binary (player files), text (SNBT, as HuskSync stores
 * items) and back to binary for Paper's `ItemStack.deserializeBytes`, which upgrades item data
 * from its `DataVersion`. Values are Kotlin types: Byte, Short, Int, Long, Float, Double,
 * ByteArray, String, [NbtList], Map<String, Any> (compound), IntArray, LongArray.
 */
internal object Nbt {

    const val TAG_END = 0
    const val TAG_COMPOUND = 10

    /** Reads a gzipped binary compound (a player .dat file). */
    fun readGzipped(input: InputStream): Map<String, Any> =
        DataInputStream(GZIPInputStream(input).buffered()).use { data ->
            val type = data.readByte().toInt()
            require(type == TAG_COMPOUND) { "Not an NBT compound (tag type $type)" }
            data.readUTF() // root name
            @Suppress("UNCHECKED_CAST")
            readTag(data, TAG_COMPOUND) as Map<String, Any>
        }

    private fun readTag(input: DataInputStream, type: Int): Any = when (type) {
        1 -> input.readByte()
        2 -> input.readShort()
        3 -> input.readInt()
        4 -> input.readLong()
        5 -> input.readFloat()
        6 -> input.readDouble()
        7 -> ByteArray(input.readInt()).also { input.readFully(it) }
        8 -> input.readUTF()
        9 -> {
            val elementType = input.readByte().toInt()
            val size = input.readInt()
            NbtList(elementType, List(size) { readTag(input, elementType) })
        }
        TAG_COMPOUND -> {
            val map = linkedMapOf<String, Any>()
            while (true) {
                val tagType = input.readByte().toInt()
                if (tagType == TAG_END) break
                val key = input.readUTF()
                map[key] = readTag(input, tagType)
            }
            map
        }
        11 -> IntArray(input.readInt()) { input.readInt() }
        12 -> LongArray(input.readInt()) { input.readLong() }
        else -> throw IllegalArgumentException("Unknown NBT tag type $type")
    }

    /** Gzipped binary NBT of [root], the format Paper's ItemStack.deserializeBytes reads. */
    fun writeGzipped(root: Map<String, Any>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(GZIPOutputStream(bytes)).use { out ->
            out.writeByte(TAG_COMPOUND)
            out.writeUTF("")
            writePayload(out, root)
        }
        return bytes.toByteArray()
    }

    fun typeOf(value: Any): Int = when (value) {
        is Byte -> 1
        is Short -> 2
        is Int -> 3
        is Long -> 4
        is Float -> 5
        is Double -> 6
        is ByteArray -> 7
        is String -> 8
        is NbtList -> 9
        is Map<*, *> -> TAG_COMPOUND
        is IntArray -> 11
        is LongArray -> 12
        else -> throw IllegalArgumentException("Not an NBT value: ${value.javaClass}")
    }

    private fun writePayload(out: DataOutputStream, value: Any) {
        when (value) {
            is Byte -> out.writeByte(value.toInt())
            is Short -> out.writeShort(value.toInt())
            is Int -> out.writeInt(value)
            is Long -> out.writeLong(value)
            is Float -> out.writeFloat(value)
            is Double -> out.writeDouble(value)
            is ByteArray -> { out.writeInt(value.size); out.write(value) }
            is String -> out.writeUTF(value)
            is NbtList -> {
                out.writeByte(value.elementType)
                out.writeInt(value.items.size)
                value.items.forEach { writePayload(out, it) }
            }
            is Map<*, *> -> {
                value.forEach { (key, child) ->
                    if (child == null) return@forEach
                    out.writeByte(typeOf(child))
                    out.writeUTF(key.toString())
                    writePayload(out, child)
                }
                out.writeByte(TAG_END)
            }
            is IntArray -> { out.writeInt(value.size); value.forEach { out.writeInt(it) } }
            is LongArray -> { out.writeInt(value.size); value.forEach { out.writeLong(it) } }
            else -> throw IllegalArgumentException("Not an NBT value: ${value.javaClass}")
        }
    }

    /**
     * Parses SNBT, the text form Minecraft prints NBT in (`{id:"minecraft:stone",count:1}`):
     * compounds, lists, `[B;…]` / `[I;…]` / `[L;…]` arrays, quoted and bare strings, numbers with
     * the `b s l f d` suffixes (any case), bare integers as Int and bare decimals as Double, and
     * `true`/`false` as bytes.
     *
     * @throws IllegalArgumentException on malformed text
     */
    fun parseSnbt(text: String): Any = SnbtReader(text).readRoot()

    private class SnbtReader(private val s: String) {
        private var pos = 0

        fun readRoot(): Any {
            val value = readValue()
            skipWhitespace()
            require(pos == s.length) { error("Trailing text") }
            return value
        }

        private fun error(message: String) = "$message at $pos in SNBT"

        private fun skipWhitespace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(): Char {
            skipWhitespace()
            require(pos < s.length) { error("Unexpected end") }
            return s[pos]
        }

        private fun expect(c: Char) {
            require(peek() == c) { error("Expected '$c'") }
            pos++
        }

        fun readValue(): Any = when (peek()) {
            '{' -> readCompound()
            '[' -> readListOrArray()
            '"', '\'' -> readQuoted()
            else -> parseLiteral(readBare())
        }

        private fun readCompound(): Map<String, Any> {
            expect('{')
            val map = linkedMapOf<String, Any>()
            if (peek() == '}') { pos++; return map }
            while (true) {
                val key = if (peek() == '"' || peek() == '\'') readQuoted() else readBare()
                require(key.isNotEmpty()) { error("Expected a key") }
                expect(':')
                map[key] = readValue()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalArgumentException(error("Expected ',' or '}'"))
                }
            }
        }

        private fun readListOrArray(): Any {
            expect('[')
            skipWhitespace()
            if (pos + 1 < s.length && s[pos + 1] == ';' && s[pos] in "BILbil") {
                val kind = s[pos].uppercaseChar()
                pos += 2
                val values = mutableListOf<Number>()
                if (peek() != ']') {
                    while (true) {
                        values += parseLiteral(readBare()) as? Number
                            ?: throw IllegalArgumentException(error("Expected a number"))
                        if (peek() == ',') pos++ else break
                    }
                }
                expect(']')
                return when (kind) {
                    'B' -> ByteArray(values.size) { values[it].toByte() }
                    'I' -> IntArray(values.size) { values[it].toInt() }
                    else -> LongArray(values.size) { values[it].toLong() }
                }
            }
            val items = mutableListOf<Any>()
            if (peek() != ']') {
                while (true) {
                    items += readValue()
                    if (peek() == ',') pos++ else break
                }
            }
            expect(']')
            val type = items.firstOrNull()?.let { typeOf(it) } ?: TAG_END
            require(items.all { typeOf(it) == type }) { error("Mixed list") }
            return NbtList(type, items)
        }

        private fun readQuoted(): String {
            val quote = s[pos++]
            val out = StringBuilder()
            while (true) {
                require(pos < s.length) { error("Unterminated string") }
                val c = s[pos++]
                when {
                    c == quote -> return out.toString()
                    c == '\\' -> {
                        require(pos < s.length) { error("Unterminated escape") }
                        when (val e = s[pos++]) {
                            'n' -> out.append('\n')
                            't' -> out.append('\t')
                            'r' -> out.append('\r')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000c')
                            's' -> out.append(' ')
                            'u' -> {
                                out.append(s.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> out.append(e)
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readBare(): String {
            skipWhitespace()
            val start = pos
            while (pos < s.length && (s[pos].isLetterOrDigit() || s[pos] in "._+-")) pos++
            return s.substring(start, pos)
        }

        private fun parseLiteral(text: String): Any {
            require(text.isNotEmpty()) { error("Expected a value") }
            when (text.lowercase()) {
                "true" -> return 1.toByte()
                "false" -> return 0.toByte()
            }
            INTEGER.matchEntire(text)?.let { m ->
                val digits = m.groupValues[1]
                return when (m.groupValues[2].lowercase()) {
                    "b" -> digits.toByte()
                    "s" -> digits.toShort()
                    "l" -> digits.toLong()
                    "f" -> digits.toFloat()
                    "d" -> digits.toDouble()
                    else -> digits.toIntOrNull() ?: text
                }
            }
            DECIMAL.matchEntire(text)?.let { m ->
                val digits = m.groupValues[1]
                return when (m.groupValues[2].lowercase()) {
                    "f" -> digits.toFloat()
                    else -> digits.toDouble()
                }
            }
            return text
        }

        private companion object {
            val INTEGER = Regex("([-+]?\\d+)([bBsSlLfFdD]?)")
            val DECIMAL = Regex("([-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)([fFdD]?)")
        }
    }
}
