package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.building.WorkshopColours;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A passenger chair or control stand stays with its original part when the train changes ends. */
record RailSeat(String id, @Nullable WagonBody.Part part) {
    static final String CAB = "Kinetic_Train_Controls";
    static final String SEAT = "Kinetic_Seat";
    static final Set<String> CHAIRS = WorkshopColours.upholstered(SEAT);
    static final String OCCUPIED = "Occupied";
    // Moving props use an entity's nose. A placed block faces model +Z.
    static final Direction FRONT = Direction.NORTH;

    @Nullable
    static RailSeat stationary(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block != null && RailRiders.isSeat(block.getId()) ? new RailSeat(block.getId(), null) : null;
    }

    // The built-in riding position must never become an item, a display or an automatic animal seat.
    static boolean bare(Wagon wagon) {
        if (wagon.spacer || wagon.buddy != 0 || wagon.fitting != null || wagon.body != null
            || wagon.cargo != null || !wagon.mail.isEmpty() || ItemStack.isEmpty(wagon.frame)) return false;
        var id = wagon.frame.getItemId();
        return CartWorks.CART.equals(id) || "Rail_Kart".equals(id);
    }

    static List<RailSeat> places(Wagon wagon) {
        return bare(wagon) ? List.of(new RailSeat(SEAT, null)) : in(wagon);
    }

    /** Temporary riding clearance, never added to the paid manifest. */
    static WagonBody.Part ridingPosition(Wagon wagon) {
        return fitting(wagon.fitting == null ? new ItemStack(SEAT) : wagon.fitting);
    }

    static List<RailSeat> in(Wagon wagon) {
        if (wagon.spacer) return List.of();
        if (wagon.fitting != null && RailRiders.isSeat(wagon.fitting.getItemId())) {
            return List.of(new RailSeat(wagon.fitting.getItemId(), null));
        }
        if (wagon.body == null) return List.of();
        var seats = new ArrayList<RailSeat>();
        for (var part : wagon.body.parts()) {
            if (RailRiders.coachSeat(part.id())) seats.add(new RailSeat(part.id(), part));
        }
        return seats;
    }

    static String occupied(String id) {
        var block = BlockType.getAssetMap().getAsset(id);
        var variant = block == null ? null : block.getBlockForState(OCCUPIED);
        return variant == null ? id : variant.getId();
    }

    /** A direct fitting occupies the first block above the underframe. */
    static WagonBody.Part fitting(ItemStack item) {
        return new WagonBody.Part(0, 1, 0, item.getItemId(), RotationTuple.NONE_INDEX, item);
    }

    boolean cab() { return CAB.equals(id); }

    /** A replacement in the same cell must never inherit the old prop's interaction. */
    boolean installed(Wagon wagon) {
        if (part == null) return wagon.fitting == null ? SEAT.equals(id) && bare(wagon) : id.equals(wagon.fitting.getItemId());
        if (wagon.body == null || wagon.fitting != null) return false;
        for (var current : wagon.body.parts()) if (part == current) return true;
        return false;
    }

    /** The avatar stays upright on a grade. Its feet and the native mount have one world anchor. */
    record Pose(Vector3d center, float yaw, double pitch) {
        Vector3d feet() { return new Vector3d(center).sub(0, .5 * Math.cos(pitch), 0); }
    }

    static Vector3d fitted(WagonPose pose) {
        return pose.center(0, 1, 0, Direction.SOUTH);
    }

    /** Ahead follows the panel's orientation. A side console follows the chassis. */
    int driveSign(Wagon wagon) {
        if (part != null) {
            var front = face(RotationTuple.get(part.rotation()));
            var forward = wagon.body.forward();
            if (front.axis() == forward.axis()) return front == forward ? 1 : -1;
        }
        return wagon.physicalSign();
    }

    static Direction face(RotationTuple rotation) {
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

    /** The interaction is attached to the model origin even for an offset chair. */
    Vector3d target(World world, long pos, Wagon wagon) {
        if (part == null) return fitted(WagonPose.physical(world, pos, wagon));
        var pose = WagonPose.body(world, pos, wagon);
        return pose.center(part.dx(), part.dy(), part.dz(), wagon.body.forward());
    }

    /** Fittings use the physical bogie. All glued parts share the rigid body's pivot and tangent. */
    Pose on(Wagon wagon, WagonPose pose) {
        if (part == null) return new Pose(fitted(pose), (float) pose.turn(Direction.NORTH), pose.pitch());
        // Glued parts are already reversed in their body's forward axis.
        var forward = wagon.body.forward();
        float face = yaw(RotationTuple.get(part.rotation()), pose.turn(forward));
        if (!RailRiders.isSeat(id) && RailRiders.isChair(id)) {
            var seats = BlockType.getAssetMap().getAsset(id).getSeats();
            var offset = seats.getRotated(part.rotation())[0].getOffset();
            face += (float) Math.toRadians(seats.getRaw()[0].getYawOffSetDegrees());
            return new Pose(pose.center(part.dx() + offset.x(), part.dy() + offset.y(), part.dz() + offset.z(), forward),
                face, pose.pitch());
        }
        return new Pose(pose.center(part.dx(), part.dy(), part.dz(), forward), face, pose.pitch());
    }
}
