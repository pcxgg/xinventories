package sh.pcx.ashlar.inventories.internal.util

import java.util.Base64

/**
 * Base64 in lines of 76 characters, each ended by a line break: the form every stored inventory
 * has. 1.x used SnakeYAML's Base64Coder for it, which Spigot 26.3's SnakeYAML no longer has (saving
 * to a database failed there); this writes and reads the same text with the JDK.
 */
internal object Base64Lines {

    private const val WIDTH = 76

    fun encode(bytes: ByteArray): String {
        val text = Base64.getEncoder().encodeToString(bytes)
        return buildString(text.length + text.length / WIDTH + 1) {
            text.chunkedSequence(WIDTH).forEach { append(it).append('\n') }
        }
    }

    /**
     * The bytes of [text]; spaces and line breaks of any kind are skipped.
     *
     * @throws IllegalArgumentException when it is not Base64
     */
    fun decode(text: String): ByteArray =
        Base64.getDecoder().decode(text.filterNot { it == ' ' || it == '\r' || it == '\n' || it == '\t' })
}
