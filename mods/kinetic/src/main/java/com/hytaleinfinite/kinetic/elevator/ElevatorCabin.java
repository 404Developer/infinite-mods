package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.motion.LinearMotion;

/** Three layers over the deck. A bond never reaches sideways into the shaft or below the floor. */
final class ElevatorCabin {
    static final int UNLOADED = -1;
    static final int DISCONNECTED = -2;
    private static final int LAYER = (1 << 9) - 1;
    private static final int ROOF_CENTER = 1 << (18 + 4);

    private ElevatorCabin() {}

    static boolean carries(int load, int panel, int h) {
        return h >= 1 && h <= 3 && (load & 1 << (9 * (h - 1) + panel)) != 0;
    }

    /** Only the lowest layer can bond directly to a panel. Elsewhere one sticky face suffices. */
    static int connected(int occupied, int adhesive) {
        int last, load = occupied & adhesive & LAYER;
        do {
            last = load;
            load |= occupied & (neighbours(load & adhesive) | neighbours(load) & adhesive);
        } while (load != last);
        return load;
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
        int occupied = 0, adhesive = 0;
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
                if (bit == 4 && h < 3 || ElevatorDeck.ANCHOR.equals(name) != (flag == ROOF_CENTER)) {
                    return DISCONNECTED;
                }
                occupied |= flag;
                if (LinearMotion.ADHESIVE.equals(name)) {
                    adhesive |= flag;
                }
            }
        }
        int load = connected(occupied, adhesive | glue);
        return (occupied & (ROOF_CENTER | glue) & ~load) == 0 ? load : DISCONNECTED;
    }

    /** No inventories, attachments requiring support, or devices with state to reconstruct. */
    static boolean movable(World world, long pos) {
        BlockType type = Elevators.type(world, pos);
        return type != null && !type.hasSupport() && type.getBlockEntity() == null
            && Blocks.withoutState(type).getBlockEntity() == null
            && !KineticNetworks.of(world).isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
            && BlockMotion.movable(world, pos);
    }
}
