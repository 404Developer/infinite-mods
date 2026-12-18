package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.PistonLoad.Stop;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Signal-driven pistons. Each world plans from one settled input sample and one view of the terrain. */
public final class Pistons {
    public static final String NORMAL = "Signals_Piston";
    public static final String STICKY = "Signals_Sticky_Piston";
    public static final String HEAD = "Signals_Piston_Head";
    public static final String STICKY_HEAD = "Signals_Sticky_Piston_Head";
    public static final String BONDING = "Signals_Bonding_Block";
    public static final String RESIN = "Signals_Resin_Block";
    static final String EXTENDED = "Extended";
    static final String RETRACTED = "Retracted";
    private static BlockTracker tracker;
    private static final Map<World, Pistons> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());
    private long sampled;

    private Pistons() {}

    static void setup(JavaPlugin plugin) {
        SignalPiston.type = plugin.getChunkStoreRegistry().registerComponent(
            SignalPiston.class, "InfiniteSignalPiston", SignalPiston.CODEC);
        tracker = new BlockTracker(SignalPiston.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        for (String id : List.of(NORMAL, STICKY)) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> kind == SignalReadings.Kind.ACTIVITY
                ? new SignalReadings.Reading(kind, EXTENDED.equals(Blocks.state(world, x, y, z)) ? 1 : 0, 1) : null);
        }
        Inspector.register(Pistons::inspect);
        WrenchInteraction.register(PistonPlacement::wrench);
    }

    static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new PistonPlacement());
        WorldTicks.register(Pistons::step);
    }

    static boolean base(String id) { return NORMAL.equals(id) || STICKY.equals(id); }
    static boolean head(String id) { return HEAD.equals(id) || STICKY_HEAD.equals(id); }

    static String id(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? "" : base.getId();
    }

    private static boolean inBounds(World world, long pos) {
        return y(pos) >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x(pos)),
            ChunkUtil.chunkCoordinate(y(pos)), ChunkUtil.chunkCoordinate(z(pos)));
    }

    @Nullable
    static BlockType block(World world, long pos) {
        return inBounds(world, pos) ? Blocks.type(world, x(pos), y(pos), z(pos)) : null;
    }

    /** An input disappearing across a chunk boundary need not be a falling edge. */
    private static boolean loadedInputs(World world, long pos, Direction front) {
        for (Direction side : Direction.ALL) {
            long next = offset(pos, side);
            if (side != front && inBounds(world, next) && Blocks.section(world, x(next), y(next), z(next)) == null) {
                return false;
            }
        }
        return true;
    }

    static Direction facing(World world, long pos) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        return Direction.of(Blocks.rotate(rotation, 0, 1, 0));
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    /** The plate itself cannot drive its own base, including through a newly pushed conductor. */
    private static int input(World world, long pos, Direction front) {
        int strongest = SignalInputs.level(world, x(pos), y(pos), z(pos));
        if (strongest == 0 || SignalInputs.level(world, x(pos), y(pos), z(pos), front) < strongest) {
            return strongest;
        }
        int level = 0;
        for (Direction face : Direction.ALL) {
            if (face != front) {
                level = Math.max(level, SignalInputs.level(world, x(pos), y(pos), z(pos), face));
            }
        }
        return level;
    }

    /** Process each settled sample once, including multiple signal steps in a slow world tick. */
    static void step(World world) {
        Pistons clock = WORLDS.computeIfAbsent(world, ignored -> new Pistons());
        long now = SignalNetwork.of(world).stepCount();
        while (clock.sampled < now) {
            clock.sampled++;
            advance(world);
        }
    }

    private static void advance(World world) {
        long[] positions = tracker.positions(world);
        if (positions.length == 0) {
            return;
        }
        Arrays.sort(positions);
        List<PistonStroke> moves = new ArrayList<>();
        for (long pos : positions) {
            String id = id(block(world, pos));
            if (head(id)) {
                checkOwner(world, pos, id);
            } else if (base(id)) {
                plan(world, pos, STICKY.equals(id), moves);
            }
        }
        if (!moves.isEmpty()) {
            // Stable position order breaks ties, independently of placement and reload order.
            LongOpenHashSet used = new LongOpenHashSet();
            for (PistonStroke stroke : moves) {
                stroke.commit(world, used);
            }
        }
    }

    private static void checkOwner(World world, long tip, String head) {
        Direction front = facing(world, tip);
        long pos = offset(tip, front.opposite());
        if (block(world, pos) == null) {
            return; // An unloaded owner may still be holding this head.
        }
        String expected = STICKY_HEAD.equals(head) ? STICKY : NORMAL;
        if (!PistonStroke.matches(world, pos, expected, front)
                || !EXTENDED.equals(Blocks.state(world, x(pos), y(pos), z(pos)))) {
            PistonStroke.removeHead(world, tip, head, front);
        }
    }

    private static void plan(World world, long pos, boolean sticky, List<PistonStroke> moves) {
        SignalPiston piston = SignalPiston.at(world, x(pos), y(pos), z(pos));
        if (piston == null) {
            return;
        }
        Direction front = facing(world, pos);
        boolean powered = input(world, pos, front) > 0;
        boolean extended = EXTENDED.equals(Blocks.state(world, x(pos), y(pos), z(pos)));
        String head = sticky ? STICKY_HEAD : HEAD;
        long tip = offset(pos, front);
        if (extended) {
            if (block(world, tip) == null) {
                return;
            }
            if (!PistonStroke.matches(world, tip, head, front)) {
                // A removed head must never pull the replacement block or push through it again.
                if (Blocks.setState(world, x(pos), y(pos), z(pos), RETRACTED)) {
                    piston.lostHead(powered);
                    changed(world, pos);
                }
                return;
            }
        }
        if (!powered && (extended || piston.detached()) && !loadedInputs(world, pos, front)) {
            piston.stop = Stop.UNLOADED;
            return;
        }
        if (piston.advance(extended, powered)) {
            changed(world, pos);
        }
        if (piston.remaining() > 0 || piston.detached()) {
            return;
        }
        if (extended == (powered || piston.queued())) {
            piston.retry = 0;
            if (piston.stop != Stop.LEFT) {
                piston.stop = Stop.NONE;
            }
            return;
        }
        if (piston.retry > 0 && --piston.retry > 0) {
            return;
        }
        boolean pull = extended && sticky && piston.gripping();
        PistonLoad load = !extended || pull
            ? PistonLoad.find(pos, front, pull, p -> PistonLoad.read(world, p)) : PistonLoad.EMPTY;
        if (load.stop() == Stop.UNLOADED || !extended && load.stop() != Stop.NONE) {
            if (piston.queued()) {
                changed(world, pos);
            }
            piston.stop(load.stop());
            return;
        }
        moves.add(new PistonStroke(pos, front, head, !extended, powered, piston, load));
    }

    static boolean idle(World world, long pos) {
        var piston = SignalPiston.at(world, x(pos), y(pos), z(pos));
        return piston != null && base(id(block(world, pos))) && piston.remaining() == 0 && !piston.detached()
            && !piston.queued() && !EXTENDED.equals(Blocks.state(world, x(pos), y(pos), z(pos)))
            && input(world, pos, facing(world, pos)) == 0;
    }

    /** Aim an idle piston at a selected world face without replacing its block entity. */
    public static boolean aim(World world, int x, int y, int z, Direction face) {
        long pos = pack(x, y, z);
        if (!idle(world, pos)) return false;
        if (facing(world, pos) != face && !PistonStroke.turn(world, pos, face)) {
            return false;
        }
        SignalNetwork.of(world).changed(pos);
        changed(world, pos);
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = pack(x, y, z);
        String id = id(block(world, pos));
        if (BONDING.equals(id) || RESIN.equals(id)) {
            lines.add("Moves with adjacent terrain · releases " + (BONDING.equals(id) ? "Resin" : "Bonding") + " Blocks");
            return;
        }
        if (head(id)) {
            lines.add("Piston head · turn the base when retracted");
            pos = offset(pos, facing(world, pos).opposite());
            id = id(block(world, pos));
        }
        if (!base(id)) {
            return;
        }
        SignalPiston piston = SignalPiston.at(world, x(pos), y(pos), z(pos));
        if (piston == null) {
            return;
        }
        Direction front = facing(world, pos);
        boolean out = EXTENDED.equals(Blocks.state(world, x(pos), y(pos), z(pos)));
        lines.add((STICKY.equals(id) ? "Sticky piston" : "Piston") + " · " + front.name().toLowerCase(Locale.ROOT)
            + " · " + (out ? "Extended" : "Retracted"));
        lines.add("Drive " + input(world, pos, front) + " / 15 · supply the back or sides");
        if (piston.detached()) {
            lines.add("Head removed · switch power off to reset");
        } else if (piston.stop != Stop.NONE) {
            lines.add(piston.stop.hint);
        } else {
            lines.add("Last stroke · " + piston.lastMoved() + " / " + PistonLoad.LIMIT + " blocks");
            if (STICKY.equals(id)) {
                lines.add(out && piston.gripping() ? "Ready to pull" : "Pulse gate pushes only · hold power to pull back");
            }
        }
    }
}
