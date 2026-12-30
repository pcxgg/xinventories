package sh.pcx.ashlar.inventories.unit.api

import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.api.AshlarInventoriesApi
import java.io.File
import java.lang.reflect.Modifier

/** What the API's classes may show: the JDK, Bukkit and themselves. */
@DisplayName("API shape")
class ApiShapeTest {

    private val classes: List<Class<*>> = File(AshlarInventoriesApi::class.java.protectionDomain.codeSource.location.toURI()).let { source ->
        val names = if (source.isDirectory) source.walkTopDown().filter { it.isFile }.map { it.relativeTo(source).invariantSeparatorsPath }.toList()
        else java.util.jar.JarFile(source).use { jar -> jar.entries().asSequence().map { it.name }.toList() }
        names.filter { it.startsWith("sh/pcx/") && it.endsWith(".class") && !it.endsWith("package-info.class") }
            .map { Class.forName(it.removeSuffix(".class").replace('/', '.')) }
    }

    @Test
    fun `public signatures name only the JDK, Bukkit and the API`() {
        val foreign = classes.filter { Modifier.isPublic(it.modifiers) || Modifier.isProtected(it.modifiers) }.flatMap { type ->
            val shown = type.declaredMethods.filter { Modifier.isPublic(it.modifiers) || Modifier.isProtected(it.modifiers) }
                .flatMap { listOf(it.genericReturnType) + it.genericParameterTypes + it.genericExceptionTypes } +
                type.declaredConstructors.flatMap { it.genericParameterTypes.toList() } + type.genericInterfaces + listOfNotNull(type.genericSuperclass)
            shown.flatMap { Regex("[a-z][\\w]*(\\.[\\w$]+)+").findAll(it.typeName).map { m -> m.value } }
                .filterNot { it.startsWith("java.") || it.startsWith("org.bukkit.") || it.startsWith("sh.pcx.ashlar.inventories.api.") }
                .map { "${type.name}: $it" }
        }
        assertTrue(classes.size > 20, "found ${classes.size} classes")
        assertEquals(emptyList<String>(), foreign.distinct())
    }

    @Test
    fun `every event has its own handler list`() {
        val events = classes.filter { Event::class.java.isAssignableFrom(it) && !Modifier.isAbstract(it.modifiers) }
        assertEquals(13, events.size)
        assertEquals(events.size, events.map { it.getMethod("getHandlerList").invoke(null) as HandlerList }.distinctBy { System.identityHashCode(it) }.size)
    }

    @Test
    fun `the version is the module's`() {
        val gradle = listOf(File("../build.gradle"), File("../gradle.properties"), File("build.gradle")).filter { it.exists() }.joinToString("\n") { it.readText() }
        assertTrue(AshlarInventoriesApi.API_VERSION in gradle, "API_VERSION ${AshlarInventoriesApi.API_VERSION} is not the build's version")
    }
}
