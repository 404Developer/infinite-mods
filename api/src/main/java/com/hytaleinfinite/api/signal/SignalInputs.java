package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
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

    /** The wiring mod owns propagation and stores the settled inputs. */
    public interface Driver {
        void tick(World world);
        int input(World world, long pos);
    }

    private static final Map<String, Receiver> RECEIVERS = new HashMap<>();
    private static Driver driver;

    private SignalInputs() {}

    /** Register by the base block ID so animated states keep the same input. */
    public static void register(String block, Receiver receiver) {
        if (RECEIVERS.putIfAbsent(block, receiver) != null) {
            throw new IllegalArgumentException("Signal input already registered for " + block);
        }
    }

    /** A machine that reads its input on its own tick. */
    public static void register(String block) {
        register(block, (world, x, y, z, before, after) -> {});
    }

    public static void install(Driver wiring) {
        if (driver != null) {
            throw new IllegalStateException("A signal driver is already installed");
        }
        driver = wiring;
    }

    /** Standalone meters can update their displays themselves when no wiring mod is sampling them. */
    public static boolean hasDriver() {
        return driver != null;
    }

    /** Strength at a machine, zero without wiring. Call from the world's thread. */
    public static int level(World world, int x, int y, int z) {
        return driver == null ? 0 : driver.input(world, BlockPos.pack(x, y, z));
    }

    @Nullable
    public static Receiver receiver(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? null : RECEIVERS.get(base.getId());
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
