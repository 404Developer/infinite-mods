package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * A machine can listen for a control signal without requiring a particular wiring mod.
 * Levels are published together before the machines run. Zero is off. Signals carry no energy.
 */
public final class SignalInputs {
    public static final int MAX = 15;

    @FunctionalInterface
    public interface Receiver {
        /** On the world thread, after every input for this step has settled. */
        void changed(World world, int x, int y, int z, int previous, int level);
    }

    /** An upright two-cell receiver shares one reading. Only its own loaded upper filler may contribute. */
    public record Tall(Receiver base) implements Receiver {
        @Override public void changed(World world, int x, int y, int z, int previous, int level) {
            base.changed(world, x, y, z, previous, level);
        }

        public boolean hasTop(World world, long origin) {
            int x = BlockPos.x(origin), y = BlockPos.y(origin), z = BlockPos.z(origin);
            return receiver(Blocks.type(world, x, y, z)) == this
                && receiver(Blocks.type(world, x, y + 1, z)) == this
                && Blocks.origin(world, x, y + 1, z) == origin;
        }
    }

    /**
     * A receiver that fills several spaces, such as a door. It takes a signal at each space it fills
     * in its default state, so opening it doesn't change what powers it.
     */
    public record Filling(Receiver base) implements Receiver {
        @Override public void changed(World world, int x, int y, int z, int previous, int level) {
            base.changed(world, x, y, z, previous, level);
        }

        public long[] spaces(World world, long origin) {
            var type = Blocks.type(world, BlockPos.x(origin), BlockPos.y(origin), BlockPos.z(origin));
            return Blocks.spaces(world, origin, Blocks.withoutState(type));
        }
    }

    /** A control reads its own ports on the next sample. Its model points along local +Z. */
    public record Directional(boolean includeSides) implements Receiver {
        public boolean accepts(Direction front, Direction face) {
            return face == front.opposite() || includeSides && face.dy == 0 && face.axis() != front.axis();
        }

        @Override
        public void changed(World world, int x, int y, int z, int previous, int level) {}
    }

    /** The wiring mod owns propagation and stores the settled inputs. */
    public interface Driver {
        void tick(World world);
        int input(World world, long pos);

        /** False while a registered receiver is still waiting for its first settled input. */
        default boolean sampled(World world, long pos) { return true; }

        /** Drivers without a channel layer read zero. */
        default int bundled(World world, long pos, Direction face) { return 0; }

        /** Older drivers have no separate face readings. */
        default int input(World world, long pos, Direction face) { return 0; }
    }

    private static final Map<String, Receiver> RECEIVERS = Registrations.table();
    private static volatile Driver driver;
    private static DirectSignals local;

    private SignalInputs() {}

    /** Register by the base block ID so animated states keep the same input. */
    public static void register(String block, Receiver receiver) {
        if (!Registrations.add(RECEIVERS, block, receiver)) {
            throw new IllegalArgumentException("Signal input already registered for " + block);
        }
    }

    /** A machine that reads its input on its own tick. */
    public static void register(String block) {
        register(block, (world, x, y, z, before, after) -> {});
    }

    /** Accept the rear input and optionally both horizontal sides. The front is reserved for output. */
    public static void registerDirectional(String block, boolean includeSides) {
        register(block, new Directional(includeSides));
    }

    /** A dedicated driver takes over the signal clock before any worlds start. */
    public static synchronized void install(Driver wiring) {
        if (driver != null && !direct() && !(driver instanceof Away)) {
            throw new IllegalStateException("A signal driver is already installed");
        }
        driver = wiring;
        Registrations.undo(() -> {
            synchronized (SignalInputs.class) {
                if (driver == wiring) driver = new Away(wiring, System.nanoTime());
            }
        });
    }

    /**
     * The wiring mod has just gone, most likely for a reload. Machines keep their last inputs for a
     * moment, so a powered latch isn't released and set again. Then they read their own neighbours.
     */
    private record Away(Driver wiring, long since) implements Driver {
        private static final long PATIENCE = 5_000_000_000L;

        @Override public void tick(World world) {
            if (System.nanoTime() - since <= PATIENCE) return;
            synchronized (SignalInputs.class) {
                if (driver != this) return;
                local.takeOver();
                driver = local;
            }
        }
        @Override public int input(World world, long pos) { return wiring.input(world, pos); }
        @Override public boolean sampled(World world, long pos) { return wiring.sampled(world, pos); }
        @Override public int bundled(World world, long pos, Direction face) { return wiring.bundled(world, pos, face); }
        @Override public int input(World world, long pos, Direction face) { return wiring.input(world, pos, face); }
    }

    private static final WorldCache<String[]> LEFT = new WorldCache<>();

    /** A wiring mod leaves its unsaved notes on a world to its next copy, in plain text as its classes won't last. */
    public static void leave(World world, String[] notes) { LEFT.put(world, notes); }

    /** The notes left by a copy of the wiring mod that was unloaded from this running world, once. */
    @Nullable public static String[] takeOver(World world) { return LEFT.remove(world); }

    static boolean direct() { return driver instanceof DirectSignals; }

    /** Standalone meters can update their displays themselves when no wiring mod is sampling them. */
    public static boolean hasDriver() {
        return driver != null;
    }

    /** A zero before the initial sample is unknown, not a falling edge. */
    public static boolean sampled(World world, long pos) {
        return driver == null || driver.sampled(world, pos);
    }

    /** Last settled mask on a bundle connected to this face. */
    public static int bundled(World world, long pos, Direction face) {
        return driver == null ? 0 : driver.bundled(world, pos, face) & 0xffff;
    }

    /** Strongest accepted input at a machine, zero without wiring. Call from the world's thread. */
    public static int level(World world, int x, int y, int z) {
        return driver == null ? 0 : driver.input(world, BlockPos.pack(x, y, z));
    }

    /** Last settled input from the neighbour in this world direction. Unused faces read zero. */
    public static int level(World world, int x, int y, int z, Direction face) {
        return driver == null ? 0 : driver.input(world, BlockPos.pack(x, y, z), face);
    }

    @Nullable
    public static Receiver receiver(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? null : RECEIVERS.get(base.getId());
    }

    public static void setup(JavaPlugin plugin) {
        if (driver == null) {
            local = new DirectSignals();
            plugin.getChunkStoreRegistry().registerSystem(local);
            driver = local;
        }
    }

    /** The API starts the signal clock before the drive, energy and machine ticks. */
    public static void start() {
        WorldTicks.register(world -> {
            if (driver != null) {
                driver.tick(world);
            }
        });
        Inspector.register((world, x, y, z, lines) -> {
            if (driver != null && receiver(Blocks.type(world, x, y, z)) != null) {
                lines.add("Signal input: " + level(world, x, y, z) + " / " + MAX);
            }
        });
    }
}
