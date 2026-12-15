package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import java.util.HashMap;
import java.util.Map;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** One trip at a time per pair. The first endpoint in packed order advances both ends together. */
final class DroneRoutes {
    private DroneRoutes() {}

    static void tick(World world, long[] positions, TransmissionDisplays displays) {
        if (positions.length == 0) {
            return;
        }
        Map<Long, DroneStation> pads = new HashMap<>();
        for (long pos : positions) {
            var pad = station(world, pos);
            if (pad != null) {
                pad.beginTick(pos);
                if (!pad.linked() && pad.carrying() && pad.input().isEmpty()) {
                    pad.cancel();
                    changed(world, pos);
                }
                pads.put(pos, pad);
            }
        }
        for (long pos : positions) {
            var pad = pads.get(pos);
            if (pad == null || !pad.linked()) {
                continue;
            }
            long dest = pad.links.position(0);
            var other = pads.get(dest);
            if (dest == pos || distance(pos, dest) > RANGE || (other == null
                ? gone(world, dest, true) : other.links.keyTo(pos) != pad.links.key(0))) {
                pad.links.forget(dest);
                pad.cancel();
                changed(world, pos);
            } else if (other != null && pos < dest && ready(world, pos) && ready(world, dest)) {
                pair(world, pos, pad, dest, other, displays);
            }
        }
        for (long pos : positions) {
            var pad = pads.get(pos);
            if (pad != null && ready(world, pos)) {
                Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), state(pad));
            }
        }
    }

    private static String state(DroneStation pad) {
        // Only a docked machine may show the parked craft. Keep the pad clear during a hold.
        if (pad.carrying()) {
            return "Working";
        }
        if (pad.cargoCount() > 0) {
            return "Receiving";
        }
        return switch (pad.status()) {
            case PAUSED, UNLOADED -> "Paused";
            case FULL, FILTERED, ADDRESS -> "Full";
            default -> Assembly.BUILT;
        };
    }

    private static void pair(World world, long left, DroneStation a, long right, DroneStation b,
                             TransmissionDisplays displays) {
        Status hold = paused(world, left) || paused(world, right) ? Status.PAUSED
            : a.address() != b.address() ? Status.ADDRESS : null;
        if (hold != null) {
            a.status = b.status = hold;
        } else {
            a.status = a.check(b);
            b.status = b.check(a);
            if (a.status == Status.IDLE && (b.status == Status.FULL || b.status == Status.FILTERED)) {
                a.status = b.status;
            }
            if (b.status == Status.IDLE && (a.status == Status.FULL || a.status == Status.FILTERED)) {
                b.status = a.status;
            }
        }
        if (a.carrying() || b.carrying()) {
            if (a.carrying()) {
                fly(world, left, a, right, b, displays);
            } else {
                fly(world, right, b, left, a, displays);
            }
        } else if (a.status == Status.FLYING && (b.status != Status.FLYING || !a.yieldNext)) {
            fly(world, left, a, right, b, displays);
        } else if (b.status == Status.FLYING) {
            fly(world, right, b, left, a, displays);
        }
    }

    private static void fly(World world, long from, DroneStation sender, long to, DroneStation receiver,
                            TransmissionDisplays displays) {
        if (!sender.carrying()) {
            sender.launch();
            changed(world, from);
            sound(world, from, "Drone_Launch");
        }
        if (sender.status == Status.FLYING) {
            boolean arrived = sender.advance(world.getTps());
            changed(world, from);
            if (arrived) {
                sender.deliver(receiver);
                changed(world, to);
                sound(world, to, "Drone_Land");
                var deck = TransmissionDisplays.deck(world, to);
                ParticleUtil.spawnParticleEffect("Circuitry_Drone_Land", deck.add(0, -.25, 0), world.getEntityStore().getStore());
                return;
            }
            receiver.status = Status.RECEIVING;
        } else {
            receiver.status = sender.status;
        }
        receiver.inbound(sender);
        displays.flight(world, from, to, sender);
    }
}
