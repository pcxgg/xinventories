package sh.pcx.ashlar.inventories.internal.util

import org.bukkit.inventory.ItemStack

/**
 * Puts all of [stack] into these slots of an inventory, or, when it does not fit, none of it.
 * Fills up stacks like it first. False when it did not fit. The slots must be copies.
 */
fun Array<ItemStack?>.fit(stack: ItemStack): Boolean {
    val most = maxOf(1, stack.maxStackSize)
    val empty = indexOfFirst(::isNothing)
    if (stack.amount > most) {
        // More than a stack in one slot (another plugin's item) keeps its amount, in a slot of its own.
        if (empty < 0) return false
        this[empty] = stack.clone()
        return true
    }
    val like = filterNotNull().filter { !isNothing(it) && it.amount < most && it.isSimilar(stack) }
    if (empty < 0 && like.sumOf { most - it.amount } < stack.amount) return false
    var left = stack.amount
    for (slot in like) {
        val moved = minOf(left, most - slot.amount)
        slot.amount += moved
        left -= moved
    }
    if (left > 0) this[empty] = stack.clone().also { it.amount = left }
    return true
}

private fun isNothing(item: ItemStack?): Boolean = item == null || item.type.isAir
