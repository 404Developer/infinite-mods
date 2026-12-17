package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.Chutes.Adjustment;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

import static com.hytaleinfinite.api.world.Direction.DOWN;

/** A possible connection, always expressed from the upper chute, even when wrenching the lower one. */
record ChuteSlope(int x, int y, int z, Chute upper, Direction outlet, int drop) {
    /** The saved drop is part of the address. Never replace a missing mouth with one at a different height. */
    static boolean connected(World world, int x, int y, int z, Direction outlet, int drop) {
        int rx = x + outlet.dx;
        int rz = z + outlet.dz;
        for (int h = 0; h < drop; h++) {
            if (!Blocks.isClear(Blocks.type(world, rx, y - h, rz))) {
                return false;
            }
        }
        return Chutes.at(world, rx, y - drop, rz) != null;
    }

    private boolean selected() {
        return upper.outlet() == outlet && upper.drop() == drop;
    }

    private static List<ChuteSlope> neighbours(World world, int x, int y, int z, Chute here) {
        var options = new ArrayList<ChuteSlope>();
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) {
                continue;
            }
            int nx = x + d.dx;
            int nz = z + d.dz;
            for (int drop = 1; drop <= 2; drop++) {
                if (Chutes.at(world, nx, y - drop, nz) != null) {
                    options.add(new ChuteSlope(x, y, z, here, d, drop));
                }
                Chute above = Chutes.at(world, nx, y + drop, nz);
                if (above != null) {
                    options.add(new ChuteSlope(nx, y + drop, nz, above, d.opposite(), drop));
                }
            }
        }
        return options;
    }

    /** Also identify the selected feed at the lower end, where the outlet model does not change. */
    static String inlets(World world, int x, int y, int z, Chute here) {
        var inlets = new StringJoiner(", ");
        for (var o : neighbours(world, x, y, z, here)) {
            if (o.y > y && o.selected()) {
                boolean clear = connected(world, o.x, o.y, o.z, o.outlet, o.drop);
                inlets.add(o.outlet.opposite() + " " + o.drop + " up" + (clear ? "" : " (blocked)"));
            }
        }
        return inlets.toString();
    }

    /** A specific side wins. An oblique hit can select a single clear diagonal, never an arbitrary branch. */
    static Adjustment wrench(World world, int x, int y, int z, Chute here, Direction side) {
        if (here.outlet() != DOWN && (side.dy != 0 || side == here.outlet())) {
            return set(world, x, y, z, here, DOWN, 1);
        }
        var options = neighbours(world, x, y, z, here);
        if (options.isEmpty()) {
            return Adjustment.MISSING;
        }
        // If an obstruction lies on the clicked side, explain it instead of connecting a different line.
        if (options.stream().anyMatch(o -> o.sideAt(y) == side)) {
            options.removeIf(o -> o.sideAt(y) != side);
        }
        options.removeIf(o -> !o.selected() && !connected(world, o.x, o.y, o.z, o.outlet, o.drop));
        if (options.isEmpty()) {
            return Adjustment.BLOCKED;
        }
        if (options.size() != 1) {
            return Adjustment.AMBIGUOUS;
        }
        var chosen = options.getFirst();
        if (chosen.selected()) {
            return set(world, chosen.x, chosen.y, chosen.z, chosen.upper, DOWN, 1);
        }
        return set(world, chosen.x, chosen.y, chosen.z, chosen.upper, chosen.outlet, chosen.drop);
    }

    private Direction sideAt(int height) {
        return height == y ? outlet : outlet.opposite();
    }

    static Adjustment set(World world, int x, int y, int z, Chute chute, Direction outlet, int drop) {
        if (!show(world, x, y, z, outlet, drop, chute.smart() && chute.powered(), false)) {
            return Adjustment.UNAVAILABLE;
        }
        chute.outlet = outlet;
        chute.drop = drop;
        chute.blocked = false;
        BlockEntities.markChanged(world, x, y, z);
        return outlet == DOWN ? Adjustment.STRAIGHT : drop == 2 ? Adjustment.STEEP : Adjustment.SLOPE;
    }

    /** Saved directions are world-relative. The selected model turns with the placed block. */
    static boolean show(World world, int x, int y, int z, Direction outlet, int drop, boolean paused, boolean blocked) {
        if (outlet == DOWN) {
            var here = Chutes.at(world, x, y, z);
            String state = switch (here == null ? Chute.Cover.OPEN : here.cover) {
                case OPEN -> "";
                case STEEL -> "Steel";
                case WINDOW -> "Window";
            };
            if (paused) state = "Paused" + state;
            return Blocks.setState(world, x, y, z, state.isEmpty() ? Blocks.DEFAULT_STATE : state);
        }
        if (blocked) {
            return Blocks.setState(world, x, y, z, paused ? "PausedBlocked" : "Blocked");
        }
        var rotation = Blocks.rotation(world, x, y, z);
        Direction local = rotation == RotationTuple.NONE ? outlet
            : Direction.of(Blocks.rotate(rotation.inverse(), outlet.dx, 0, outlet.dz));
        String side = switch (local) {
            case EAST -> "East";
            case WEST -> "West";
            case NORTH -> "North";
            case SOUTH -> "South";
            default -> null;
        };
        return side != null && Blocks.setState(world, x, y, z,
            (paused ? "Paused" : "") + (drop == 2 ? "Steep" : "Slope") + side);
    }
}
