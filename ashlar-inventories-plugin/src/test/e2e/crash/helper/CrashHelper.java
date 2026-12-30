package sh.pcx.crash;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Drives crash.mjs from the server's side: gives and counts items, and ends the process without any
 * shutdown (Runtime.halt, what a kill -9 leaves behind) at a chosen step of an inventory switch.
 * Everything it prints starts with "CK ".
 */
public final class CrashHelper extends JavaPlugin implements Listener {

    private static final String EVENTS = "ashlar.inventories.internal.model.legacy.event.";

    private volatile String step = "";
    private volatile String victim = "";
    private volatile boolean saveFirst;

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);
        for (String name : new String[] {"InventorySwitchEvent", "InventorySaveEvent", "GroupChangeEvent", "InventoryLoadEvent"}) {
            hook(name);
        }
        System.out.println("CK ready");
    }

    /** The plugin's own events, through the class loader its listeners come from. */
    private void hook(String name) {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Ashlar-Inventories");
        if (plugin == null) {
            return;
        }
        for (RegisteredListener registered : HandlerList.getRegisteredListeners(plugin)) {
            try {
                Class<? extends Event> type = Class.forName("sh.pcx." + EVENTS + name, false,
                        registered.getListener().getClass().getClassLoader()).asSubclass(Event.class);
                Bukkit.getPluginManager().registerEvent(type, this, EventPriority.MONITOR, (listener, event) -> {
                    try {
                        reached(name, (Player) event.getClass().getMethod("getPlayer").invoke(event));
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(e);
                    }
                }, this);
                return;
            } catch (ClassNotFoundException e) {
                // Another class loader's listener: the next one.
            }
        }
        System.out.println("CK missing " + name);
    }

    private void reached(String at, Player player) {
        if (!player.getName().equals(victim)) {
            return;
        }
        if (at.equals(step)) {
            die(player);
        } else if (step.equals("tick-after-" + at)) {
            later(player, 1, () -> die(player));
        } else if (step.equals("ticks-after-" + at)) {
            later(player, 5, () -> die(player));
        }
    }

    private void die(Player player) {
        if (saveFirst) {
            player.saveData();
        }
        System.out.println("CK dead at " + step);
        System.out.flush();
        Runtime.getRuntime().halt(137);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChange(PlayerChangedWorldEvent event) {
        reached("world-change", event.getPlayer());
        countDown(event.getPlayer());
    }

    private void countDown(Player player) {
        if (player.getName().equals(victim) && step.startsWith("ms-")) {
            long wait = Long.parseLong(step.substring(3));
            new Thread(() -> {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    return;
                }
                Runtime.getRuntime().halt(137);
            }).start();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        reached("quit", event.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args[0].equals("arm")) {
            victim = args[1];
            step = args[2];
            saveFirst = args[3].equals("save");
            System.out.println("CK armed " + step);
            return true;
        }
        Player player = Bukkit.getPlayerExact(args[1]);
        if (player == null) {
            System.out.println("CK nobody " + args[1]);
            return true;
        }
        later(player, 1, () -> run(player, args));
        return true;
    }

    private void run(Player player, String[] args) {
        switch (args[0]) {
            case "give" -> player.getInventory().addItem(new ItemStack(Material.valueOf(args[2]), Integer.parseInt(args[3])));
            case "savefile" -> player.saveData();
            // Folia's console has no /item and no /data for a player: these two do the same there.
            case "put" -> put(player, args[2], Integer.parseInt(args[3]), Integer.parseInt(args[4]), String.join(" ", List.of(args).subList(5, args.length)));
            case "look" -> System.out.println("CK look " + player.getName() + " " + args[2] + " " + look(player, args[2]));
            case "count" -> System.out.println("CK count " + player.getName() + " " + player.getWorld().getName() + " "
                    + count(player, Material.DIAMOND) + " " + count(player, Material.EMERALD));
            case "move" -> move(player, Material.valueOf(args[2]));
            case "tp" -> {
                World world = Bukkit.getWorld(args[2]);
                Location to = args[2].endsWith("nether") ? new Location(world, 0.5, 128, 0.5)
                        : world.getSpawnLocation().add(0.5, 1, 0.5);
                // Folia has neither PlayerChangedWorldEvent nor, for this, PlayerTeleportEvent.
                if (folia()) {
                    player.teleportAsync(to).thenRun(() -> {
                        reached("teleport", player);
                        countDown(player);
                    });
                } else {
                    player.teleport(to);
                    reached("teleport", player);
                }
            }
            default -> throw new IllegalArgumentException(args[0]);
        }
        System.out.println("CK done " + args[0] + " " + player.getName());
    }

    private static void put(Player player, String where, int slot, int amount, String text) {
        ItemStack item = Bukkit.getItemFactory().createItemStack(text);
        item.setAmount(amount);
        (where.equals("ender") ? player.getEnderChest() : player.getInventory()).setItem(slot, item);
    }

    /** What /data get shows of these: every slot with the item's complete data, in one order. */
    private static String look(Player player, String what) {
        return switch (what) {
            case "Inventory" -> items(player.getInventory().getStorageContents());
            case "EnderItems" -> items(player.getEnderChest().getContents());
            case "equipment" -> items(player.getInventory().getArmorContents()) + items(player.getInventory().getExtraContents());
            case "XpLevel" -> String.valueOf(player.getLevel());
            default -> throw new IllegalArgumentException(what);
        };
    }

    private static String items(ItemStack[] contents) {
        Map<Integer, Object> slots = new TreeMap<>();
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] != null && !contents[i].getType().isAir()) {
                slots.put(i, ordered(contents[i].serialize()));
            }
        }
        return slots.toString();
    }

    private static Object ordered(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return value;
        }
        Map<String, Object> sorted = new TreeMap<>();
        map.forEach((key, inner) -> sorted.put(String.valueOf(key), ordered(inner)));
        return sorted;
    }

    private static int count(Player player, Material material) {
        int found = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (item != null && item.getType() == material) {
                found += item.getAmount();
            }
        }
        return found;
    }

    /** Puts the items where a crash cannot take them back (moved.txt, synced), as a saved chest would hold them. */
    private void move(Player player, Material material) {
        int amount = count(player, material);
        player.getInventory().remove(material);
        player.saveData();
        try (FileOutputStream out = new FileOutputStream("moved.txt", true)) {
            out.write((player.getName() + " " + material.name().toLowerCase(Locale.ROOT) + " " + amount + "\n").getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean folia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private void later(Player player, long ticks, Runnable task) {
        if (folia()) {
            player.getScheduler().execute(this, task, null, ticks);
        } else {
            Bukkit.getScheduler().runTaskLater(this, task, ticks);
        }
    }
}
