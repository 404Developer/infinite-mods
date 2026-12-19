package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** Scan the negative space of a single drawing, top down. Each removal is tied to its exact previewed state. */
final class AirPlan {
    // A denser drawing does not grant permission to clear a larger empty volume.
    static final int MAX_REMOVALS = 32_767;
    private final int width, depth;
    private final LongSet occupied;
    private final Vector3i origin;
    private long next;
    private String problem = "";
    private final List<PrintChange> edits = new ArrayList<>();
    int cleared;

    private final boolean dismantle;

    AirPlan(BlueprintPlan drawing, Vector3i origin, boolean dismantle) {
        this.dismantle = dismantle;
        this.origin = origin;
        width = drawing.width();
        depth = drawing.depth();
        next = (long) width * depth * drawing.height() - 1;
        occupied = Footprint.occupied(width, drawing.height(), depth, drawing.cells());
        if (occupied == null) problem = "Invalid block footprint";
    }

    int count() { return edits.size(); }
    List<PrintChange> remaining() { return edits.subList(cleared, edits.size()); }

    boolean resume(PrintChange change) {
        long cell = ~change.index;
        if (cell < 0 || cell > next || occupied == null || occupied.contains(cell)
                || edits.size() >= MAX_REMOVALS) return false;
        edits.add(change);
        next = cell - 1;
        return true;
    }

    void loaded() { next = -1; }

    Vector3i position(int index) {
        long cell = ~edits.get(index).index;
        return new Vector3i(origin).add((int) (cell % width), (int) (cell / width / depth), (int) (cell / width % depth));
    }

    PrinterEdit edit(World world, int index, Vector3i at) {
        if (!edits.get(index).matches(world, at)) return null;
        return PrinterEdit.clear(world, BlockPos.pack(at.x, at.y, at.z), dismantle);
    }
    boolean checking() { return problem.isEmpty() && next >= 0; }
    String issue() { return checking() ? "Checking empty spaces · " + (next + 1) + " left" : problem; }

    void scan(World world) {
        if (!checking()) return;
        long limit = Math.max(-1, next - 1024);
        for (; next > limit; next--) {
            if (occupied.contains(next)) continue;
            int x = origin.x + (int) (next % width), y = origin.y + (int) (next / width / depth);
            int z = origin.z + (int) (next / width % depth);
            if (!BlueprintPlan.loaded(world, x, y, z)) {
                problem = "Keep the full site loaded";
                return;
            }
            if (Fluids.fluid(world, x, y, z) != null) {
                problem = "Fluid at " + x + ", " + y + ", " + z;
                return;
            }
            if (Blocks.type(world, x, y, z) == BlockType.EMPTY) continue;
            var edit = PrinterEdit.clear(world, BlockPos.pack(x, y, z), dismantle);
            if (edit == null || !edit.allowed(world)) {
                problem = "Cannot clear " + x + ", " + y + ", " + z;
                return;
            }
            if (edits.size() == MAX_REMOVALS) {
                problem = "Clear at most " + MAX_REMOVALS + " blocks at once";
                return;
            }
            edits.add(PrintChange.capture(~next, world, edit.position()));
        }
    }
}
