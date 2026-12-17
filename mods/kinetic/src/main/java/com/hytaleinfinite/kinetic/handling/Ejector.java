package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** The spring winds under load. A flight is a saved fraction of an arc, never a second real stack. */
final class Ejector {
    private static final double PAD = 20 / 32.0;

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
        return landing(at, at.unit().distance, at.unit().rise);
    }

    private static long landing(Station at, int distance, int rise) {
        return BlockPos.offset(at.pos(), distance * at.front().dx, rise, distance * at.front().dz);
    }

    private static ItemPort receiver(Station at, long dest) {
        return Handling.target(at.world(), BlockPos.x(dest), BlockPos.y(dest), BlockPos.z(dest), Direction.UP);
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

    private static double height(int distance, int rise, double t) {
        double arch = .75 + .21 * distance + .55 * Math.abs(rise);
        return PAD + (1 + rise - PAD) * t + 4 * arch * t * (1 - t);
    }

    static Vector3d position(Station at, EjectorFlight flight) {
        if (flight == null) return new Vector3d(at.x() + .5, at.y() + PAD, at.z() + .5);
        double t = flight.progress;
        return new Vector3d(at.x() + .5 + at.front().dx * t * flight.distance,
            at.y() + height(flight.distance, flight.rise, t), at.z() + .5 + at.front().dz * t * flight.distance);
    }

    /** Trace the load including headroom, only through loaded cells. Check each segment again in flight. */
    private static boolean clear(Station at, int distance, int rise, double from, double to) {
        int steps = Math.max(1, (int) Math.ceil((to - from) * (16 + 4 * (distance + Math.abs(rise)))));
        for (int i = 0; i <= steps; i++) {
            double t = from + (to - from) * i / steps;
            int along = (int) Math.floor(.5 + distance * t);
            int x = at.x() + at.front().dx * along, z = at.z() + at.front().dz * along;
            double y = at.y() + height(distance, rise, t);
            for (int cell = (int) Math.floor(y); cell <= (int) Math.floor(y + .35); cell++) {
                if (along == 0 && cell == at.y()) {
                    continue;
                }
                if (!Blocks.isClear(Blocks.type(at.world(), x, cell, z))) {
                    return false;
                }
            }
        }
        return true;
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
                if (h.launchSize() > 0 && h.cargo.getQuantity() < h.capacity(h.cargo)) {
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
        var target = receiver(at, landing(at));
        if (target == null || !target.canInsert() || target.insert(h.cargo, true) < h.cargo.getQuantity()) {
            h.status = "Landing port missing or full";
        } else if (!clear(at, h.distance, h.rise, 0, 1)) {
            h.status = "Flight path blocked or unloaded";
        } else {
            h.flights.add(new EjectorFlight(h.cargo, h.distance, h.rise, 0));
            h.cargo = null;
            h.begin(IDLE);
            h.status = "Airborne";
            h.openTicks = Math.max(1, Math.round(.4f * at.world().getTps()));
            at.save();
            at.sound("SFX_Kinetic_Eject");
        }
    }

    private static boolean fly(Station at, EjectorFlight flight) {
        var h = at.unit();
        double seconds = .45 + .07 * Math.hypot(flight.distance, flight.rise);
        double next = Math.min(1, flight.progress + 1 / (seconds * at.world().getTps()));
        if (!clear(at, flight.distance, flight.rise, flight.progress, next)) {
            h.status = "Flight paused · Clear the path";
            return false;
        }
        if (flight.progress != next) {
            flight.progress = next;
            h.status = "Airborne";
            at.save();
        }
        if (next < 1) return false;
        var target = receiver(at, landing(at, flight.distance, flight.rise));
        int put = target == null || !target.canInsert() ? 0 : target.insert(flight.cargo, false);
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
