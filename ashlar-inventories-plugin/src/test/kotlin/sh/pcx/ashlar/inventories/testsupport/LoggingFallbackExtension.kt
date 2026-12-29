package sh.pcx.ashlar.inventories.testsupport

import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext
import sh.pcx.ashlar.inventories.internal.util.Logging
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Registered for every test class (META-INF/services, autodetection in junit-platform.properties).
 *
 * Gives [Logging] a logger before a test class starts when nothing has initialised it yet. Many
 * classes stub `Logging` once in `@BeforeAll` and call `clearAllMocks()` after each test, which
 * also clears those stubs; a later call then reaches the real `Logging`, and without a logger it
 * threw `UninitializedPropertyAccessException`. Thrown inside a launched coroutine, that surfaced as
 * an "uncaught exception before the test started" in whichever coroutine test ran next, so the
 * suite passed or failed depending on test order. A class that initialises `Logging` itself still
 * does so.
 */
class LoggingFallbackExtension : BeforeAllCallback {
    override fun beforeAll(context: ExtensionContext) {
        if (!initialized()) {
            Logging.init(Logger.getLogger("xInventories-test").apply { level = Level.SEVERE }, false)
        }
    }

    private fun initialized(): Boolean {
        val field = Logging::class.java.getDeclaredField("logger").apply { isAccessible = true }
        return field.get(Logging) != null
    }
}
