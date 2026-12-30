package sh.pcx.apiconsumer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import sh.pcx.ashlar.inventories.api.AshlarInventoriesApi;
import sh.pcx.ashlar.inventories.api.InventoryGroup;
import sh.pcx.ashlar.inventories.api.InventorySnapshot;
import sh.pcx.ashlar.inventories.api.event.GroupChangeEvent;
import sh.pcx.ashlar.inventories.api.event.InventoryLoadEvent;
import sh.pcx.ashlar.inventories.api.event.InventoryLockEvent;
import sh.pcx.ashlar.inventories.api.event.InventorySaveEvent;
import sh.pcx.ashlar.inventories.api.event.InventorySwitchEvent;
import sh.pcx.ashlar.inventories.api.event.InventoryUnlockEvent;
import sh.pcx.ashlar.inventories.api.event.PlayerDataModifyEvent;

/**
 * {@code /apiconsumer <id> <call> [player] [argument]} makes one API call and appends its answer as
 * {@code <id> <answer>} to plugins/ApiConsumer/log.txt; each event is appended as {@code event ...}.
 */
public final class ApiConsumer extends JavaPlugin implements Listener {

    private final Set<UUID> vetoed = ConcurrentHashMap.newKeySet();
    private AshlarInventoriesApi api;

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        api = AshlarInventoriesApi.get();
        getServer().getPluginManager().registerEvents(this, this);
        AshlarInventoriesApi.whenAvailable(this, found -> log("available " + found.apiVersion() + " same=" + (found == api)));
    }

    @Override
    public void onDisable() {
        // Ashlar Inventories stops after the plugins that depend on it: its API still answers here.
        log("disable groups=" + api.groups().size());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String id = args[0];
        try {
            CompletableFuture<String> answer = call(sender, args);
            answer.whenComplete((text, error) -> {
                Throwable cause = error instanceof CompletionException ? error.getCause() : error;
                log(id + " " + (cause == null ? text : "failed " + cause.getClass().getSimpleName()));
            });
        } catch (RuntimeException e) {
            log(id + " threw " + e.getClass().getSimpleName());
        }
        return true;
    }

    private CompletableFuture<String> call(CommandSender sender, String[] args) {
        String argument = args.length > 3 ? args[3] : "";
        UUID player = args.length > 2 ? api.lookup(args[2]).orElseThrow() : null;
        return switch (args[1]) {
            case "groups" -> now(api.apiVersion() + " " + api.groups().stream().map(InventoryGroup::name).sorted().collect(Collectors.joining(",")));
            case "current" -> now(api.currentGroup(player).map(InventoryGroup::name).orElse("none") + " held=" + api.isHeld(player));
            case "carried" -> now(api.currentSnapshot((Player) sender).map(s -> counts(s)).orElse("none"));
            // What the server has, without the API.
            case "has" -> now(String.valueOf(((Player) sender).getInventory().all(Material.valueOf(argument)).values().stream()
                    .mapToInt(ItemStack::getAmount).sum()));
            // Wrong on purpose on Folia, where the console does not own the player.
            case "carriedOf" -> now(api.currentSnapshot(Bukkit.getPlayer(player)).map(s -> counts(s)).orElse("none"));
            case "stored" -> api.snapshot(player, argument).thenApply(s -> s.map(ApiConsumer::counts).orElse("none") + " main=" + Bukkit.isPrimaryThread());
            case "storedGroups" -> api.storedGroups(player).thenApply(g -> g.stream().sorted().collect(Collectors.joining(",")));
            case "switch" -> api.switchInventory(this, player, argument).thenApply(r -> r.status() + " " + r.reason().orElse("-"));
            case "veto" -> now(String.valueOf(argument.equals("on") ? vetoed.add(player) : vetoed.remove(player)));
            case "lock" -> api.lockAsync(this, player, "for the test", Duration.ofMinutes(5)).thenApply(l -> l.isPresent() + " " + api.lockOf(player).isPresent());
            case "unlock" -> now(api.unlock(this, player) + " " + api.lockOf(player).isPresent());
            case "placeholders" -> now(placeholders(Bukkit.getPlayer(player), argument));
            default -> throw new IllegalArgumentException(args[1]);
        };
    }

    private static CompletableFuture<String> now(String text) {
        return CompletableFuture.completedFuture(text);
    }

    /** PlaceholderAPI's answer, as a scoreboard plugin would ask it. */
    private static String placeholders(Player player, String text) {
        try {
            return (String) Class.forName("me.clip.placeholderapi.PlaceholderAPI")
                    .getMethod("setPlaceholders", OfflinePlayer.class, String.class).invoke(null, player, text);
        } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- events ------------------------------------------------------------------------------

    @EventHandler
    public void on(InventorySwitchEvent e) {
        if (vetoed.contains(e.getPlayer().getUniqueId())) {
            e.setCancelled(true);
            e.setCancelReason("vetoed");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void after(InventorySwitchEvent e) {
        event(e.getPlayer(), "switch " + e.getFrom().name() + ">" + e.getTo().name() + " " + e.getReason() + " " + counts(e.getCurrent())
                + (e.isCancelled() ? " cancelled" : ""));
    }

    @EventHandler
    public void on(GroupChangeEvent e) {
        event(e.getPlayer(), "change " + e.getFrom().map(InventoryGroup::name).orElse("-") + ">" + e.getTo().name());
    }

    @EventHandler
    public void on(InventorySaveEvent e) {
        event(e.getPlayer(), "save " + e.getGroup().name() + " " + counts(e.getSnapshot()));
    }

    @EventHandler
    public void on(InventoryLoadEvent e) {
        event(e.getPlayer(), "load " + e.getGroup().name() + " " + counts(e.getSnapshot()));
    }

    @EventHandler
    public void on(InventoryLockEvent e) {
        event(e.getPlayer(), "lock " + e.getLock().reason().orElse("-"));
    }

    @EventHandler
    public void on(InventoryUnlockEvent e) {
        event(e.getPlayer(), "unlock " + e.getReason());
    }

    @EventHandler
    public void on(PlayerDataModifyEvent e) {
        boolean veto = vetoed.contains(e.getPlayerId());
        e.setCancelled(veto);
        log("event modify " + e.getPlayerId() + " " + e.getGroup() + " async=" + e.isAsynchronous() + " by=" + e.getModifiedBy() + (veto ? " cancelled" : ""));
    }

    private void event(Player player, String text) {
        log("event " + player.getName() + " " + text + " owner=" + owns(player));
    }

    /** Folia's own question where there is one; the main thread elsewhere. */
    private static boolean owns(Entity entity) {
        try {
            return (boolean) Bukkit.class.getMethod("isOwnedByCurrentRegion", Entity.class).invoke(null, entity);
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            return Bukkit.isPrimaryThread();
        }
    }

    /** What a snapshot holds: {@code DIAMOND=5,DIRT=1}, or {@code empty}. */
    private static String counts(InventorySnapshot snapshot) {
        Map<Material, Integer> sums = snapshot.items().values().stream()
                .collect(Collectors.toMap(ItemStack::getType, ItemStack::getAmount, Integer::sum, java.util.TreeMap::new));
        return sums.isEmpty() ? "empty" : sums.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(","));
    }

    private synchronized void log(String line) {
        try {
            Files.writeString(Path.of(getDataFolder().getPath(), "log.txt"), line + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
