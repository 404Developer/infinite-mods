package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** A drawing orders a new bare frame. Cargo, fuel, schedules and crew never become print materials. */
public final class RailDrawing {
    private RailDrawing() {}

    public static boolean track(String id) {
        return "Kinetic_Rail".equals(id) || "Kinetic_Standard_Rail".equals(id) || "Kinetic_Wide_Rail".equals(id);
    }

    public static boolean frame(String track, String frame) {
        if (!track(track) || !CartWorks.frame(frame)) return false;
        int gauge = track.equals("Kinetic_Rail") ? Rail.COMPACT : track.equals("Kinetic_Standard_Rail") ? Rail.STANDARD : Rail.WIDE;
        return CartWorks.matches(frame, gauge);
    }

    private static boolean straight(@Nullable Rail rail) {
        return rail != null && rail.kind() == Rail.STRAIGHT && rail.shape() == Rail.STRAIGHT;
    }

    public static boolean clear(World world, int x, int y, int z) {
        var rail = Rail.at(world, x, y, z);
        return straight(rail) && !rail.occupied();
    }

    public record Material(long pos, String item, RotationTuple rotation) {}
    public record Drawing(String frame, List<Material> parts, int[] bonds) {}

    public static boolean size(int n) { return n >= 2 && n <= WagonBody.LIMIT; }

    @Nullable public static Drawing capture(World world, int x, int y, int z) {
        var rail = Rail.at(world, x, y, z);
        if (!straight(rail)) return null;
        if (!rail.occupied()) return new Drawing("", List.of(), new int[0]);
        if (!rail.parked() || rail.phase() != 0 || rail.grade() != 0 || rail.derailed() || rail.spacer()
            || rail.length() != 1 || rail.buddy() != 0 || rail.coupled() || rail.fitting() != null
            || rail.frame() == null || !CartWorks.frame(rail.frame().getItemId())) return null;
        String name = rail.frame().getItemId();
        var body = rail.body();
        if (body == null) return new Drawing(name, List.of(), new int[0]);
        if (body.standing != 0 || !size(body.parts().size())) return null;
        long pivot = BlockPos.pack(x, y, z);
        int turns = body.turns(rail.car.bodyFacing());
        var parts = new ArrayList<Material>(body.parts().size());
        for (var part : body.parts()) {
            if (part.item().getQuantity() != 1 || !part.item().getItemId().equals(part.id())) return null;
            parts.add(new Material(part.at(pivot, turns), part.id(), RotationTuple.get(part.turned(turns))));
        }
        return new Drawing(name, List.copyOf(parts), body.bonds());
    }

    /** Keep the printed build lowered if another fixture, bogie or glue joint has joined it. */
    public static void raise(World world, long pos, int count, LongSet paid) {
        var rail = Railways.at(world, pos);
        if (!straight(rail) || !rail.parked() || rail.body() != null || rail.length() != 1
                || rail.coupled() || rail.buddy() != 0 || !size(count)) return;
        var glued = WagonAssembly.sources(world, pos);
        if (!size(glued.length) || glued.length > count) return;
        var parts = WagonAssembly.fittings(world, glued);
        if (parts == null || parts.length != count) return;
        for (long part : parts) {
            if (!paid.contains(part)) return;
            if (BlockPos.y(part) == BlockPos.y(pos) + 1) {
                long below = BlockPos.pack(BlockPos.x(part), BlockPos.y(pos), BlockPos.z(part));
                var other = Railways.at(world, below);
                if (below != pos && other != null && other.occupied()) return;
            }
        }
        WagonBody.attach(world, pos, false);
    }

    public static boolean matches(World world, int x, int y, int z, String frame) {
        var rail = Rail.at(world, x, y, z);
        return straight(rail) && !rail.spacer() && rail.parked() && rail.phase() == 0
            && rail.body() == null && rail.frame() != null && frame.equals(rail.frame().getItemId());
    }
}
