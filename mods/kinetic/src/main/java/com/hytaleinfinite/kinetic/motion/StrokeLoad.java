package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/**
 * Only the picture follows a fractional stroke. A push vacates its source before the cap
 * enters it, whereas a pull must wait for the cap to leave. In both cases the load is
 * drawn at its placed cells plus the same signed fraction as the tip.
 */
final class StrokeLoad {
    private final long[] cells;
    private final String[] names;
    private final LongSet members;
    private long[] from;
    final boolean pushing;
    final boolean pulling;

    StrokeLoad(World world, long[] from, long[] cells, boolean pushing) {
        this.from = from;
        this.cells = cells;
        this.pushing = pushing;
        // A pull checks and pays for the stop before the tip retreats. A newly committed
        // row has only just arrived, even if the winding overshot by a fraction.
        this.pulling = !pushing && from == cells;
        this.members = new LongOpenHashSet(cells);
        this.names = new String[cells.length];
        for (int i = 0; i < cells.length; i++) names[i] = id(world, cells[i]);
    }

    LongSet members() {
        return members;
    }

    boolean rootedAt(long root) {
        return cells[0] == root;
    }

    boolean same(long[] payload) {
        return Arrays.equals(cells, payload);
    }

    boolean fitted() {
        for (String name : names) {
            if (CONTROL.equals(name) || MobileWorkshop.attachment(name)) return true;
        }
        return false;
    }

    boolean stopped(World world) {
        for (int i = 0; i < cells.length; i++) {
            if (CONTROL.equals(names[i]) && MotionControl.stopsLoad(world, cells[i])) return true;
        }
        return false;
    }

    /** A player may have broken a wing or filled the trailing edge since the previous frame. */
    boolean intact(World world, Direction face, long tip, LongSet claimed, LongSet tips) {
        for (int i = 0; i < cells.length; i++) {
            long cell = cells[i];
            if (claimed.contains(cell) || !names[i].equals(id(world, cell))) return false;
            long back = BlockPos.offset(cell, face.opposite());
            if (back != tip && !tips.contains(back) && !members.contains(back)
                    && (claimed.contains(back) || !BlockMotion.clear(world, back) || MotionGroup.swept(world, back))) return false;
        }
        return true;
    }

    void show(World world, Direction face, double fraction, LongSet claimed) {
        for (long cell : cells) {
            claimed.add(cell);
            claimed.add(BlockPos.offset(cell, face.opposite()));
        }
        GantryDisplays.carry(world, from, cells, face, fraction);
        from = cells;
    }

    void hold(World world, Direction face) {
        GantryDisplays.hold(world, from, cells, face);
    }

    void reveal(World world) {
        // A final commit can have carried Sliding hardware one cell beyond its previous mask.
        GantryDisplays.reveal(world, cells);
    }
}
