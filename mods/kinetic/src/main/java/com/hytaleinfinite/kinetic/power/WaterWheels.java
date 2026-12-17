package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.kinetic.KineticBlock;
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
 * A water wheel samples the streams at its paddles. Each liquid contributes in the
 * direction of its flow. Opposing streams cancel and standing sources contribute no torque.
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
     * Positive is counterclockwise facing the front. The small wheel feels one stream per side,
     * the large one three per side, all on the outer rim and clear of the four corners.
     */
    public static float speed(@Nonnull World world, int x, int y, int z, float rpm) {
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        if (front == null) {
            return 0;
        }
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        // The liquid runs immediately outside the physical paddles.
        int radius = block == null ? 1 : 1 + block.sweepRadius();
        int turn = 0;
        for (Direction side : Direction.ALL) {
            if (side.axis() == front.axis()) {
                continue;
            }
            // Across this edge in the positive direction of rotation.
            int tx = front.dy * side.dz - front.dz * side.dy;
            int ty = front.dz * side.dx - front.dx * side.dz;
            int tz = front.dx * side.dy - front.dy * side.dx;
            for (int offset = 1 - radius; offset < radius; offset++) {
                int nx = x + radius * side.dx + offset * tx;
                int ny = y + radius * side.dy + offset * ty;
                int nz = z + radius * side.dz + offset * tz;
                if (WorldLiquids.liquid(Fluids.fluid(world, nx, ny, nz)).isEmpty()) {
                    continue;
                }
                Vector3i flow = Fluids.flow(world, nx, ny, nz);
                int along = tx * flow.x + ty * flow.y + tz * flow.z;
                if (radius == 1) {
                    turn += along;
                    continue;
                }
                // Give each large paddle one vote if more than half the flow in the wheel's
                // plane goes along its arc. A stream pointing at the hub does not drive it.
                int across = side.dx * flow.x + side.dy * flow.y + side.dz * flow.z;
                int push = radius * along - offset * across;
                if (4 * push * push > (radius * radius + offset * offset) * (along * along + across * across)) {
                    turn += Integer.signum(push);
                }
            }
        }
        return Math.signum(turn) * rpm;
    }
}
