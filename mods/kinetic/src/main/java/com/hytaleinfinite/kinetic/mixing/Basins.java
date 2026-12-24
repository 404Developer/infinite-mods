package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Presses;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Basins, each tick: each takes in what's dropped into it, pours what's been made out of its spout,
 * turns its spout toward a belt or depot a block lower beside it, if there's one, and shows what it
 * holds; and it puts up posts under a machine over it, as a depot does.
 */
public final class Basins {
    /** The state of a basin with a machine over it: with posts that hold the machine up. */
    public static final String POSTS = "Posts";
    /** The start of the state of a basin with its spout out, then the way it points: Spout_North, say. */
    public static final String SPOUT = "Spout_";
    /** How often each basin looks for things dropped into it, in ticks. They take turns. */
    static final int LOOK_EVERY = 5;
    /** The ways a spout can point, in the order they're tried. */
    private static final Direction[] WAYS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    private static ComponentType<ChunkStore, Basin> type;

    private final BlockTracker basins;

    public static void setup(@Nonnull ComponentType<ChunkStore, Basin> component) {
        FluidLookup.registerComponent(component);
        IdleStock.register(component, true, basin -> !basin.hasInputs() && basin.isPoured()
            && basin.fluids.amount() == 0 && basin.spout() == null && basin.turn == 0, "Kinetic_Basin");
        SignalInputs.register("Kinetic_Basin");
        SignalInputs.register("Kinetic_Mixer");
        SignalInputs.register("Kinetic_Press");
    }

    /** Either machine can be stopped at its drive or at the basin below it. */
    public static boolean paused(World world, int x, int y, int z) {
        return SignalInputs.level(world, x, y, z) > 0 || SignalInputs.level(world, x, y + 2, z) > 0;
    }

    public Basins(@Nonnull ComponentType<ChunkStore, Basin> componentType, @Nonnull BlockTracker basins) {
        type = componentType;
        this.basins = basins;
    }

    /** The basin at a block, or null if there's none. */
    @Nullable
    public static Basin at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        long[] positions = basins.positions(world);
        DISPLAYS.keep(world, positions);
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Basin basin = at(world, x, y, z);
            if (basin == null) {
                continue;
            }
            boolean manual = basin.route.dy == 0;
            Direction spout = manual ? basin.route : basin.route == Direction.DOWN ? null : spoutWay(world, x, y, z);
            // A temporarily obstructed manual outlet still owns its queue, but retracts visually.
            var selected = spout;
            if (manual && !Blocks.isClear(Blocks.type(world, x + spout.dx, y, z + spout.dz))) spout = null;
            ItemPort into = spout == null ? null : ItemLookup.find(world, x + spout.dx, y - 1, z + spout.dz, spout.opposite());
            List<FluidPort> targets = spout != null && basin.fluids.amount() > 0 && (manual || at(world, x + spout.dx, y - 1, z + spout.dz) != null)
                ? FluidLookup.findAll(world, x + spout.dx, y - 1, z + spout.dz, spout.opposite()) : List.of();
            boolean changed = basin.deliver(selected, into, targets);
            if (Math.floorMod(tick + (pos ^ (pos >>> 32)), LOOK_EVERY) == 0) {
                Vector3d min = new Vector3d(x + 0.1, y + Basin.FLOOR, z + 0.1);
                changed |= DroppedItems.collect(world, min, new Vector3d(x + 0.9, y + 1.3, z + 0.9), basin.port(null)) > 0;
            }
            // Routing uses a world face. The rendered spout rotates with the rest of the model.
            Direction local = spout == null ? null : spout.toLocal(Blocks.rotation(world, x, y, z));
            Blocks.setState(world, x, y, z, state(isUnderMachine(world, x, y, z), local));
            DISPLAYS.show(world, pos, basin.look(x, y, z));
            if (basin.fluids.amount() > 0 && Math.floorMod(tick + pos, Math.max(1, world.getTps() / 4)) == 0) {
                BasinSurface.show(world, x, y, z, basin);
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    /** Wrench a side to select it, or the top for storage. Repeat the same choice for automatic routing. */
    public static boolean route(World world, int x, int y, int z, Direction face) {
        if (!world.isInThread() || face == null) return false;
        Basin basin = at(world, x, y, z);
        if (basin == null) return false;
        Direction selected = face.dy == 0 ? face : Direction.DOWN;
        basin.route = basin.route == selected ? Direction.UP : selected;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** Apply a saved choice exactly. Wrenching the same face twice has different semantics. */
    public static boolean configure(World world, int x, int y, int z, Direction outlet, @Nullable ItemStack sample) {
        if (!world.isInThread() || outlet == null) return false;
        var basin = at(world, x, y, z);
        if (basin == null || !basin.filter(sample)) return false;
        basin.route = outlet;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    static String faceName(Direction side) {
        return switch (side) {
            case NORTH -> "North";
            case EAST -> "East";
            case SOUTH -> "South";
            case WEST -> "West";
            case UP -> "Up";
            case DOWN -> "Down";
        };
    }

    /** The state that shows a basin with posts or without, and its spout out that way or none. */
    @Nonnull
    static String state(boolean posts, @Nullable Direction spout) {
        String out = spout == null ? "" : SPOUT + faceName(spout);
        if (posts) {
            return out.isEmpty() ? POSTS : POSTS + "_" + out;
        }
        return out.isEmpty() ? Blocks.DEFAULT_STATE : out;
    }

    /**
     * Which way a basin's spout points: toward the first belt or depot a block lower beside it,
     * with nothing in the way; or null, if there's none.
     */
    @Nullable
    static Direction spoutWay(@Nonnull World world, int x, int y, int z) {
        for (Direction way : WAYS) {
            int bx = x + way.dx;
            int bz = z + way.dz;
            if (!Blocks.isClear(Blocks.type(world, bx, y, bz))) continue;
            var gate = BeltGate.at(world, bx, y - 1, bz);
            if (at(world, bx, y - 1, bz) != null || Depots.at(world, bx, y - 1, bz) != null
                    || Belts.port(world, bx, y - 1, bz, way.opposite()) != null
                    || gate != null && gate.funnel() && ItemLookup.find(world, bx, y - 1, bz, way.opposite()) != null) {
                return way;
            }
        }
        return null;
    }

    /** Whether a machine that works from above stands over this block, with nothing between them. */
    private static boolean isUnderMachine(World world, int x, int y, int z) {
        KineticBlock over = KineticBlock.of(Blocks.type(world, x, y + 2, z));
        return over != null && over.overhead() && Blocks.isClear(Blocks.type(world, x, y + 1, z));
    }

    /** Deposit a stack, exchange one container or collect all solid items with an empty hand. */
    public static int use(@Nonnull World world, int x, int y, int z, @Nullable ItemStack held, @Nonnull List<ItemStack> taken) {
        Basin basin = at(world, x, y, z);
        if (basin == null) {
            return 0;
        }
        int put = use(basin, held, taken);
        if (put > 0 || !taken.isEmpty()) BlockEntities.markChanged(world, x, y, z);
        return put;
    }

    static int use(Basin basin, @Nullable ItemStack held, List<ItemStack> taken) {
        int put = 0;
        if (ItemStack.isEmpty(held)) {
            taken.addAll(basin.takeAll());
        } else if ("Kinetic_Basin_Sponge".equals(held.getItemId())) {
            if (basin.fluids.wipe()) {
                taken.add(new ItemStack("Kinetic_Soaked_Sponge"));
                put = 1;
            }
        } else if (LiquidMeasure.empty(held) || LiquidMeasure.drain(held) != null) {
            ItemStack result = basin.fluids.exchange(held);
            if (result != null) {
                taken.add(result);
                put = 1;
            }
        } else {
            put = basin.insert(held, false);
        }
        return put;
    }

    /** Choose a product without surrendering the sample. An empty hand clears the choice. */
    public static boolean filter(World world, int x, int y, int z, @Nullable ItemStack sample) {
        Basin basin = at(world, x, y, z);
        if (basin == null) {
            return false;
        }
        if (!basin.filter(sample)) return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** What's seen in the basin at a block, in its places: null for nothing in one. */
    @Nonnull
    public static List<ItemStack> shown(@Nonnull World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    /** What the probe says of a basin. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Basin basin = at(world, x, y, z);
        if (basin == null) {
            return;
        }
        basin.inspect(lines, Blocks.rotation(world, x, y, z));
        Burner.Heat heat = Burners.heat(world, x, y - 1, z);
        if (heat != Burner.Heat.COLD) {
            lines.add(heat == Burner.Heat.HOT ? "Heated fiercely from below" : "Heated from below");
        }
        if (Mixers.at(world, x, y + 2, z) != null) {
            Mixers.inspect(world, x, y + 2, z, lines);
        } else if (Presses.at(world, x, y + 2, z) != null) {
            Presses.inspect(world, x, y + 2, z, lines);
        } else if (SignalInputs.level(world, x, y, z) > 0) {
            lines.add("Paused by signal");
        }
    }
}
