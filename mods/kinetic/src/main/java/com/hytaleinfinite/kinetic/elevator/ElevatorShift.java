package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.elevator.ElevatorCabin.carries;
import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** One world-thread transaction for the floor and all bonded pieces, including overlapping columns. */
final class ElevatorShift {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
    private static final Block AIR = new Block(BlockType.EMPTY, 0, null);

    private ElevatorShift() {}

    private record Panel(long carrier, long link, int glue, boolean high) {
        boolean matches(ElevatorStop stop) {
            return stop != null && stop.carrier == carrier && stop.link == link && stop.glue == glue && stop.high == high;
        }

        boolean restore(World world, long pos) {
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null) {
                return false;
            }
            stop.link = link;
            if (stop.carrier != carrier || stop.glue != glue || stop.high != high) {
                stop.carrier = carrier;
                stop.glue = glue;
                stop.high = high;
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            return true;
        }
    }

    private record Block(BlockType type, int rotation, @Nullable Panel panel) {
        @Nullable
        static Block read(World world, long pos) {
            BlockType type = Elevators.type(world, pos);
            if (type == null || type.isUnknown()) {
                return null;
            }
            if (type == BlockType.EMPTY) {
                return AIR;
            }
            String name = Blocks.withoutState(type).getId();
            Panel panel = null;
            if (CONTROLS.equals(name) || PLATFORM.equals(name)) {
                ElevatorStop stop = ElevatorStop.at(world, pos);
                if (stop == null) {
                    return null;
                }
                panel = new Panel(stop.carrier, stop.link, stop.glue, stop.high);
            }
            int rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index();
            return new Block(type, rotation, panel);
        }

        boolean matches(World world, long pos) {
            return Elevators.type(world, pos) == type
                && (type == BlockType.EMPTY || rotation == Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index())
                && (panel == null || panel.matches(ElevatorStop.at(world, pos)));
        }

        boolean write(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            BlockType before = Elevators.type(world, pos);
            if (before == null) {
                return false;
            }
            if (panel != null && Blocks.withoutState(before) == Blocks.withoutState(type)
                && rotation == Blocks.rotation(world, x, y, z).index()) {
                if (!Blocks.setState(world, x, y, z, type.isState() ? type.getCurrentInteractionState() : Blocks.DEFAULT_STATE)) {
                    return false;
                }
            } else {
                var ref = Blocks.sectionRef(world, x, y, z);
                int index = type == BlockType.EMPTY ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(type.getId());
                if (ref == null || index < 0 || !BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z,
                    index, type, rotation, FillerBlockUtil.NO_FILLER, FLAGS)) {
                    return false;
                }
            }
            return (panel == null || panel.restore(world, pos)) && matches(world, pos);
        }
    }

    private record Edit(long pos, Block before, Block after) {}

    /** Capture all cells before changing any. Each position is written at most once per step. */
    static boolean apply(ElevatorDeck deck, int load, int dy, int next, int glue) {
        World world = deck.world();
        var edits = new ArrayList<Edit>();
        var clear = new ArrayList<Edit>();
        for (int bit = 0; bit < 9; bit++) {
            if ((deck.mask() & 1 << bit) == 0) {
                continue;
            }
            long floor = ElevatorDeck.panel(deck.center(), bit);
            for (int h = 0; h <= (dy == 0 ? 0 : 3); h++) {
                if (h != 0 && !carries(load, bit, h)) {
                    continue;
                }
                long from = BlockPos.offset(floor, 0, h, 0);
                long to = BlockPos.offset(from, 0, dy, 0);
                Block source = Block.read(world, from);
                Block previous = from == to ? source : Block.read(world, to);
                boolean occupied = h + dy == 0 || carries(load, bit, h + dy);
                if (source == null || previous == null || source == AIR || occupied != (previous != AIR)) {
                    return false;
                }
                Block after = source;
                if (h == 0) {
                    BlockType shape = Blocks.withoutState(source.type).getBlockForState(ElevatorDeck.sliding(next));
                    if (shape == null || source.panel == null) {
                        return false;
                    }
                    Panel panel = new Panel(deck.pulley(), deck.pulley(), bit == 4 ? glue : 0, source.panel.high);
                    after = new Block(shape, source.rotation, panel);
                }
                edits.add(new Edit(to, previous, after));
                if (h - dy != 0 && !carries(load, bit, h - dy)) {
                    clear.add(new Edit(from, source, AIR));
                }
            }
        }
        edits.addAll(clear);
        int touched = 0;
        try {
            for (Edit edit : edits) {
                if (!edit.before.matches(world, edit.pos)) {
                    return rollback(world, edits, touched);
                }
                touched++;
                if (!edit.before.equals(edit.after) && !edit.after.write(world, edit.pos)) {
                    return rollback(world, edits, touched);
                }
            }
            for (Edit edit : edits) {
                if (!edit.after.matches(world, edit.pos)) {
                    return rollback(world, edits, touched);
                }
            }
            return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Elevator travel stopped in %s", world.getName());
            return rollback(world, edits, touched);
        }
    }

    private static boolean rollback(World world, ArrayList<Edit> edits, int touched) {
        while (touched > 0) {
            Edit edit = edits.get(--touched);
            try {
                if (!edit.before.matches(world, edit.pos) && !edit.before.write(world, edit.pos)) {
                    LOGGER.atSevere().log("Could not restore cabin at %s", BlockPos.toString(edit.pos));
                }
            } catch (RuntimeException failure) {
                LOGGER.atSevere().withCause(failure).log("Cabin restoration failed at %s", BlockPos.toString(edit.pos));
            }
        }
        return false;
    }
}
