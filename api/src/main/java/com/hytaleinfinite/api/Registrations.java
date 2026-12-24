package com.hytaleinfinite.api;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What one mod has added to the API's shared tables. A mod that wraps its setup and start in
 * {@link #record} can take everything back when it is unloaded, and register it all again after a reload:
 *
 * <pre>{@code
 * private final Registrations registrations = new Registrations();
 * protected void setup() { registrations.record(this::register); }
 * protected void shutdown() { if (!HytaleServer.get().isShuttingDown()) registrations.close(); }
 * }</pre>
 */
public final class Registrations implements AutoCloseable {
    private static final ThreadLocal<Registrations> OPEN = new ThreadLocal<>();
    private final Deque<Runnable> entries = new ArrayDeque<>();

    /** Note what this work registers. If it fails halfway, nothing of it stays behind. */
    public void record(Runnable work) {
        var outer = OPEN.get();
        OPEN.set(this);
        try {
            work.run();
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        } finally {
            OPEN.set(outer);
        }
    }

    /**
     * Take everything back, newest first. Call it from the plugin's shutdown: the server holds every
     * world between two ticks there, and hasn't yet removed the mod's components.
     */
    @Override
    public void close() {
        for (Runnable entry; (entry = entries.pollLast()) != null;) entry.run();
    }

    /** For a shared table: how to take back what was just added. Kept only while a mod is recording. */
    public static void undo(Runnable entry) {
        var open = OPEN.get();
        if (open != null) open.entries.addLast(entry);
    }

    /** Adds an entry under a free ID. Returns false, changing nothing, if the ID is taken. */
    public static <V> boolean add(Map<String, V> table, String id, V value) {
        if (table.putIfAbsent(id, value) != null) return false;
        undo(() -> table.remove(id, value));
        return true;
    }

    public static <V> void add(Collection<V> table, V value) {
        if (table.add(value)) undo(() -> table.remove(value));
    }

    /** A table that worlds may read while a mod comes or goes. Nothing is ever stored under null. */
    public static <V> Map<String, V> table() { return new Table<>(); }

    /** The same for a set of block IDs. */
    public static Set<String> names() { return new Table<Boolean>().keySet(Boolean.TRUE); }

    private static final class Table<V> extends ConcurrentHashMap<String, V> {
        @Override public V get(Object id) { return id == null ? null : super.get(id); }
        @Override public boolean containsKey(Object id) { return id != null && super.containsKey(id); }
    }
}
