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
    // A moving chair uses an entity's nose. A placed block's console is on model +Z.
    static final Direction FRONT = Direction.NORTH;

    @Nullable
    static RailSeat stationary(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block != null && RailRiders.isSeat(block.getId()) ? new RailSeat(block.getId(), null) : null;
    }

    static List<RailSeat> in(Wagon wagon) {
        if (wagon.spacer) return List.of();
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

    /** The avatar stays upright on a grade. Its feet and the native mount have one world anchor. */
    record Pose(Vector3d center, float yaw, double pitch) {
        Vector3d feet() { return new Vector3d(center).sub(0, .5 * Math.cos(pitch), 0); }
    }

    static Vector3d fitted(WagonPose pose) {
        return pose.center(0, 1, 0, Direction.SOUTH);
    }

    /** The cab's Ahead button follows the mounted controls. A side console follows the chassis. */
    int driveSign(Wagon wagon) {
        if (part != null) {
            var front = face(RotationTuple.get(part.rotation()));
            var forward = wagon.body.forward();
            if (front.axis() == forward.axis()) return front == forward ? 1 : -1;
        }
        return wagon.physicalSign();
    }

    private static Direction face(RotationTuple rotation) {
        return Direction.of(Blocks.rotate(rotation, 0, 0, 1));
    }

    private static float yaw(RotationTuple rotation, double turn) {
        var front = face(rotation);
        return (float) Math.IEEEremainder(Math.atan2(-front.dx, -front.dz) + turn, Math.TAU);
    }

    Pose at(World world, long pos, @Nullable Wagon wagon) {
        if (wagon == null) {
            var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
            return new Pose(new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5),
                yaw(rotation, 0), 0);
        }
        return on(wagon, part == null ? WagonPose.physical(world, pos, wagon) : WagonPose.body(world, pos, wagon));
    }

    /** Fittings use the physical bogie. All glued chairs share the rigid body's pivot and tangent. */
    Pose on(Wagon wagon, WagonPose pose) {
        if (part == null) return new Pose(fitted(pose), (float) pose.turn(Direction.NORTH), pose.pitch());
        // Glued parts are already reversed in their body's forward axis.
        var forward = wagon.body.forward();
        return new Pose(pose.center(part.dx(), part.dy(), part.dz(), forward),
            yaw(RotationTuple.get(part.rotation()), pose.turn(forward)), pose.pitch());
    }
}
