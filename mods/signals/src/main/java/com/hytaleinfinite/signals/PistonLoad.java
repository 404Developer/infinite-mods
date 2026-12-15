package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.function.LongFunction;

import static com.hytaleinfinite.api.world.BlockPos.offset;

/** Discover the entire load before the head or any terrain can move. */
record PistonLoad(long[] blocks, Stop stop) {
    static final int LIMIT = 12;
    static final PistonLoad EMPTY = new PistonLoad(new long[0], Stop.NONE);

    enum Stop {
        NONE(""),
        LIMIT("Over the 12-block limit"),
        BLOCKED("Clear the path and check for attached fixtures"),
        OCCUPIED("Waiting for the path to clear"),
        ITEM("Leave a clear space ahead for the loose item"),
        UNLOADED("Waiting for terrain to load"),
        BUSY("Another piston moved here"),
        LEFT("The load could not return safely");

        final String hint;
        Stop(String hint) { this.hint = hint; }
    }

    enum Cell {
        AIR, FIXED, UNKNOWN, BLOCK, BONDING, RESIN;
        boolean adhesive() { return this == BONDING || this == RESIN; }
    }

    static Cell read(World world, long pos) {
        BlockType type = Pistons.block(world, pos);
        if (type == null) {
            return Cell.UNKNOWN;
        }
        if (BlockType.EMPTY_KEY.equals(type.getId())) {
            return Cell.AIR;
        }
        if (!BlockMotion.movable(world, pos)) {
            return Cell.FIXED;
        }
        return switch (type.getId()) {
            case Pistons.BONDING -> Cell.BONDING;
            case Pistons.RESIN -> Cell.RESIN;
            default -> Cell.BLOCK;
        };
    }

    private static PistonLoad blocked(Stop reason) {
        return new PistonLoad(EMPTY.blocks, reason);
    }

    /** Signal switches mount on local -Y without a native support rule for BlockMotion to check. */
    boolean keepsSwitches(World world, Direction travel) {
        for (long source : blocks) {
            long behind = offset(source, travel.opposite());
            var support = contains(behind) ? Pistons.block(world, behind) : null;
            if (support != null && support.isCubeDrawType()) {
                continue; // Another full block will still support this face.
            }
            for (Direction side : Direction.ALL) {
                long adjacent = offset(source, side);
                var part = SignalPart.of(Pistons.block(world, adjacent));
                if (part != null && part.source() && Pistons.facing(world, adjacent) == side) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean contains(long pos) {
        for (long block : blocks) {
            if (block == pos) {
                return true;
            }
        }
        return false;
    }

    /**
     * A forward obstruction must move. Only a bonding surface recruits side and trailing blocks,
     * and the two kinds release each other. During return only this piston's own head will vacate.
     */
    static PistonLoad find(long base, Direction front, boolean pull, LongFunction<Cell> lookup) {
        long head = offset(base, front);
        long start = pull ? offset(head, front) : head;
        Direction travel = pull ? front.opposite() : front;
        Cell first = lookup.apply(start);
        if (first == Cell.AIR) {
            return EMPTY;
        }
        if (first == Cell.UNKNOWN || first == Cell.FIXED) {
            return blocked(first == Cell.UNKNOWN ? Stop.UNLOADED : Stop.BLOCKED);
        }

        // The same block might be both pushed and glued to two neighbours. Count it just once.
        LongArrayList load = new LongArrayList(LIMIT);
        Cell[] cells = new Cell[LIMIT];
        cells[0] = first;
        load.add(start);
        for (int i = 0; i < load.size(); i++) {
            long from = load.getLong(i);
            Cell source = cells[i];
            for (Direction side : Direction.ALL) {
                boolean required = side == travel;
                if (!required && !source.adhesive()) {
                    continue;
                }
                long next = offset(from, side);
                if (next == base) {
                    if (required) {
                        return blocked(Stop.BLOCKED);
                    }
                    continue;
                }
                if ((pull && next == head) || load.contains(next)) {
                    continue;
                }
                Cell other = lookup.apply(next);
                if (other == Cell.UNKNOWN) {
                    return blocked(Stop.UNLOADED);
                }
                if (other == Cell.AIR || !required && other.adhesive() && other != source) {
                    continue;
                }
                if (other == Cell.FIXED) {
                    if (required) {
                        return blocked(Stop.BLOCKED);
                    }
                    continue;
                }
                if (load.size() == LIMIT) {
                    return blocked(Stop.LIMIT);
                }
                cells[load.size()] = other;
                load.add(next);
            }
        }
        return new PistonLoad(load.toLongArray(), Stop.NONE);
    }
}
