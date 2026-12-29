package sh.pcx.ashlar.inventories.testsupport

import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkAll
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.ClassOrderer
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestClassOrder

/**
 * Mocks set up once in an outer class's `@BeforeAll` survive across its `@Nested` classes.
 *
 * Several test classes (ConnectionListenerTest, RestrictionServiceTest and others) mock objects such
 * as `Logging` this way. When JUnit's extension autodetection also picked up MockK's `MockKExtension`
 * from its jar, that extension unmocked everything when the first nested class finished, so the
 * later nested classes failed whenever such a class ran on its own (in the full suite another
 * class's mocks happened to cover it). junit-platform.properties limits autodetection to this
 * package; this test fails if that limit is lost.
 */
@TestClassOrder(ClassOrderer.OrderAnnotation::class)
@DisplayName("Class-scoped mocks survive across nested classes")
class ClassScopedMocksTest {

    object Probe {
        fun value(): String = "real"
    }

    companion object {
        @JvmStatic
        @BeforeAll
        fun setUpAll() {
            mockkObject(Probe)
            every { Probe.value() } returns "mocked"
        }

        @JvmStatic
        @AfterAll
        fun tearDownAll() = unmockkAll()
    }

    @Nested
    @Order(1)
    @DisplayName("first nested class")
    inner class First {
        @Test
        @DisplayName("sees the mock")
        fun mocked() = assertEquals("mocked", Probe.value())
    }

    @Nested
    @Order(2)
    @DisplayName("second nested class")
    inner class Second {
        @Test
        @DisplayName("still sees the mock")
        fun stillMocked() = assertEquals("mocked", Probe.value(), "a test extension reset the outer class's mocks")
    }
}
