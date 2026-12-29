package sh.pcx.ashlar.inventories.internal.import

/**
 * Decompresses Snappy's raw block format (no framing), which is what HuskSync stores when
 * `synchronization.compress_data` is on. Written from the format description
 * (github.com/google/snappy, format_description.txt) so the plugin needs no native library:
 * a varint with the uncompressed length, then literals and back-references.
 */
internal object SnappyDecoder {

    /** @throws IllegalArgumentException when [input] is not valid Snappy data */
    fun decompress(input: ByteArray): ByteArray {
        var pos = 0
        fun byte(): Int {
            require(pos < input.size) { "Snappy data ends early" }
            return input[pos++].toInt() and 0xFF
        }
        fun littleEndian(count: Int): Long {
            var value = 0L
            for (i in 0 until count) value = value or (byte().toLong() shl (8 * i))
            return value
        }

        var length = 0L
        var shift = 0
        while (true) {
            val b = byte()
            length = length or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            require(shift <= 28) { "Snappy length is too long" }
        }
        require(length <= Int.MAX_VALUE) { "Snappy length is too long" }
        val out = ByteArray(length.toInt())
        var written = 0

        while (pos < input.size) {
            val tag = byte()
            when (tag and 3) {
                0 -> {
                    var literal = tag ushr 2
                    literal = if (literal < 60) literal + 1 else (littleEndian(literal - 59) + 1).toInt()
                    require(literal >= 0 && pos + literal <= input.size && written + literal <= out.size) {
                        "Snappy literal runs past the data"
                    }
                    System.arraycopy(input, pos, out, written, literal)
                    pos += literal
                    written += literal
                    continue
                }
                1 -> {
                    val copyLength = 4 + ((tag ushr 2) and 7)
                    val offset = ((tag and 0xE0) shl 3) or byte()
                    written = copy(out, written, offset, copyLength)
                }
                2 -> written = copy(out, written, littleEndian(2).toInt(), 1 + (tag ushr 2))
                else -> written = copy(out, written, littleEndian(4).toInt(), 1 + (tag ushr 2))
            }
        }
        require(written == out.size) { "Snappy data is $written bytes, expected ${out.size}" }
        return out
    }

    /** Copies [length] bytes from [offset] back; the ranges may overlap (a repeating run). */
    private fun copy(out: ByteArray, written: Int, offset: Int, length: Int): Int {
        require(offset in 1..written && written + length <= out.size) { "Bad Snappy back-reference" }
        for (i in 0 until length) out[written + i] = out[written - offset + i]
        return written + length
    }
}
