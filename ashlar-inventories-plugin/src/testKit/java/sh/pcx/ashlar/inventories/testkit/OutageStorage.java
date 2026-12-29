package sh.pcx.ashlar.inventories.testkit;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test kit: a storage in front of a real one that can be taken down. While {@link #down} is set
 * every call fails as an unreachable database does; while {@link #writesDown} is set only the
 * writes fail (a database that turned read-only). A method counts as a read when its name starts
 * with one of {@link #READS}. Works for whatever operations a plugin adds to the interface.
 *
 * <p>Ported from the PCX template's kit: generic over the plugin's storage interface (xInventories'
 * {@code Storage}) instead of the template's {@code DataStorage}; the calls that never fail (the
 * template's {@code close}) are given, and a refused call throws {@link Outage}, unchecked, since a
 * Kotlin interface declares no checked exceptions.
 */
public final class OutageStorage<T> implements InvocationHandler {

    /** Name prefixes of the methods that only read. */
    public static final Set<String> READS = Set.of("init", "load", "find", "get", "current", "count", "list",
            "is", "has", "close");

    /** What a call refused by the outage throws. */
    public static final class Outage extends RuntimeException {
        Outage(String message) {
            super(message);
        }
    }

    private final T real;
    private final T proxy;
    private final Set<String> neverFail;
    /** Every call fails. */
    public volatile boolean down;
    /** The message a call fails with while {@link #down}. */
    public volatile String downMessage = "database down (OutageStorage)";
    /** Every write fails. */
    public volatile boolean writesDown;
    /** How many calls reached the real storage. */
    public final AtomicInteger calls = new AtomicInteger();

    private OutageStorage(Class<T> type, T real, Set<String> neverFail) {
        this.real = real;
        this.neverFail = neverFail;
        this.proxy = type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, this));
    }

    /** {@code real} behind an outage; the methods named in {@code neverFail} (closing it) always reach it. */
    public static <T> OutageStorage<T> wrap(Class<T> type, T real, Set<String> neverFail) {
        return new OutageStorage<>(type, real, neverFail);
    }

    /** The storage to hand to the service. */
    public T storage() {
        return proxy;
    }

    /** The real storage behind it, never down. */
    public T real() {
        return real;
    }

    static boolean isRead(String method) {
        return READS.stream().anyMatch(method::startsWith);
    }

    @Override
    public Object invoke(Object self, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return switch (method.getName()) {
                case "equals" -> self == args[0];
                case "hashCode" -> System.identityHashCode(self);
                default -> "OutageStorage(" + real + ")";
            };
        }
        String name = method.getName();
        if (!neverFail.contains(name)) {
            if (down) {
                throw new Outage(downMessage);
            }
            if (writesDown && !isRead(name)) {
                throw new Outage("database read-only (OutageStorage)");
            }
        }
        calls.incrementAndGet();
        try {
            return method.invoke(real, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
