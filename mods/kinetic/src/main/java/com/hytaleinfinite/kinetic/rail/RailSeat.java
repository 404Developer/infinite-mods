package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A seat is identified by the car and the original part, even when the consist changes ends. */
record RailSeat(String id, @Nullable WagonBody.Part part) {
    static final String CAB = "Kinetic_Train_Controls";
    static final String SEAT = "Kinetic_Seat";
    static final String OCCUPIED = "Occupied";

    @Nullable
    static RailSeat stationary(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block != null && RailRiders.isSeat(block.getId()) ? new RailSeat(block.getId(), null) : null;
    }

    static List<RailSeat> in(Wagon wagon) {
        if (wagon.fitting != null && RailRiders.isSeat(wagon.fitting.getItemId())) {
            return List.of(new RailSeat(wagon.fitting.getItemId(), null));
        }
        if (wagon.body == null) return List.of();
        var seats = new ArrayList<RailSeat>();
        for (var part : wagon.body.parts()) {
            if (RailRiders.isSeat(part.id())) seats.add(new RailSeat(part.id(), part));
        }
        return seats;
    }

    static String occupied(String id) {
        var block = BlockType.getAssetMap().getAsset(id);
        var variant = block == null ? null : block.getBlockForState(OCCUPIED);
        return variant == null ? id : variant.getId();
    }

    /** A directly fitted chair occupies the first block above the underframe. */
    static WagonBody.Part fitting(ItemStack item) {
        return new WagonBody.Part(0, 1, 0, item.getItemId(), RotationTuple.NONE_INDEX, item);
    }

    boolean cab() { return CAB.equals(id); }

    record Pose(Vector3d center, float yaw) {
        Vector3d cushion() { return new Vector3d(center).sub(0, .125, 0); }
        Vector3d feet() { return new Vector3d(center).sub(0, .5, 0); }
    }

    static WagonPose track(long pos, Wagon wagon) {
        return WagonPose.at(pos, wagon.in, wagon.out, wagon.phase);
    }

    static Vector3d fitted(WagonPose pose) {
        return new Vector3d(pose.x(), pose.y() + 1, pose.z());
    }

    Pose at(World world, long pos, @Nullable Wagon wagon) {
        if (wagon == null) {
            var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
            return new Pose(new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5),
                (float) (Math.PI + rotation.yaw().getRadians()));
        }
        var pose = track(pos, wagon);
        if (part == null) return new Pose(fitted(pose), (float) pose.turn(Direction.NORTH));
        var forward = wagon.body.forward();
        return new Pose(pose.center(part.dx(), part.dy(), part.dz(), forward),
            (float) (Math.PI + pose.turn(forward) + RotationTuple.get(part.rotation()).yaw().getRadians()));
    }
}
