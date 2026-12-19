package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.Bits;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Each tick: every millstone grinds as fast as it turns, and takes in what has been dropped on top of it. */
public final class Millstones {
    /** How often each millstone looks for items dropped on it, in ticks. They take turns. */
    static final int LOOK_EVERY = 5;

    private static ComponentType<ChunkStore, Millstone> type;

    private final BlockTracker millstones;

    public Millstones(@Nonnull ComponentType<ChunkStore, Millstone> componentType, @Nonnull BlockTracker millstones) {
        type = componentType;
        this.millstones = millstones;
    }

    /** The millstone at a block, or null if there's none. */
    @Nullable
    public static Millstone at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        long[] positions = millstones.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        float seconds = 1f / Math.max(1, world.getTps());
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Millstone millstone = at(world, x, y, z);
            if (millstone == null) {
                continue;
            }
            boolean changed = SignalInputs.level(world, x, y, z) == 0
                && millstone.grind(Math.abs(networks.speed(x, y, z)), seconds);
            if (changed) {
                KineticSounds.of(world).working(x, y, z);
                ItemStack grain = millstone.input();
                if (!ItemStack.isEmpty(grain) && Math.floorMod(tick + pos, 6) == 0) {
                    Bits.spawn(world, "Kinetic_Crushing_Item", new Vector3d(x + .5, y + .95, z + .5), grain);
                }
            }
            if (Math.floorMod(tick + (pos ^ (pos >>> 32)), LOOK_EVERY) == 0 && millstone.hasRoom()) {
                changed |= DroppedItems.collect(world, new Vector3d(x, y + 0.6, z), new Vector3d(x + 1, y + 1.3, z + 1), millstone.port(null)) > 0;
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    /**
     * Uses the millstone at a block, holding {@code held}: puts in as much of it as fits, if it's
     * something to grind, and returns how many that was. Otherwise it takes out what has been
     * ground, or if that's nothing, what hasn't been, adding it to {@code taken}.
     */
    public static int use(@Nonnull World world, int x, int y, int z, @Nullable ItemStack held, @Nonnull List<ItemStack> taken) {
        Millstone millstone = at(world, x, y, z);
        if (millstone == null) {
            return 0;
        }
        int put = use(millstone, held, taken);
        if (put > 0 || !taken.isEmpty()) BlockEntities.markChanged(world, x, y, z);
        return put;
    }

    static int use(Millstone millstone, @Nullable ItemStack held, List<ItemStack> taken) {
        boolean grinds = millstone.grinds(held);
        int put = grinds ? millstone.port(null).insert(held, false) : 0;
        if (put == 0) {
            taken.addAll(millstone.takeAll(!grinds));
        }
        return put;
    }

    public static boolean filter(World world, int x, int y, int z, @Nullable ItemStack sample) {
        if (!world.isInThread()) return false;
        Millstone mill = at(world, x, y, z);
        if (mill == null || !mill.select(sample)) return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** What the probe says of a millstone. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Millstone millstone = at(world, x, y, z);
        if (millstone != null) {
            boolean paused = SignalInputs.level(world, x, y, z) > 0;
            if (paused) lines.add("Mill paused by signal");
            millstone.inspect(lines, paused ? 0 : Math.abs(KineticNetworks.of(world).speed(x, y, z)));
        }
    }
}
