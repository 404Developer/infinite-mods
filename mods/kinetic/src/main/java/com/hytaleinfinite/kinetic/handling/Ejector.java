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
        int capacity = Math.min(stack.getItem().getMaxStack(), h.batchSize());
        int accepted = Math.clamp(capacity - held, 0, stack.getQuantity());
        if (!simulate && accepted > 0) {
            h.cargo = stack.withQuantity(held + accepted);
        }
        return accepted;
    }

    static long landing(Station at) {
        var h = at.unit();
        return BlockPos.offset(at.pos(), h.distance * at.front().dx, h.rise, h.distance * at.front().dz);
    }

    private static ItemPort receiver(Station at) {
        long dest = landing(at);
        return Handling.target(at.world(), BlockPos.x(dest), BlockPos.y(dest), BlockPos.z(dest), Direction.UP);
    }

    static String aim(Station at, long target) {
        var h = at.unit();
        if (h.stage == FLIGHT) {
            return "Let the load land or crouch + F with empty hands to recover it";
        }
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

    private static double height(HandlingUnit h, double t) {
        double arch = .75 + .21 * h.distance + .55 * Math.abs(h.rise);
        return PAD + (1 + h.rise - PAD) * t + 4 * arch * t * (1 - t);
    }

    static Vector3d position(Station at) {
        var h = at.unit();
        double t = h.stage == FLIGHT ? h.progress : 0;
        return new Vector3d(at.x() + .5 + at.front().dx * t * h.distance,
            at.y() + height(h, t), at.z() + .5 + at.front().dz * t * h.distance);
    }

    /** Trace the load including headroom, only through loaded cells. Check each segment again in flight. */
    private static boolean clear(Station at, double from, double to) {
        var h = at.unit();
        int steps = Math.max(1, (int) Math.ceil((to - from) * (16 + 4 * (h.distance + Math.abs(h.rise)))));
        for (int i = 0; i <= steps; i++) {
            double t = from + (to - from) * i / steps;
            int along = (int) Math.floor(.5 + h.distance * t);
            int x = at.x() + at.front().dx * along, z = at.z() + at.front().dz * along;
            double y = at.y() + height(h, t);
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
            if (h.stage == IDLE && at.due()) {
                DroppedItems.collect(at.world(), new Vector3d(at.x(), at.y() + .5, at.z()),
                    new Vector3d(at.x() + 1, at.y() + 1.2, at.z() + 1), new Handling.Inlet(at));
            }
            if (h.stage == FLIGHT) {
                fly(at);
            } else if (h.cargo == null) {
                h.status = "Waiting for items";
            } else if (h.cargo.getQuantity() < Math.min(h.batchSize(), h.cargo.getItem().getMaxStack())) {
                h.status = "Waiting for a full load";
            } else if (at.rpm() == 0) {
                h.status = "Needs a turning shaft";
            } else {
                wind(at);
            }
        }

        if (h.openTicks > 0) {
            if (!"Launch".equals(Blocks.state(at.world(), at.x(), at.y(), at.z()))) {
                at.state("Launch");
                KineticNetworks.of(at.world()).playOnce(at.x(), at.y(), at.z(), .4);
            }
        } else {
            at.state(h.cargo == null || h.stage == FLIGHT ? Blocks.DEFAULT_STATE : "Loaded");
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
        var target = receiver(at);
        if (target == null || !target.canInsert() || target.insert(h.cargo, true) < h.cargo.getQuantity()) {
            h.status = "Landing port missing or full";
        } else if (!clear(at, 0, 1)) {
            h.status = "Flight path blocked or unloaded";
        } else {
            h.begin(FLIGHT);
            h.status = "Airborne";
            h.openTicks = Math.max(1, Math.round(.4f * at.world().getTps()));
            at.save();
            at.sound("SFX_Kinetic_Eject");
        }
    }

    private static void fly(Station at) {
        var h = at.unit();
        double seconds = .45 + .07 * Math.hypot(h.distance, h.rise);
        double next = Math.min(1, h.progress + 1 / (seconds * at.world().getTps()));
        if (!clear(at, h.progress, next)) {
            h.status = "Flight paused · Clear the path";
            return;
        }
        if (h.progress != next) {
            h.progress = next;
            h.status = "Airborne";
            at.save();
        }
        if (next == 1) {
            var target = receiver(at);
            int put = target == null || !target.canInsert() ? 0 : target.insert(h.cargo, false);
            if (put > 0) {
                h.give(put);
                at.save();
            }
            if (h.cargo == null) {
                h.begin(IDLE);
                h.status = "Delivered";
            } else {
                h.status = "Landing blocked · Holding cargo";
            }
        }
    }
}
