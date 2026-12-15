package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A body and two rolling axles share a stable display key across successive rail blocks. */
public final class WagonDisplays {
    private static final class Models {
        static final ItemStack EMPTY = new ItemStack("Kinetic_Cargo_Wagon_Empty", 1);
        static final ItemStack LOADED = new ItemStack("Kinetic_Cargo_Wagon_Loaded", 1);
        static final ItemStack AXLE = new ItemStack("Kinetic_Rail_Wheel", 1);
    }

    private static final ItemDisplays PARTS = new ItemDisplays();
    private static final AtomicLong IDS = new AtomicLong();

    private WagonDisplays() {}

    /** The visible, uncollectable parts of a wagon, in body and axle order. */
    public static List<ItemStack> shown(World world, int x, int y, int z) {
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null || rail.car == null || rail.car.display == 0) return List.of();
        long key = rail.car.display;
        return PARTS.shown(world, x(key), y(key), z(key)).stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    static void show(World world, long[] cars) {
        int count = 0;
        for (long pos : cars) {
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.car == null) continue;
            Wagon w = rail.car;
            if (w.display == 0) w.display = IDS.incrementAndGet();
            cars[count++] = w.display;
            show(world, pos, w);
        }
        PARTS.keep(world, count == cars.length ? cars : Arrays.copyOf(cars, count));
    }

    private static void show(World world, long pos, Wagon w) {
        Direction in = w.in, out = w.out;
        double t = (w.phase + Wagon.HALF) / (2.0 * Wagon.HALF);
        double dx = out.dx, dz = out.dz;
        Vector3d centre = new Vector3d(x(pos) + .5, y(pos) + .25, z(pos) + .5);
        if (in.axis() == out.axis()) {
            centre.add((t - .5) * dx, 0, (t - .5) * dz);
        } else {
            // Quarter-circle with a half-block radius, tangent to both ends at the joint.
            double sin = Math.sin(t * Math.PI / 2), cos = Math.cos(t * Math.PI / 2);
            centre.add(((1 - sin) * in.dx + (1 - cos) * out.dx) / 2, 0,
                ((1 - sin) * in.dz + (1 - cos) * out.dz) / 2);
            dx = sin * out.dx - cos * in.dx;
            dz = sin * out.dz - cos * in.dz;
        }
        float yaw = (float) Math.atan2(-dx, -dz);
        final double spacing = 6 / 32.0;
        var front = new Vector3d(centre).add(dx * spacing, 0, dz * spacing);
        var rear = new Vector3d(centre).add(-dx * spacing, 0, -dz * spacing);
        PARTS.show(world, w.display,
            new ItemDisplays.Shown(w.cargo == null ? Models.EMPTY : Models.LOADED, centre, yaw, 2f),
            new ItemDisplays.Shown(Models.AXLE, front, yaw, (float) w.wheel, 2f),
            new ItemDisplays.Shown(Models.AXLE, rear, yaw, (float) w.wheel, 2f));
    }
}
