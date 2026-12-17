package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.LinearMotion;

/** Three layers over the deck. A bond never reaches sideways into the shaft or below the floor. */
final class ElevatorCabin {
    static final int UNLOADED = -1;
    static final int DISCONNECTED = -2;
    static final int OUTSIDE = -3;
    private static final int LAYER = (1 << 9) - 1;
    private static final int ROOF_CENTER = 1 << (18 + 4);

    private ElevatorCabin() {}

    static boolean carries(int load, int panel, int h) {
        return h >= 1 && h <= 3 && (load & 1 << (9 * (h - 1) + panel)) != 0;
    }

    /** Only the lowest layer can bond directly to a panel. Elsewhere one sticky face suffices. */
    static int connected(int occupied, int adhesive) {
        return connected(occupied, adhesive, 0, 0);
    }

    private static int connected(int occupied, int adhesive, int glue, int joined) {
        int last, load = joined | occupied & (adhesive | glue) & LAYER;
        do {
            last = load;
            load |= occupied & (neighbours(load & adhesive) | neighbours(load) & (adhesive | glue));
        } while (load != last);
        return load;
    }

    /** The four low-to-high layers of a selection, including the floor. Reject split groups. */
    private static long group(World world, long center, long start) {
        long[] members = Bonds.group(world, start);
        if (members.length <= 1) return 0;
        long bits = 0;
        for (long member : members) {
            int dx = BlockPos.x(member) - BlockPos.x(center);
            int dz = BlockPos.z(member) - BlockPos.z(center);
            int dy = BlockPos.y(member) - BlockPos.y(center);
            if (dx < -1 || dx > 1 || dz < -1 || dz > 1 || dy < 0 || dy > 3) return OUTSIDE;
            bits |= 1L << (dy * 9 + dx + 3 * dz + 4);
        }
        return bits;
    }

    /** Only explicit bonds can pick up ordinary flooring. A panel across a glued tile
     * can in turn have its own group. Never annex adjacent landing paving. */
    static long joined(World world, long center, int panels) {
        long linked = 0;
        int visited = 0;
        while (true) {
            int floor = ElevatorDeck.connected(panels | (int) (linked & LAYER));
            int pending = floor & ~visited;
            if (pending == 0) {
                long columns = floor | (long) layers(floor) << 9;
                return (linked & ~columns) == 0 ? linked : OUTSIDE;
            }
            int bit = Integer.numberOfTrailingZeros(pending);
            long group = group(world, center, ElevatorDeck.panel(center, bit));
            if (group < 0) return OUTSIDE;
            linked |= group;
            visited |= 1 << bit | (int) (group & LAYER);
        }
    }

    private static int layers(int row) {
        return row | row << 9 | row << 18;
    }

    private static int neighbours(int bits) {
        return (bits & layers(0b011011011)) << 1 | (bits & layers(0b110110110)) >>> 1
            | (bits & layers(0b000111111)) << 3 | (bits & layers(0b111111000)) >>> 3
            | bits << 9 | bits >>> 9;
    }

    /** A failed read or a loose cable anchor prevents dispatch, even on the downward trip. */
    static int scan(ElevatorDeck deck, int glue) {
        if (deck.joined() < 0) return OUTSIDE;
        int occupied = 0, adhesive = 0, gates = 0;
        for (int bit = 0; bit < 9; bit++) {
            if ((deck.mask() & 1 << bit) == 0) {
                continue;
            }
            long floor = ElevatorDeck.panel(deck.center(), bit);
            for (int h = 1; h <= 3; h++) {
                long pos = BlockPos.offset(floor, 0, h, 0);
                BlockType type = Elevators.type(deck.world(), pos);
                if (type == null || type.isUnknown()) {
                    return UNLOADED;
                }
                if (type == BlockType.EMPTY) {
                    continue;
                }
                int flag = 1 << (9 * (h - 1) + bit);
                String name = Blocks.withoutState(type).getId();
                // A temporary collision block still has the original block's adhesive faces.
                if (Elevators.PLATFORM.equals(name)) {
                    String source = ElevatorStop.original(deck.world(), pos);
                    if (!source.isEmpty()) name = source;
                }
                if (bit == 4 && h < 3 || ElevatorDeck.ANCHOR.equals(name) != (flag == ROOF_CENTER)) {
                    return DISCONNECTED;
                }
                if (Elevators.GATE.equals(name)) {
                    // Only the four central aisles have a well-defined opening side.
                    if ((bit & 1) == 0 || h > 2 || h == 2 && !carries(gates, bit, 1)) return DISCONNECTED;
                    gates |= flag;
                }
                occupied |= flag;
                if (LinearMotion.ADHESIVE.equals(name)) {
                    adhesive |= flag;
                }
            }
        }
        int joined = (int) (deck.joined() >>> 9) | gates;
        if ((joined & ~occupied) != 0) return DISCONNECTED;
        int load = connected(occupied, adhesive, glue, joined);
        // A quick-glued or adhesive wall may itself have a general glue joint.
        // Follow that group too, or refuse to shear it against a shaft wall.
        int visited = joined & ~gates;
        while ((load & ~visited) != 0) {
            int bit = Integer.numberOfTrailingZeros(load & ~visited);
            long at = BlockPos.offset(ElevatorDeck.panel(deck.center(), bit % 9), 0, bit / 9 + 1, 0);
            long members = group(deck.world(), deck.center(), at);
            int extra = (int) (members >>> 9);
            if (members < 0 || (members & LAYER & ~deck.mask()) != 0 || (extra & ~occupied) != 0) return OUTSIDE;
            visited |= 1 << bit | extra;
            if ((extra & ~load) != 0) load = connected(occupied, adhesive, glue, load | extra);
        }
        return (occupied & (ROOF_CENTER | glue) & ~load) == 0 ? load : DISCONNECTED;
    }

    /** A moving floor must have the same solid footprint as its substitute panel. */
    static boolean full(World world, long pos) {
        var boxes = Blocks.boxes(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (boxes.length != 1) return false;
        var b = boxes[0];
        return Math.abs(b.min.x) < 1e-7 && Math.abs(b.min.y) < 1e-7 && Math.abs(b.min.z) < 1e-7
            && Math.abs(b.max.x - 1) < 1e-7 && Math.abs(b.max.y - 1) < 1e-7 && Math.abs(b.max.z - 1) < 1e-7;
    }

    /** Only a closed, single-cell store sitting directly on a platform can travel. */
    static boolean storage(World world, long pos) {
        var block = Elevators.type(world, pos);
        return BlockMotion.storageCapacity(block) > 0
            && Elevators.PLATFORM.equals(Elevators.id(world, BlockPos.offset(pos, 0, -1, 0)))
            && BlockMotion.storage(world, pos) != null;
    }

    /** The cabin gate has a transient shaft link. Powered controls need a full settings snapshot. */
    static boolean movable(World world, long pos) {
        BlockType type = Elevators.type(world, pos);
        return type != null && (!type.hasSupport() || type.shouldIgnoreSupportWhenPlaced())
            && !KineticNetworks.of(world).isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
            && (Elevators.GATE.equals(Blocks.withoutState(type).getId())
                ? ElevatorStop.at(world, pos) != null
                : MountedControl.handles(Blocks.withoutState(type).getId())
                ? BlockMotion.carryable(world, pos) && MountedControl.capture(world, pos) != null
                : type.getBlockEntity() == null && Blocks.withoutState(type).getBlockEntity() == null
                    && BlockMotion.movable(world, pos));
    }
}
