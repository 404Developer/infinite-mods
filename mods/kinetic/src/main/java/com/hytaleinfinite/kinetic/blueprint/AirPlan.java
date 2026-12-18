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
    private final int width, depth;
    private final LongSet occupied;
    private final Vector3i origin;
    private long next;
    private String problem = "";
    private final List<PrinterEdit> edits = new ArrayList<>();
    int cleared;

    AirPlan(BlueprintPlan drawing, Vector3i origin) {
        this.origin = origin;
        width = drawing.width();
        depth = drawing.depth();
        next = (long) width * depth * drawing.height() - 1;
        occupied = Footprint.occupied(width, drawing.height(), depth, drawing.cells());
        if (occupied == null) problem = "Invalid block footprint";
    }

    int count() { return edits.size(); }
    PrinterEdit edit(int index) { return edits.get(index); }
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
            var edit = PrinterEdit.clear(world, BlockPos.pack(x, y, z));
            if (edit == null || !edit.allowed(world)) {
                problem = "Cannot clear " + x + ", " + y + ", " + z;
                return;
            }
            if (edits.size() == BlueprintPlan.MAX_BLOCKS) {
                problem = "Clear at most " + BlueprintPlan.MAX_BLOCKS + " blocks at once";
                return;
            }
            edits.add(edit);
        }
    }
}
