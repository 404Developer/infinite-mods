package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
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

    @Nullable public static String capture(World world, int x, int y, int z) {
        var rail = Rail.at(world, x, y, z);
        if (!straight(rail)) return null;
        if (!rail.occupied()) return "";
        if (!rail.parked() || rail.phase() != 0 || rail.grade() != 0 || rail.derailed() || rail.spacer()
            || rail.length() != 1 || rail.buddy() != 0 || rail.coupled() || rail.fitting() != null || rail.body() != null
            || rail.frame() == null || !CartWorks.frame(rail.frame().getItemId())) return null;
        return rail.frame().getItemId();
    }

    public static boolean matches(World world, int x, int y, int z, String frame) {
        var rail = Rail.at(world, x, y, z);
        return straight(rail) && !rail.spacer() && rail.parked() && rail.phase() == 0
            && rail.frame() != null && frame.equals(rail.frame().getItemId());
    }
}
