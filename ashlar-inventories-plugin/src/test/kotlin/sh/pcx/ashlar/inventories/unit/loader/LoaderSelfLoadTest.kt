package sh.pcx.ashlar.inventories.unit.loader

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.net.URL

/**
 * Which classes XInventoriesLoader's isolated class loader loads itself. The Kotlin classes of the
 * loader package need the Kotlin it downloads, so they must load there; only the Java entry point
 * comes from the server's plugin class loader.
 */
@DisplayName("XInventoriesLoader isolated class loader")
class LoaderSelfLoadTest {

    private val shouldLoadFromSelf: (String) -> Boolean = run {
        val type = Class.forName("sh.pcx.ashlar.inventories.loader.XInventoriesLoader\$IsolatedURLClassLoader")
        val constructor = type.getDeclaredConstructor(Array<URL>::class.java, ClassLoader::class.java)
            .apply { isAccessible = true }
        val loader = constructor.newInstance(emptyArray<URL>(), javaClass.classLoader)
        val method = type.getDeclaredMethod("shouldLoadFromSelf", String::class.java).apply { isAccessible = true }
        val check: (String) -> Boolean = { name -> method.invoke(loader, name) as Boolean }
        check
    }

    @Test
    @DisplayName("the Java entry point and its generated dependency list stay with the server")
    fun entryPoint() {
        assertFalse(shouldLoadFromSelf("sh.pcx.ashlar.inventories.loader.XInventoriesLoader"))
        assertFalse(shouldLoadFromSelf("sh.pcx.ashlar.inventories.loader.XInventoriesLoader\$IsolatedURLClassLoader"))
        assertFalse(shouldLoadFromSelf("sh.pcx.ashlar.inventories.loader.RuntimeDependencies"))
    }

    @Test
    @DisplayName("the Kotlin loader classes (used to download JDBC drivers) load with Kotlin")
    fun kotlinLoaderClasses() {
        assertTrue(shouldLoadFromSelf("sh.pcx.ashlar.inventories.loader.DependencyManager"))
        assertTrue(shouldLoadFromSelf("sh.pcx.ashlar.inventories.loader.Dependency"))
        assertTrue(shouldLoadFromSelf("sh.pcx.ashlar.inventories.internal.storage.JdbcDrivers"))
        assertTrue(shouldLoadFromSelf("kotlin.Unit"))
    }
}
