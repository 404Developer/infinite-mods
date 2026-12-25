package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * An open fence gate reaches into the next cell. Any gate that rides along, or whose leaf is in the way,
 * shuts for the length of a stroke and swings open again afterwards, to the other side if it has to.
 */
final class PistonGates {
    private record Gate(long pos, String state, boolean rides) {}

    private final List<Gate> gates = new ArrayList<>();

    private PistonGates() {}

    /** Whether this cell only holds the leaf of an open gate that stands beside it. */
    static boolean leaf(World world, long pos) {
        long origin = Blocks.origin(world, x(pos), y(pos), z(pos));
        return origin != pos && ajar(world, origin);
    }

    /** An open gate with its leaf in the next cell. */
    static boolean ajar(World world, long pos) {
        return GameFixtures.hatch(Pistons.block(world, pos)) && Blocks.state(world, x(pos), y(pos), z(pos)).startsWith("OpenDoor")
            && Blocks.spaces(world, x(pos), y(pos), z(pos)).length > 1;
    }

    /** Shut every gate this stroke touches. The tip is the cell of the piston's own head, if it comes out. */
    static PistonGates shut(World world, PistonLoad load, Direction travel, @Nullable Long tip) {
        var result = new PistonGates();
        var seen = new LongOpenHashSet();
        if (tip != null) result.shut(world, tip, load, seen);
        for (long pos : load.blocks()) {
            result.shut(world, pos, load, seen);
            result.shut(world, offset(pos, travel), load, seen);
        }
        return result;
    }

    private void shut(World world, long cell, PistonLoad load, LongOpenHashSet seen) {
        long pos = Blocks.origin(world, x(cell), y(cell), z(cell));
        if (!seen.add(pos) || !ajar(world, pos)) return;
        String state = Blocks.state(world, x(pos), y(pos), z(pos));
        if (Blocks.fitState(world, x(pos), y(pos), z(pos), state.replace("Open", "Close"))) {
            gates.add(new Gate(pos, state, load.contains(pos)));
        }
    }

    /**
     * Those that stayed go first and the ones that rode along second, each the way it stood. Whichever finds
     * its side taken then tries the other. A space that two of them want goes to neither, so that the order
     * of the blocks never shows.
     */
    void open(World world, @Nullable Direction moved) {
        var taken = new ArrayList<Gate>();
        for (boolean rides : new boolean[] {false, true}) {
            for (var gate : gates) {
                if (gate.rides != rides) continue;
                long pos = rides && moved != null ? offset(gate.pos, moved) : gate.pos;
                if (!GameFixtures.hatch(Pistons.block(world, pos))) continue;
                if (GameFixtures.room(world, x(pos), y(pos), z(pos), gate.state)) {
                    Blocks.fitState(world, x(pos), y(pos), z(pos), gate.state);
                } else {
                    taken.add(new Gate(pos, gate.state.endsWith("In") ? "OpenDoorOut" : "OpenDoorIn", rides));
                }
            }
        }
        taken.removeIf(gate -> !GameFixtures.room(world, x(gate.pos), y(gate.pos), z(gate.pos), gate.state));
        var wanted = new Long2IntOpenHashMap();
        for (var gate : taken) for (long space : spaces(world, gate)) wanted.addTo(space, 1);
        for (var gate : taken) {
            boolean alone = true;
            for (long space : spaces(world, gate)) alone &= wanted.get(space) == 1;
            if (alone) Blocks.fitState(world, x(gate.pos), y(gate.pos), z(gate.pos), gate.state);
        }
        gates.clear();
    }

    private static long[] spaces(World world, Gate gate) {
        return Blocks.spaces(world, gate.pos, Pistons.block(world, gate.pos).getBlockForState(gate.state));
    }
}
