package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** The spring winds under load. A flight is a saved fraction of an arc, never a second real stack. */
final class Ejector {
    private Ejector() {}

    static int load(HandlingUnit h, ItemStack stack, boolean simulate) {
        if (h.stage != IDLE || h.cargo != null && !h.cargo.isStackableWith(stack)) {
            return 0;
        }
        int held = h.cargo == null ? 0 : h.cargo.getQuantity();
        int capacity = h.capacity(stack);
        int accepted = Math.clamp(capacity - held, 0, stack.getQuantity());
        if (!simulate && accepted > 0) {
            h.cargo = stack.withQuantity(held + accepted);
        }
        return accepted;
    }

    static long landing(Station at) {
        return new EjectorArc(at, at.unit().distance, at.unit().rise).landing();
    }

    private static ItemPort receiver(Station at, long dest) {
        int x = BlockPos.x(dest), y = BlockPos.y(dest), z = BlockPos.z(dest);
        var belt = Belts.landing(at.world(), x, y, z);
        return belt != null ? belt : Handling.target(at.world(), x, y, z, Direction.UP);
    }

    static String aim(Station at, long target) {
        var h = at.unit();
        int dx = BlockPos.x(target) - at.x(), dz = BlockPos.z(target) - at.z();
        int distance = dx * at.front().dx + dz * at.front().dz;
        int rise = BlockPos.y(target) - at.y();
        if (distance < 1 || distance > HandlingUnit.RANGE || Math.abs(rise) > HandlingUnit.RISE
            || dx != distance * at.front().dx || dz != distance * at.front().dz) {
            return "Mark a landing 1–32 blocks straight ahead, up or down at most 32";
        }
        h.distance = distance;
        h.rise = rise;
        h.begin(IDLE);
        at.save();
        return Handling.settings(at);
    }

    static Vector3d position(Station at, EjectorFlight flight) {
        return flight == null ? new Vector3d(at.x() + .5, at.y() + EjectorArc.PAD, at.z() + .5)
            : new EjectorArc(at, flight.distance, flight.rise).point(flight.progress);
    }

    static void tick(Station at, boolean locked) {
        var h = at.unit();
        if (!locked) {
            if (h.cargo == null && h.flights.isEmpty()) h.status = "Waiting for items";
            for (var iterator = h.flights.iterator(); iterator.hasNext();) {
                if (fly(at, iterator.next())) iterator.remove();
            }
            if (h.stage == IDLE && at.due()) {
                DroppedItems.collect(at.world(), new Vector3d(at.x(), at.y() + .5, at.z()),
                    new Vector3d(at.x() + 1, at.y() + 1.2, at.z() + 1), new Handling.Inlet(at));
            }
            if (h.cargo != null) {
                if (EjectorTop.busy(at)) {
                    h.status = "Processing on the spring";
                } else if (h.launchSize() > 0 && h.cargo.getQuantity() < h.capacity(h.cargo)) {
                    h.status = "Waiting for a full load";
                } else if (at.rpm() == 0) {
                    h.status = "Needs a turning shaft";
                } else if (h.inFlight() >= 16) {
                    h.status = "Waiting for landings";
                } else {
                    wind(at);
                }
            }
        }

        if (h.riders != null || at.due() && !locked && h.cargo == null && at.rpm() > 0) {
            if (h.riders == null) h.riders = new EjectorRiders();
            h.riders.tick(at, locked);
        }
        if (h.openTicks > 0) {
            if (!"Launch".equals(Blocks.state(at.world(), at.x(), at.y(), at.z()))) {
                at.state("Launch");
                KineticNetworks.of(at.world()).playOnce(at.x(), at.y(), at.z(), .4);
            }
        } else {
            at.state(h.cargo == null ? Blocks.DEFAULT_STATE : "Loaded");
        }
    }

    private static void wind(Station at) {
        var h = at.unit();
        if (h.stage == IDLE) {
            h.begin(CHARGING);
        }
        if (h.progress < 1) {
            double length = Math.hypot(h.distance, h.rise);
            h.progress = Math.min(1, h.progress + 20 * at.rpm() / (256 * length * at.world().getTps()));
            h.status = "Winding";
            at.save();
        }
        if (h.progress < 1 || !at.due()) {
            return;
        }
        var hit = new EjectorArc(at, h.distance, h.rise).trace(0, 1);
        var target = hit.unloaded() ? null : receiver(at, hit.block());
        if (hit.unloaded()) {
            h.status = "Flight path unloaded";
        } else if (target != null && (!target.canInsert() || target.insert(h.cargo, true) <= 0)) {
            h.status = "Waiting for landing space";
        } else {
            h.flights.add(new EjectorFlight(h.cargo, h.distance, h.rise, 0));
            h.cargo = null;
            EjectorTop.next(h);
            h.begin(IDLE);
            h.status = "Airborne";
            h.openTicks = Math.max(1, Math.round(.4f * at.world().getTps()));
            at.save();
            at.sound("SFX_Kinetic_Eject");
        }
    }

    private static boolean fly(Station at, EjectorFlight flight) {
        var h = at.unit();
        double seconds = Handling.flightSeconds(flight.distance, flight.rise);
        double next = Math.min(1, flight.progress + 1 / (seconds * at.world().getTps()));
        var arc = new EjectorArc(at, flight.distance, flight.rise);
        var hit = arc.trace(flight.progress, next);
        if (hit != null) {
            if (hit.unloaded()) {
                h.status = "Flight paused · Path unloaded";
                return false;
            }
            next = hit.t();
        }
        if (flight.progress != next) {
            flight.progress = next;
            h.status = "Airborne";
            at.save();
        }
        if (hit == null) return false;
        var target = receiver(at, hit.block());
        int put;
        if (target == null) {
            // An open landing produces a real drop only after the world accepts ownership.
            var point = arc.point(next);
            if (next == 1) point.y += .08;
            put = DroppedItems.spawn(at.world(), point, new Vector3d(), flight.cargo) == null
                ? 0 : flight.cargo.getQuantity();
        } else {
            put = !target.canInsert() ? 0 : target.insert(flight.cargo, false);
        }
        if (put > 0) {
            h.record(put);
            at.save();
            int left = flight.cargo.getQuantity() - put;
            if (left <= 0) {
                h.status = "Delivered";
                return true;
            }
            flight.cargo = flight.cargo.withQuantity(left);
        }
        h.status = "Landing blocked · Holding cargo";
        return false;
    }
}
