package sh.pcx.ashlar.inventories.testsupport

import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import sh.pcx.ashlar.inventories.internal.util.SafeObjectInput

/**
 * Registered for every test class (META-INF/services, autodetection in junit-platform.properties).
 *
 * MockBukkit's item classes implement Serializable, so Bukkit's object stream writes them as plain
 * Java objects rather than through configuration serialization as the server's items are. The
 * plugin's deserialization filter only knows the server's classes; let the tests read MockBukkit's.
 */
class MockBukkitSerialFilterExtension : BeforeAllCallback {
    override fun beforeAll(context: ExtensionContext) {
        SafeObjectInput.extraAllowedPrefixes.add("org.mockbukkit.")
    }
}
