package sh.pcx.ashlar.inventories.unit.util

import org.bukkit.Material
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import sh.pcx.ashlar.inventories.internal.util.modernMaterials
import java.io.File

/**
 * Lists of materials leave out the LEGACY_ ones: touching one made the server load its legacy
 * material support and warn "Unless you have legacy plugins and/or data this is a bug!" (seen on
 * Paper 26.3 when the menu crawler opened the inventory search's material menu).
 */
@DisplayName("Material lists without the legacy materials")
class ModernMaterialsTest {

    @Test
    fun `no legacy material, every other one`() {
        assertTrue(modernMaterials.none { it.name.startsWith("LEGACY_") })
        assertTrue(Material.DIAMOND_SWORD in modernMaterials)
        assertEquals(Material.entries.count { !it.name.startsWith("LEGACY_") }, modernMaterials.size)
    }

    @Test
    fun `shipped code lists materials only through modernMaterials`() {
        val offenders = File("src/main/kotlin").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "ModernMaterials.kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    val listsAll = Regex("""Material\.(entries|values\(\))""").containsMatchIn(line) &&
                        !line.contains("Material.entries.contains(")
                    if (listsAll) "${file.name}:${index + 1}: ${line.trim()}" else null
                }
            }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
