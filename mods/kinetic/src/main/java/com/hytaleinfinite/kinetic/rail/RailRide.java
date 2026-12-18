package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.PassengerMount;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A single passenger follows the same arc as the chair for the whole trip. */
final class RailRide {
    final Ref<EntityStore> rider;
    final RailSeat seat;
    @Nullable final Wagon wagon;
    private final long coupling;
    private final PassengerMount mount;
    private int exitTicks;
    @Nullable private Vector3d landing;
    long pos;
    RailSeat.Pose pose;
    long movingAt = Long.MIN_VALUE;
    boolean seen;
    boolean leaving;

    private RailRide(Ref<EntityStore> rider, long pos, @Nullable Wagon wagon, RailSeat seat,
                     RailSeat.Pose pose, PassengerMount mount) {
        this.rider = rider;
        this.pos = pos;
        this.wagon = wagon;
        this.seat = seat;
        coupling = wagon == null ? 0 : Math.abs(wagon.link);
        this.pose = pose;
        this.mount = mount;
        seen = true;
    }

    static boolean interrupted(Ref<EntityStore> ref) { return PassengerMount.interrupted(ref); }
    static boolean available(World world, Ref<EntityStore> ref) { return PassengerMount.available(world, ref, true); }

    @Nullable
    static RailRide attach(World world, Ref<EntityStore> rider, long pos, @Nullable Wagon wagon,
                           RailSeat seat, RailSeat.Pose pose) {
        if (!RailRiders.isChair(seat.id())) return null;
        var mount = PassengerMount.attach(world, rider, pose.feet(), pose.yaw(), true);
        if (mount == null) return null;
        try {
            RailView.face(rider, pose.yaw());
            return new RailRide(rider, pos, wagon, seat, pose, mount);
        } catch (RuntimeException | Error error) {
            mount.release(false);
            throw error;
        }
    }

    boolean valid() {
        // Reversal changes which end leads. A lost coach must instead end the trip.
        return (wagon == null || Math.abs(wagon.link) == coupling) && mount.valid();
    }

    /** A platform edge can pass the chair between frames. While still mounted, try the live
     * landing on each step for at most one ordinary rail cell. Never delay a broken mount. */
    boolean dismounting(World world) {
        if (!valid()) return true;
        if (!leaving && !mount.crouched()) return false;
        leaving = true;
        if (wagon == null || wagon.parked && wagon.phase == 0 || !seat.installed(wagon)) return true;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != wagon) return true;
        landing = RailSpace.exit(world, this);
        return landing != null || ++exitTicks >= 2 * Wagon.HALF;
    }

    void follow(long location, RailSeat.Pose next) {
        pos = location;
        seen = true;
        mount.follow(next.feet(), next.yaw());
        RailView.turn(rider, pose.yaw(), next.yaw());
        pose = next;
    }

    void release(World world, boolean disembark) {
        leaving = true;
        if (!mount.release(disembark)) return;
        var actor = rider.getStore().getComponent(rider, TransformComponent.getComponentType());
        var exit = landing == null ? RailSpace.exit(world, this) : landing;
        if (actor != null && exit != null) RailView.stepOff(rider, actor, exit);
    }
}
