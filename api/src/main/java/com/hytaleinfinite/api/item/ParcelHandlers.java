package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Optional per-block rules for freight. Register against the base block ID during plugin setup.
 * Ordinary inventories use their item ports and {@link ItemPort#storageBase(long)}.
 */
public final class ParcelHandlers {
    private static final ConcurrentMap<String, Receiver> RECEIVERS = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Storage> STORES = new ConcurrentHashMap<>();

    private ParcelHandlers() {}

    /** The product is empty for ordinary cargo. Contents have already passed manifest validation. */
    public record Delivery(@Nonnull String destination, @Nonnull String product, @Nonnull List<ItemStack> contents,
                           @Nonnull List<String> pattern) {
        public Delivery(String destination, String product, List<ItemStack> contents) {
            this(destination, product, contents, List.of());
        }

        public Delivery {
            contents = List.copyOf(contents);
            pattern = List.copyOf(pattern);
        }
    }

    /**
     * Runs on the recipient's world thread. The face points back toward the sending machine.
     * A simulation must leave the world unchanged. Recheck all slots on commit. Return true only
     * for the entire load, or false without taking anything. A refusal keeps the shipment sealed.
     * The receiver is responsible for marking changes to its own blocks.
     */
    @FunctionalInterface
    public interface Receiver {
        boolean receive(@Nonnull World world, long pos, @Nonnull Direction face,
                        @Nonnull Delivery delivery, boolean simulate);
    }

    /**
     * Return the same live object for every access point of one shared inventory. Keys are
     * compared by reference during a stock read. A null result uses the ordinary storage base.
     */
    @FunctionalInterface
    public interface Storage {
        @Nullable Object identity(@Nonnull World world, long pos);
    }

    /** Close during plugin shutdown to release this registration. */
    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    @Nonnull
    public static Registration registerReceiver(@Nonnull String block, @Nonnull Receiver handler) {
        return register(RECEIVERS, block, handler);
    }

    @Nonnull
    public static Registration registerStorage(@Nonnull String block, @Nonnull Storage handler) {
        return register(STORES, block, handler);
    }

    private static <T> Registration register(ConcurrentMap<String, T> registry, String block, T handler) {
        if (block.isBlank()) throw new IllegalArgumentException("Missing block ID");
        if (registry.putIfAbsent(block, Objects.requireNonNull(handler)) != null)
            throw new IllegalStateException("Freight rule already registered for " + block);
        var active = new AtomicBoolean(true);
        return () -> {
            if (active.getAndSet(false)) registry.remove(block, handler);
        };
    }

    @Nullable
    private static <T> T lookup(World world, long pos, ConcurrentMap<String, T> registry) {
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return block == null ? null : registry.get(block.getId());
    }

    /** A registered receiver replaces ordinary slot insertion for this block. */
    @Nullable
    public static Receiver receiver(@Nonnull World world, long pos) {
        return lookup(world, pos, RECEIVERS);
    }

    @Nullable
    public static Object identity(@Nonnull World world, long pos) {
        var rule = lookup(world, pos, STORES);
        return rule == null ? null : rule.identity(world, pos);
    }
}
