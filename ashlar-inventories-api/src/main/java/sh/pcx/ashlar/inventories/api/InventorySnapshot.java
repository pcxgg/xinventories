package sh.pcx.ashlar.inventories.api;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/** What a player had in one group at one moment. A copy: changing its items changes nothing. */
public interface InventorySnapshot {

    /**
     * Any thread. Whose it is.
     *
     * @return the player's UUID
     */
    UUID playerId();

    /**
     * Any thread. The player's name when it was taken.
     *
     * @return the name
     */
    String playerName();

    /**
     * Any thread. The group it belongs to.
     *
     * @return the group's name
     */
    String group();

    /**
     * Any thread. The gamemode it belongs to.
     *
     * @return the gamemode
     */
    GameMode gameMode();

    /**
     * Any thread. When it was taken.
     *
     * @return the moment
     */
    Instant takenAt();

    /**
     * Any thread. The hotbar (0 to 8) and the main inventory (9 to 35).
     *
     * @return the items by slot; an empty slot has no entry
     */
    Map<Integer, ItemStack> items();

    /**
     * Any thread. The armour: 0 boots, 1 leggings, 2 chestplate, 3 helmet.
     *
     * @return the items by slot; an empty slot has no entry
     */
    Map<Integer, ItemStack> armor();

    /**
     * Any thread. The item in the off hand.
     *
     * @return the item, or empty
     */
    Optional<ItemStack> offHand();

    /**
     * Any thread. The ender chest.
     *
     * @return the items by slot (0 to 26); an empty slot has no entry
     */
    Map<Integer, ItemStack> enderChest();

    /**
     * Any thread. Health points.
     *
     * @return the health
     */
    double health();

    /**
     * Any thread. The most health points they could have.
     *
     * @return the maximum health
     */
    double maxHealth();

    /**
     * Any thread. The food bar, 0 to 20.
     *
     * @return the food level
     */
    int foodLevel();

    /**
     * Any thread. The hidden saturation.
     *
     * @return the saturation
     */
    float saturation();

    /**
     * Any thread. The experience level.
     *
     * @return the level
     */
    int level();

    /**
     * Any thread. The progress to the next level.
     *
     * @return 0 to 1
     */
    float levelProgress();

    /**
     * Any thread. The active potion effects.
     *
     * @return the effects
     */
    List<PotionEffect> potionEffects();
}
