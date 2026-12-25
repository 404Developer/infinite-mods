package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.PistonLoad.Stop;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A single, preflighted step. Only the head belongs to the mechanism. All cargo uses BlockMotion. */
record PistonStroke(long base, Direction front, String headId, boolean extend, boolean powered,
                    SignalPiston piston, PistonLoad load) {
    private static final int QUIET = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

    private Direction travel() { return extend ? front : front.opposite(); }

    /** Reserve sources as well as landings. A second base may never move the same block twice. */
    private boolean available(LongOpenHashSet used) {
        if (used.contains(offset(base, front))) {
            return false;
        }
        for (long p : load.blocks()) {
            if (used.contains(p) || used.contains(offset(p, travel()))) {
                return false;
            }
        }
        return true;
    }

    void commit(World world, LongOpenHashSet used) {
        if (SignalPiston.at(world, x(base), y(base), z(base)) != piston || front != Pistons.facing(world, base)) {
            return;
        }
        long tip = offset(base, front);
        boolean save = piston.queued();
        if (!available(used)) {
            piston.stop(Stop.BUSY);
        } else if (extend ? push(world, tip) : retract(world, tip)) {
            save = true;
            used.add(tip);
            for (long p : load.blocks()) {
                used.add(p);
                used.add(offset(p, travel()));
            }
            LeverInteraction.sound(world, x(base), y(base), z(base), extend ? "Piston_Out" : "Piston_In");
        }
        if (save || piston.detached()) {
            Pistons.changed(world, base);
        }
    }

    private boolean push(World world, long tip) {
        var breaks = PistonBreaks.plan(world, load, front, tip);
        if (BlockType.getAssetMap().getAsset(headId) == null || !canShow(world, Pistons.EXTENDED)
                || breaks == null || !lands(world, breaks, front) || !load.contains(tip) && !breaks.leaves(world, tip)
                || !PistonBreaks.ready(world, load, front, tip)) {
            piston.stop(Stop.BLOCKED);
            return false;
        }
        long[] blocks = load.blocks();
        var gates = PistonGates.shut(world, load, front, tip);
        if (!breaks.apply(world) || blocks.length != 0 && !BlockMotion.push(world, blocks, front)) {
            gates.open(world, null);
            breaks.refill(world);
            breaks.drop(world, front);
            piston.stop(Stop.BLOCKED);
            return false;
        }
        boolean installed = false;
        try {
            installed = BlockMotion.vacant(world, tip) && write(world, tip, headId, front, QUIET)
                && matches(world, tip, headId, front) && show(world, Pistons.EXTENDED);
            if (installed) {
                piston.moved(true, powered, blocks.length);
                gates.open(world, front);
                displace(world, tip, front);
            }
            return installed;
        } finally {
            if (!installed) {
                if (restore(world, tip, blocks)) breaks.refill(world);
                gates.open(world, null);
            }
            breaks.drop(world, front);
        }
    }

    /** Check every landing before anything breaks for a stroke that could never finish. */
    private boolean lands(World world, PistonBreaks breaks, Direction way) {
        for (long pos : load.blocks()) {
            long next = offset(pos, way);
            if (!load.contains(next) && !breaks.leaves(world, next)) {
                return false;
            }
        }
        return true;
    }

    /** Only now move whoever and whatever the blocks have landed on. */
    private void displace(World world, @Nullable Long tip, Direction way) {
        var filled = new LongOpenHashSet();
        for (long pos : load.blocks()) {
            filled.add(offset(pos, way));
        }
        if (tip != null) {
            filled.add((long) tip);
        }
        if (!filled.isEmpty()) {
            PistonCrowd.push(world, filled, tip, way);
            PistonDrops.slide(world, filled, tip, way);
        }
    }

    /** A rejected head write after translation must never lead to repeated pushes. */
    private boolean restore(World world, long tip, long[] blocks) {
        removeHead(world, tip, headId, front);
        if (blocks.length != 0) {
            long[] moved = new long[blocks.length];
            for (int i = 0; i < moved.length; i++) {
                moved[i] = offset(blocks[i], front);
            }
            if (!BlockMotion.push(world, moved, front.opposite())) {
                piston.lostHead(powered);
                Pistons.changed(world, base);
                return false;
            }
        }
        piston.stop(Stop.BLOCKED);
        return true;
    }

    private boolean retract(World world, long tip) {
        Direction back = front.opposite();
        // Wait with the head still out, so that a save can't cost it the load.
        if (!canShow(world, Pistons.RETRACTED) || load.stop() == Stop.NONE && !PistonBreaks.ready(world, load, back, null)
                || !removeHead(world, tip, headId, front)) {
            piston.stop(Stop.BLOCKED);
            return false;
        }
        if (!show(world, Pistons.RETRACTED)) {
            if (BlockMotion.open(world, tip)) {
                write(world, tip, headId, front, QUIET);
            }
            piston.stop(Stop.BLOCKED);
            return false;
        }
        // A failed pull still retracts. The entire load is left in its original position.
        int count = load.blocks().length;
        boolean returned = load.stop() == Stop.NONE;
        if (returned && count != 0) {
            var breaks = PistonBreaks.plan(world, load, back, null);
            returned = breaks != null && lands(world, breaks, back);
            if (returned) {
                var gates = PistonGates.shut(world, load, back, null);
                returned = breaks.apply(world) && BlockMotion.push(world, load.blocks(), back);
                if (!returned) breaks.refill(world);
                gates.open(world, returned ? back : null);
            }
            if (returned) {
                displace(world, null, back);
            }
            if (breaks != null) {
                breaks.drop(world, back);
            }
        }
        piston.moved(false, false, returned ? count : 0);
        if (!returned) {
            piston.stop = Stop.LEFT;
        }
        return true;
    }

    private boolean canShow(World world, String state) {
        BlockType type = Pistons.block(world, base);
        return type != null && type.getBlockForState(state) != null;
    }

    private boolean show(World world, String state) {
        return Blocks.setState(world, x(base), y(base), z(base), state)
            && state.equals(Blocks.state(world, x(base), y(base), z(base)));
    }

    static boolean matches(World world, long pos, String id, Direction front) {
        return id.equals(Pistons.id(Pistons.block(world, pos))) && Pistons.facing(world, pos) == front
            && Blocks.origin(world, x(pos), y(pos), z(pos)) == pos;
    }

    static boolean removeHead(World world, long pos, String id, Direction front) {
        return Pistons.head(id) && matches(world, pos, id, front)
            && write(world, pos, BlockType.EMPTY_KEY, Direction.UP, QUIET);
    }

    static boolean turn(World world, long pos, Direction face) {
        BlockType type = Pistons.block(world, pos);
        return type != null && Pistons.base(Pistons.id(type))
            && write(world, pos, type.getId(), face, QUIET | SetBlockSettings.NO_UPDATE_STATE);
    }

    private static boolean write(World world, long pos, String id, Direction front, int flags) {
        var ref = Blocks.sectionRef(world, x(pos), y(pos), z(pos));
        boolean clear = BlockType.EMPTY_KEY.equals(id);
        BlockType type = clear ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id);
        if (ref == null || type == null) {
            return false;
        }
        return BlockOperations.setBlock(world.getChunkStore(), ref, x(pos), y(pos), z(pos),
            clear ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(id),
            type, Blocks.rotationFacing(front), FillerBlockUtil.NO_FILLER, flags);
    }
}
