package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import java.util.HashMap;
import java.util.Map;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** One trip at a time per pair. The first endpoint in packed order advances both ends together. */
final class DroneRoutes {
    private record Dock(DroneStation pad, boolean ready) {}

    private DroneRoutes() {}

    static void tick(World world, long[] positions, TransmissionDisplays displays) {
        if (positions.length == 0) {
            return;
        }
        Map<Long, Dock> docks = new HashMap<>();
        for (long pos : positions) {
            var pad = station(world, pos);
            if (pad != null) {
                pad.beginTick(pos);
                if (!pad.linked() && pad.carrying() && pad.input().isEmpty()) {
                    pad.cancel();
                    changed(world, pos);
                }
                docks.put(pos, new Dock(pad, ready(world, pos)));
            }
        }
        for (long pos : positions) {
            var dock = docks.get(pos);
            if (dock == null || !dock.pad.linked()) {
                continue;
            }
            var pad = dock.pad;
            long dest = pad.links.position(0);
            var other = docks.get(dest);
            if (dest == pos || distance(pos, dest) > RANGE || (other == null
                ? gone(world, dest, true) : other.pad.links.keyTo(pos) != pad.links.key(0))) {
                pad.links.forget(dest);
                pad.cancel();
                changed(world, pos);
            } else if (other != null && pos < dest && dock.ready && other.ready) {
                pair(world, pos, pad, dest, other.pad, displays);
            }
        }
        for (long pos : positions) {
            var dock = docks.get(pos);
            if (dock == null) {
                continue;
            }
            if (dock.ready && !dock.pad.linked()) {
                moveBay(world, pos, dock.pad);
            }
            show(world, pos, dock.pad, dock.ready);
        }
    }

    /** On a link-tool click, both indicators change immediately without advancing the clock. */
    static void refresh(World world, long pos, DroneStation pad) {
        show(world, pos, pad, ready(world, pos));
    }

    private static void show(World world, long pos, DroneStation pad, boolean ready) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var frames = BlockFrames.of(world);
        if (!ready) {
            // Disassembly owns Fold and Unfold. A stale hold would freeze that animation.
            frames.letGo(x, y, z);
            return;
        }
        String state = state(pad);
        boolean switched = !state.equals(Blocks.state(world, x, y, z));
        if (switched && !Blocks.setState(world, x, y, z, state)) {
            frames.letGo(x, y, z);
            return;
        }
        float frame = switch (state) {
            case "Stowing", "Retrieving" -> DroneStation.STOW_FRAMES * pad.stowProgress();
            case "Working", "Receiving" -> DroneStation.DOOR_FRAMES * pad.doorOpen();
            default -> -1;
        };
        if (frame < 0) {
            frames.letGo(x, y, z);
        } else if (switched || frames.frame(x, y, z) != frame) {
            frames.hold(x, y, z, frame);
        }
    }

    private static String state(DroneStation pad) {
        if (!pad.linked()) {
            return pad.stowProgress() > 0 ? "Retrieving" : Assembly.BUILT;
        }
        if (!pad.stowed()) {
            return "Stowing";
        }
        // A paused flight keeps its clear deck and its exact hatch position at both ends.
        if (pad.carrying()) {
            return "Working";
        }
        if (pad.cargoCount() > 0) {
            return "Receiving";
        }
        return switch (pad.status()) {
            case PAUSED, UNLOADED -> "Paused";
            case FULL, FILTERED, ADDRESS -> "Full";
            default -> "Linked";
        };
    }

    private static void moveBay(World world, long pos, DroneStation pad) {
        if (pad.moveBay(world.getTps())) {
            changed(world, pos);
        }
    }

    private static void pair(World world, long left, DroneStation a, long right, DroneStation b,
                             TransmissionDisplays displays) {
        boolean stopped = paused(world, left) || paused(world, right);
        // Store both parked craft before reserving a manifest, even on a route awaiting power.
        if (!a.stowed() || !b.stowed()) {
            if (stopped) {
                a.status = b.status = Status.PAUSED;
            } else {
                moveBay(world, left, a);
                moveBay(world, right, b);
                a.status = b.status = a.stowed() && b.stowed() ? Status.IDLE : Status.STOWING;
            }
            return;
        }
        Status hold = stopped ? Status.PAUSED : a.address() != b.address() ? Status.ADDRESS : null;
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
            sound(world, from, "Drone_Launch");
        }
        if (sender.status == Status.FLYING) {
            // Cue touchdown as the landing gear crosses the open deck, before the doors close.
            float touchdown = 1 - .70f / sender.duration();
            boolean above = sender.progress() < touchdown;
            boolean arrived = sender.advance(world.getTps());
            changed(world, from);
            if (above && sender.progress() >= touchdown) {
                sound(world, to, "Drone_Land");
                var deck = TransmissionDisplays.deck(world, to);
                ParticleUtil.spawnParticleEffect("Circuitry_Drone_Land", deck.add(0, -.25, 0), world.getEntityStore().getStore());
            }
            if (arrived) {
                sender.deliver(receiver);
                changed(world, to);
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
