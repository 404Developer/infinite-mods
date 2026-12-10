package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Water wheels: each looks at the water in the four blocks round its axle now and then, and turns
 * the way that water pushes its paddles, at its own speed however much water there is. Still water
 * doesn't turn it, and water pushing both ways at once holds it still.
 */
public final class WaterWheels {
    /** How often each wheel looks at its water, in ticks. Wheels take turns. */
    static final int CHECK_EVERY = 20;

    private final ComponentType<ChunkStore, WaterWheel> type;
    private final BlockTracker wheels;

    public WaterWheels(@Nonnull ComponentType<ChunkStore, WaterWheel> type, @Nonnull BlockTracker wheels) {
        this.type = type;
        this.wheels = wheels;
    }

    public void tick(@Nonnull World world) {
        long[] positions = wheels.positions(world);
        if (positions.length == 0) {
            return;
        }
        long tick = world.getTick();
        for (long pos : positions) {
            if (Math.floorMod(tick + (pos ^ (pos >>> 32)), CHECK_EVERY) != 0) {
                continue;
            }
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            WaterWheel wheel = BlockEntities.get(type, world, x, y, z);
            if (wheel != null) {
                KineticSource.set(world, x, y, z, speed(world, x, y, z, wheel.speed()));
            }
        }
    }

    /**
     * The speed the water round a wheel turns it at, counterclockwise looking at its front: the
     * pushes of the water in the four blocks beside it across its axle, added up, decide which way;
     * {@code rpm} is how fast.
     */
    public static float speed(@Nonnull World world, int x, int y, int z, float rpm) {
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        if (front == null) {
            return 0;
        }
        int axis = front.axis();
        long turn = 0;
        for (Direction side : Direction.ALL) {
            if (side.axis() == axis) {
                continue;
            }
            int nx = x + side.dx;
            int ny = y + side.dy;
            int nz = z + side.dz;
            if (!Fluids.isWater(Fluids.fluid(world, nx, ny, nz))) {
                continue;
            }
            // Water flowing past a paddle turns the wheel about the axis of (side x flow).
            Vector3i flow = Fluids.flow(world, nx, ny, nz);
            turn += switch (axis) {
                case 0 -> side.dy * flow.z - side.dz * flow.y;
                case 1 -> side.dz * flow.x - side.dx * flow.z;
                default -> side.dx * flow.y - side.dy * flow.x;
            };
        }
        // Counterclockwise looking at the front is counterclockwise about the world axis it points along.
        return Math.signum(turn) * rpm * front.sign();
    }
}
