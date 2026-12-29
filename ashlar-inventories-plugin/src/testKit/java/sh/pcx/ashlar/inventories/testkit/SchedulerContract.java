package sh.pcx.ashlar.inventories.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import sh.pcx.ashlar.inventories.internal.platform.PlatformScheduler;
import sh.pcx.ashlar.inventories.internal.platform.TaskHandle;

/**
 * Test kit: the rules of {@link PlatformScheduler}, checked against every implementation (the
 * Folia one and the Bukkit one Paper and Spigot use). Subclasses supply the implementation.
 *
 * <p>Ported from the PCX template's kit ({@code bukkit/testkit/SchedulerContract}) to
 * xInventories' {@link PlatformScheduler}: its methods take the delay before the task and the
 * retired callback before the task, and {@code runForEntity} answers {@code null} (documented)
 * where the template's answers {@code TaskHandle.NONE} when nothing was scheduled. The
 * assertions are the template's.
 */
public abstract class SchedulerContract {

    protected ServerMock server;
    protected Plugin plugin;
    protected PlatformScheduler scheduler;
    private final List<String> ran = new ArrayList<>();

    protected abstract PlatformScheduler create(Plugin plugin);

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin();
        scheduler = create(plugin);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** Nothing was scheduled: the template's {@code TaskHandle.NONE}, or xInventories' null for an entity. */
    private static void assertNothingScheduled(TaskHandle handle) {
        assertTrue(handle == null || handle == TaskHandle.Companion.getNONE(), "something was scheduled: " + handle);
    }

    @Test
    public void globalTasksRunOnALaterTick() {
        scheduler.runGlobal(() -> ran.add("now"));
        scheduler.runGlobalLater(5, () -> ran.add("later"));
        assertEquals(List.of(), ran, "never inline");

        server.getScheduler().performOneTick();
        assertEquals(List.of("now"), ran);
        server.getScheduler().performTicks(4);
        assertEquals(List.of("now", "later"), ran);
    }

    @Test
    public void aDelayBelowOneRunsNextTick() {
        scheduler.runGlobalLater(0, () -> ran.add("zero"));
        server.getScheduler().performOneTick();
        assertEquals(List.of("zero"), ran);
    }

    @Test
    public void timersRepeatUntilCancelled() {
        TaskHandle timer = scheduler.runGlobalTimer(1, 2, () -> ran.add("tick"));
        server.getScheduler().performTicks(5);
        assertEquals(3, ran.size());
        timer.cancel();
        assertTrue(timer.isCancelled());
        server.getScheduler().performTicks(5);
        assertEquals(3, ran.size());
    }

    @Test
    public void entityTasksRunForAnOnlinePlayer() {
        PlayerMock player = server.addPlayer();
        scheduler.runForEntityLater(player, 3, () -> ran.add("retired"), () -> ran.add("task"));
        server.getScheduler().performTicks(3);
        assertEquals(List.of("task"), ran);
    }

    @Test
    public void entityTasksRetireWhenThePlayerLeft() {
        PlayerMock player = server.addPlayer();
        scheduler.runForEntity(player, () -> ran.add("retired"), () -> ran.add("task"));
        player.disconnect();
        server.getScheduler().performTicks(2);
        assertEquals(List.of("retired"), ran);
    }

    @Test
    public void cancelledTasksDoNotRun() {
        TaskHandle handle = scheduler.runGlobalLater(2, () -> ran.add("x"));
        handle.cancel();
        server.getScheduler().performTicks(3);
        assertEquals(List.of(), ran);
    }

    @Test
    public void cancelAllStopsEverything() {
        PlayerMock player = server.addPlayer();
        scheduler.runGlobalLater(2, () -> ran.add("global"));
        scheduler.runGlobalTimer(2, 2, () -> ran.add("timer"));
        scheduler.runForEntityLater(player, 2, () -> ran.add("retired"), () -> ran.add("entity"));
        scheduler.runAt(player.getLocation(), () -> ran.add("region"));
        scheduler.cancelAll();
        server.getScheduler().performTicks(5);
        player.disconnect();
        server.getScheduler().performTicks(5);
        assertEquals(List.of(), ran);
    }

    @Test
    public void asyncTasksRunOffTheMainThread() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        Thread main = Thread.currentThread();
        boolean[] offMain = new boolean[1];
        scheduler.runAsync(() -> {
            offMain[0] = Thread.currentThread() != main;
            done.countDown();
        });
        for (int i = 0; i < 100 && done.getCount() > 0; i++) {
            server.getScheduler().performOneTick();
            done.await(10, TimeUnit.MILLISECONDS);
        }
        assertTrue(done.await(1, TimeUnit.SECONDS));
        assertTrue(offMain[0]);
    }

    @Test
    public void nothingIsScheduledOnceThePluginIsDisabled() {
        server.getPluginManager().disablePlugin(plugin);
        PlayerMock player = server.addPlayer();
        assertNothingScheduled(scheduler.runGlobal(() -> ran.add("global")));
        assertNothingScheduled(scheduler.runForEntity(player, () -> ran.add("retired"), () -> ran.add("task")));
        server.getScheduler().performTicks(2);
        assertEquals(List.of("retired"), ran, "the retired callback still tells the caller");
    }
}
