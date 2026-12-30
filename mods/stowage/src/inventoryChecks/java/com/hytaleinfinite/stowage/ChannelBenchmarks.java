package com.hytaleinfinite.stowage;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** Optional standalone timing fixture. The normal inventory checks impose no wall-clock threshold. */
public final class ChannelBenchmarks {
    private static final int WARM = 20, PAID = 150, ROWS = 108;

    private static final class Definition extends Item {
        Definition(String name, int limit) { super(name); maxStack = limit; }
    }

    private static final class Clock extends ChannelFiles {
        private final long[] elapsed = new long[Stage.values().length];
        private Stage current;
        private long mark;
        private int writes;
        @Override void stage(Stage next) {
            long now = System.nanoTime();
            if (current != null) elapsed[current.ordinal()] += now - mark;
            if (next == Stage.WRITE) writes++;
            current = next;
            mark = now;
        }
        void clear() { Arrays.fill(elapsed, 0); writes = 0; }
        void report(PrintStream out) {
            if (writes != PAID) throw new AssertionError("Expected exactly one forced write per accepted edit");
            for (var step : Stage.values()) out.printf(Locale.ROOT, "%s %.3f ms  ", step, elapsed[step.ordinal()] / (1e6 * PAID));
            out.println();
        }
    }

    private static void require(boolean paid) {
        if (!paid) throw new AssertionError("Unpaid or incorrect benchmark transaction");
    }

    private static UUID create(String kind, UUID owner) {
        var code = new AtomicReference<String>();
        require(Channels.join(owner, kind, UUID.randomUUID(), null, value -> code.compareAndSet(null, value)).startsWith("Primary"));
        return Channels.Ticket.read(code.get()).id();
    }

    private static void fill(UUID id) {
        var old = Channels.get(id).tray();
        var next = old.clone();
        for (int i = 0; i < ROWS; i++) require(next.put(new ItemStack("Item_" + i, 100), false) == 100);
        require(Channels.replace(old, next));
    }

    private static void stats(PrintStream output, String name, long[] times) {
        Arrays.sort(times);
        double sum = Arrays.stream(times).sum() / 1e6;
        output.printf(Locale.ROOT, "%s total %.3f mean %.3f p50 %.3f p95 %.3f max %.3f ms%n",
            name, sum, sum / times.length, times[times.length / 2] / 1e6, times[times.length * 95 / 100] / 1e6, times[times.length - 1] / 1e6);
    }

    private static void run(PrintStream output, int accounts, Path root) throws IOException {
        var folder = Files.createTempDirectory(root, "paid-" + accounts + "-");
        var file = folder.resolve("Channels.bson");
        var clock = new Clock();
        var owner = UUID.randomUUID();
        Channels.open(file, (level, text, cause) -> { throw new AssertionError(text, cause); }, clock);
        var target = create(StoreKind.ECHO, owner);
        var staticIds = new UUID[accounts - 1];
        for (int i = 0; i < staticIds.length; i++) fill(staticIds[i] = create("Stowage_Cobalt_Chest", owner));
        Channels.close();
        Channels.open(file, (level, text, cause) -> { throw new AssertionError(text, cause); }, clock);
        require(Channels.get(target).tray().count(0) == 0);
        long size = Files.size(file), first = 0;
        var caller = new long[PAID];
        var includingLookup = new long[PAID];
        for (int edit = -WARM; edit < PAID; edit++) {
            if (edit == 0) clock.clear();
            long start = System.nanoTime();
            var old = Channels.get(target).tray();
            clock.stage(ChannelFiles.Stage.TRIAL);
            long requested = clock.mark;
            var next = old.clone();
            require(next.put(new ItemStack("Item_0"), false) == 1 && Channels.replace(old, next));
            clock.stage(null);
            if (edit == -WARM) first = clock.mark - requested;
            if (edit >= 0) {
                caller[edit] = clock.mark - requested;
                includingLookup[edit] = clock.mark - start;
            }
        }
        require(Channels.get(target).tray().count(0) == WARM + PAID);
        long bytes = Files.size(folder.resolve("Channels.bson.journal"));
        long stop = System.nanoTime();
        Channels.close();
        long closed = System.nanoTime() - stop;
        require(!Files.exists(folder.resolve("Channels.bson.journal")) && !Files.exists(folder.resolve("Channels.bson.session")));
        Channels.open(file);
        require(Channels.get(target).tray().quantity(new ItemStack("Item_0")) == WARM + PAID);
        for (var id : staticIds) {
            var view = Channels.get(id).tray();
            for (int i = 0; i < ROWS; i++) require(view.quantity(new ItemStack("Item_" + i)) == 100);
        }
        Channels.close();
        output.printf(Locale.ROOT, "%d accounts, %d paid, %d checkpoint bytes, %d journal bytes, first %.3f ms, close %.3f ms%n",
            accounts, PAID, size, bytes, first / 1e6, closed / 1e6);
        stats(output, "caller", caller);
        stats(output, "with lookup", includingLookup);
        clock.report(output);
        if (accounts == 64) sustained(output, file, clock, target);
        Files.delete(folder.resolve("Channels.bson.receipt"));
        Files.delete(file);
        Files.delete(folder);
    }

    private static void sustained(PrintStream out, Path file, Clock clock, UUID target) {
        Channels.open(file, (level, text, cause) -> { throw new AssertionError(text, cause); }, clock);
        var times = new long[1024];
        clock.clear();
        for (int i = 0; i < times.length; i++) {
            long start = System.nanoTime();
            var old = Channels.get(target).tray();
            var next = old.clone();
            require(next.put(new ItemStack("Item_0"), false) == 1 && Channels.replace(old, next));
            clock.stage(null);
            times[i] = clock.mark - start;
        }
        Channels.close();
        Channels.open(file);
        require(Channels.get(target).tray().quantity(new ItemStack("Item_0")) == WARM + PAID + times.length);
        Channels.close();
        require(clock.writes > 0 && clock.writes < times.length - 1);
        stats(out, "sustained with lookup, " + clock.writes + " rows and " + (times.length - clock.writes)
            + " full edits including first", times);
    }

    public static void main(String[] args) throws IOException {
        var output = System.out;
        Options.parse(new String[]{"--bare", "--disable-sentry"});
        var definitions = new HashMap<String, Item>();
        for (String id : StoreKind.blocks()) definitions.put(id, new Definition(id, 64));
        definitions.put(StoreKind.ECHO, new Definition(StoreKind.ECHO, 64));
        for (int i = 0; i < ROWS; i++) definitions.put("Item_" + i, new Definition("Item_" + i, 100));
        var bus = new EventBus(false);
        var builder = new HytaleAssetStore.Builder<>(String.class, Item.class, new DefaultAssetMap<>(definitions))
            .setPath("Item/Items").setCodec(Item.CODEC).setKeyFunction(Item::getId);
        AssetRegistry.register(new HytaleAssetStore<>(builder) {
            @Override protected EventBus getEventBus() { return bus; }
        });
        ItemMetadataValidation.registerCodec(Packed.DATA);
        try {
            var root = Files.createTempDirectory("stowage-timings-");
            for (int size : new int[]{1, 16, 64}) run(output, size, root);
            Files.delete(root);
        } catch (RuntimeException | Error | IOException failed) {
            failed.printStackTrace(output);
            throw failed;
        } finally {
            Channels.close();
            bus.shutdown();
        }
    }
}
