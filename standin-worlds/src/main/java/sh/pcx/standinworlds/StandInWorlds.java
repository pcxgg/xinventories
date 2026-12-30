package sh.pcx.standinworlds;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /standinworlds <id> <call> [arguments]} does one thing Ashlar Worlds does and appends its answer
 * as {@code <id> <answer>} to plugins/Ashlar-Worlds/log.txt; each change of a player's group is appended
 * as {@code group ...} once {@code listen} was called. It offers and sets nothing until told to.
 */
public final class StandInWorlds extends JavaPlugin {

    private static final String PROVIDER = "sh.pcx.mortar.shared.Broker";
    private static final String GROUPS = "worldgroups.v1";

    private volatile String refusal = "";
    private volatile String entries = "none";
    private int entriesAsked;

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String id = args[0];
        try {
            Object answer = call(args);
            if (answer instanceof CompletionStage<?> later) {
                later.whenComplete((text, error) -> log(id + " " + (error == null ? show(text) : "failed " + error)));
            } else {
                log(id + " " + show(answer));
            }
        } catch (IOException | ReflectiveOperationException | RuntimeException e) {
            log(id + " threw " + e);
        }
        return true;
    }

    private Object call(String[] a) throws IOException, ReflectiveOperationException {
        return switch (a[1]) {
            // define <group=world,world;group=world> [behaviour,behaviour]
            case "define" -> {
                Map<String, Set<String>> groups = new HashMap<>();
                for (String group : a[2].split(";")) {
                    String[] parts = group.split("=");
                    groups.put(parts[0], Set.of(parts[1].split(",")));
                }
                yield define(Map.of("groups", groups, "owns", a.length > 3 ? Set.of(a[3].split(",")) : Set.of()));
            }
            case "withdraw" -> define(Map.of());
            // entry open | entry <reason to refuse with>
            case "entry" -> {
                refusal = a[2].equals("open") ? "" : a[2];
                Bukkit.getServicesManager().unregisterAll(this);
                Bukkit.getServicesManager().register(Function.class, provider(), this, ServicePriority.Normal);
                yield "ok";
            }
            case "gone" -> {
                Bukkit.getServicesManager().unregisterAll(this);
                yield "ok";
            }
            case "entries" -> entries;
            case "of" -> this.<Function<Object, Object>>ask("ashinv.playergroup.v1/of").apply(player(a[2]));
            case "wouldHold" -> this.<BiFunction<Object, Object, Object>>ask("ashinv.playergroup.v1/wouldHold").apply(player(a[2]), a[3]);
            case "lastLocation" -> this.<BiFunction<Object, Object, Object>>ask("ashinv.lastlocation.v1/of").apply(player(a[2]), a[3]);
            case "balance" -> this.<Function<Object, Object>>ask("ashinv.groupbalance.v1/balance")
                    .apply(Map.of("player", player(a[2]), "inventoryGroup", a[3]));
            // prepare <player> <from> <to> <explicit>
            case "prepare" -> this.<Function<Object, Object>>ask("ashinv.handoff.v1/prepare")
                    .apply(Map.of("player", player(a[2]), "from", a[3], "to", a[4], "explicit", Boolean.valueOf(a[5]), "cause", "home"));
            case "listen" -> {
                this.<BiConsumer<String, Consumer<Map<String, Object>>>>ask("ashinv.playergroup.v1/listen").accept("Ashlar-Worlds:test",
                        change -> log("group " + show(change)));
                yield "ok";
            }
            default -> throw new IllegalArgumentException(a[1]);
        };
    }

    private String define(Map<String, Object> groups) {
        this.<BiConsumer<String, Map<String, Object>>>ask(GROUPS + "/define").accept("ashworlds", groups);
        return "ok";
    }

    private static UUID player(String name) {
        return Bukkit.getPlayerExact(name).getUniqueId();
    }

    /** The handle Ashlar Inventories gives for [verb]; it is the only other PCX plugin on these servers. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private <T> T ask(String verb) {
        for (RegisteredServiceProvider<Function> service : Bukkit.getServicesManager().getRegistrations(Function.class)) {
            if (service.getPlugin() != this && service.getProvider().getClass().getName().equals(PROVIDER)) {
                return (T) service.getProvider().apply(verb);
            }
        }
        throw new IllegalStateException("nobody offers " + verb);
    }

    // ---- what it offers -----------------------------------------------------------------------

    private synchronized Object canEnter(Map<String, Object> request) {
        entries = ++entriesAsked + " " + request.get("world") + " " + request.get("cause");
        return refusal.isEmpty() ? Map.of("ok", true) : Map.of("ok", false, "reason", refusal, "text", "This world is closed for the test");
    }

    @SuppressWarnings("unchecked")
    private Function<String, Object> provider() throws IOException, ReflectiveOperationException {
        byte[] code;
        try (InputStream in = getResource(PROVIDER.replace('.', '/') + ".bin")) {
            code = in.readAllBytes();
        }
        Function<Map<String, Object>, Object> canEnter = this::canEnter;
        Map<String, Object> answers = Map.of(
                "meta", Map.of("version", "0.0.1", "ops", Set.of("ashworlds.entry.v1"), "plugin", getName(), "id", "ashworlds"),
                "ashworlds.entry.v1/canEnter", canEnter);
        return (Function<String, Object>) new Below(getClassLoader()).define(code).getConstructor(Map.class).newInstance(answers);
    }

    /** The class loader the provider's class has to come from. */
    private static final class Below extends ClassLoader {
        Below(ClassLoader plugin) {
            super(plugin);
        }

        Class<?> define(byte[] code) {
            return defineClass(PROVIDER, code, 0, code.length);
        }
    }

    // ---- the log ------------------------------------------------------------------------------

    private static String show(Object answer) {
        return answer instanceof Map<?, ?> map ? new TreeMap<>(map).toString() : String.valueOf(answer);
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
