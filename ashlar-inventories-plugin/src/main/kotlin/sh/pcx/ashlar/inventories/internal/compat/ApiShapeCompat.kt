package sh.pcx.ashlar.inventories.internal.compat

import org.bukkit.Sound
import org.bukkit.attribute.Attribute
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryView
import java.lang.reflect.InvocationTargetException

/**
 * Calls on Bukkit types that were classes or enums on 1.20.5/1.20.6 and became interfaces later
 * (Sound and Attribute in 1.21.3, InventoryView in 1.21). Code compiled against the newer API binds
 * such calls as interface calls, which fail on 1.20.x with IncompatibleClassChangeError, and the
 * other way round. These go through reflection on the runtime class, which works on both.
 *
 * Plain field reads (Sound.UI_BUTTON_CLICK) and calls through interfaces that were interfaces on
 * every version (Keyed.getKey) do not need this. ApiCompatibilityTest checks the compiled classes
 * against the oldest supported API and fails on any new call of this kind.
 */
object ApiShapeCompat {

    /** The sound with the enum-style name (e.g. "UI_BUTTON_CLICK"), or null when there is none. */
    fun sound(name: String): Sound? = staticValueOf(Sound::class.java, name)

    /** The attribute with the enum-style name (e.g. "MAX_HEALTH"), or null when there is none. */
    fun attribute(name: String): Attribute? = staticValueOf(Attribute::class.java, name)

    /** The enum-style name of an attribute ("GENERIC_MAX_HEALTH"). */
    fun name(attribute: Attribute): String = when (attribute) {
        is Enum<*> -> attribute.name
        else -> Attribute::class.java.getMethod("name").invoke(attribute) as String
    }

    /** The inventory a raw slot of [view] belongs to (InventoryView.getInventory). */
    fun inventoryAt(view: InventoryView, rawSlot: Int): Inventory? =
        invoke(view, "getInventory", rawSlot) as? Inventory

    /** The slot in its own inventory that a raw slot of [view] stands for (InventoryView.convertSlot). */
    fun convertSlot(view: InventoryView, rawSlot: Int): Int = invoke(view, "convertSlot", rawSlot) as Int

    /** The upper inventory of [view] (InventoryView.getTopInventory). */
    fun topInventory(view: InventoryView): Inventory? = try {
        InventoryView::class.java.getMethod("getTopInventory").invoke(view) as? Inventory
    } catch (e: InvocationTargetException) {
        throw e.cause ?: e
    }

    // Looked up on the public API type: the server's implementation class need not be public.
    private fun invoke(view: InventoryView, method: String, arg: Int): Any? = try {
        InventoryView::class.java.getMethod(method, Int::class.javaPrimitiveType).invoke(view, arg)
    } catch (e: InvocationTargetException) {
        throw e.cause ?: e
    }

    private fun <T> staticValueOf(type: Class<T>, name: String): T? = try {
        type.cast(type.getMethod("valueOf", String::class.java).invoke(null, name))
    } catch (e: InvocationTargetException) {
        if (e.cause is IllegalArgumentException) null else throw e.cause ?: e
    } catch (_: NoSuchMethodException) {
        null
    }
}
