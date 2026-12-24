package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Reserve the receiving hatch of an existing flight first. Unpaid departures try the next
 * available matching route in cyclic order. A pad can stow, fly or land only once each tick. */
final class DroneRoutes {
    private record Dock(DroneStation pad, boolean ready, boolean stopped) {}

    private DroneRoutes() {}

    static void tick(World world, long[] positions, TransmissionDisplays displays) {
        if (positions.length == 0) return;
        Map<Long, Dock> docks = new HashMap<>();
        Set<Long> busy = new HashSet<>();
        for (long pos : positions) {
            var pad = station(world, pos);
            if (pad == null) continue;
            boolean ready = ready(world, pos);
            if (ready) pad.upgrades(UpgradeRack.station(world, pos), world.getTps());
            if (pad.parcel != null && pad.parcel.accepted()) {
                pad.settle();
                changed(world, pos);
            }
            pad.beginTick(pos);
            docks.put(pos, new Dock(pad, ready, !ready || paused(world, pos, pad)));
        }
        for (var entry : docks.entrySet()) {
            long pos = entry.getKey();
            var dock = entry.getValue();
            var pad = dock.pad;
            boolean available = !pad.remotes.isEmpty() && DroneExchange.available(world, pos, pad);
            boolean connected = available;
            for (int i = pad.links.count() - 1; i >= 0; i--) {
                long dest = pad.links.position(i);
                var other = docks.get(dest);
                if (dest == pos || (other == null ? gone(world, dest, true) : other.pad.links.keyTo(pos) != pad.links.key(i))) {
                    pad.links.forget(dest);
                    changed(world, pos);
                } else if (other != null && other.ready) {
                    available |= !other.stopped;
                    connected = true;
                }
            }
            if (pad.carrying() && pad.indexOf(pad.active) < 0) {
                pad.cancel();
                changed(world, pos);
                if (pad.carrying()) busy.add(pos);
            }
            if (pad.landing()) {
                busy.add(pos);
            } else if (!dock.ready || !pad.linked()) {
                if (dock.ready) moveBay(world, pos, pad);
                busy.add(pos);
            } else if (!pad.stowed()) {
                if (dock.stopped || !available && connected) pad.status = Status.PAUSED;
                else if (available) {
                    moveBay(world, pos, pad);
                    pad.status = pad.stowed() ? Status.IDLE : Status.STOWING;
                }
                busy.add(pos);
            } else if (dock.stopped) pad.status = Status.PAUSED;
        }
        // A direct flight belongs to the destination from the moment it accepts. The sender
        // can disappear entirely. When still present it shows the same clock, without a load.
        for (var entry : docks.entrySet()) {
            long pos = entry.getKey();
            var dock = entry.getValue();
            if (!dock.pad.landing() || !dock.ready) continue;
            var pad = dock.pad;
            var source = pad.indexOf(pad.active) < 0 || pad.foreign() ? null : docks.get(pad.target());
            if (source != null && source.ready && source.pad.indexOf(pad.active) >= 0
                    && !source.pad.carrying() && !busy.contains(pad.target())) {
                busy.add(pad.target());
                source.pad.select(pad.target(), source.pad.indexOf(pad.active));
            } else source = null;
            arrival(world, pos, pad, dock.stopped, source == null ? null : source.pad, displays);
        }
        // An in-flight manifest is tied to its original key even if another link is added.
        for (long pos : positions) {
            var dock = docks.get(pos);
            if (dock == null || busy.contains(pos) || !dock.pad.carrying()) continue;
            var pad = dock.pad;
            dispatch(world, pos, pad, pad.indexOf(pad.active), docks, busy, displays);
            busy.add(pos);
        }
        for (long pos : positions) {
            var dock = docks.get(pos);
            if (dock == null || !dock.ready || !dock.pad.stowed() || dock.pad.remotes.isEmpty()
                    || dock.pad.landing() || busy.contains(pos) && !dock.pad.carrying()) continue;
            if (DroneExchange.receive(world, pos, dock.pad)) busy.add(pos);
        }
        for (int priority = 0; priority < 2; priority++) {
            for (long pos : positions) {
                var dock = docks.get(pos);
                if (dock == null || busy.contains(pos)) continue;
                var pad = dock.pad;
                if (pad.yieldNext != (priority == 1)) continue;
                if (pad.forwarding()) {
                    dispatch(world, pos, pad, pad.indexOf(pad.relayKey), docks, busy, displays);
                    continue;
                }
                for (int offset = 0; offset < pad.routes(); offset++) {
                    int i = Math.floorMod(pad.next + offset, pad.routes());
                    if (dispatch(world, pos, pad, i, docks, busy, displays)) break;
                }
            }
        }
        for (var entry : docks.entrySet()) {
            long pos = entry.getKey();
            var dock = entry.getValue();
            if (dock.pad.interrupted || station(world, pos) != dock.pad) continue;
            if (!dock.pad.remotes.isEmpty()) {
                DroneExchange.publish(world, pos, dock.pad, dock.ready);
                if (dock.pad.interrupted) continue;
                if (dock.ready) displays.crossing(world, pos, dock.pad);
            }
            if (dock.ready && dock.pad.recharge(world.getTps())) changed(world, pos);
            show(world, pos, dock.pad, dock.ready);
        }
    }

    private static boolean dispatch(World world, long pos, DroneStation pad, int i, Map<Long, Dock> docks,
                                    Set<Long> busy, TransmissionDisplays displays) {
        if (i < 0 || i >= pad.routes() || pad.interrupted || station(world, pos) != pad) return false;
        pad.select(pos, i);
        if (pad.foreign()) {
            if (!DroneExchange.dispatch(world, pos, pad, i)) return false;
            busy.add(pos);
            return true;
        }
        long dest = pad.target();
        var other = docks.get(dest);
        if (other == null || !other.ready || other.pad.interrupted || busy.contains(dest) || other.pad.carrying()
                || station(world, dest) != other.pad || other.pad.links.keyTo(pos) != pad.key(i)) {
            if (other != null && other.ready && !other.pad.stowed()) pad.status = other.pad.status;
            return false;
        }
        var receiver = other.pad;
        var hold = docks.get(pos).stopped || other.stopped ? Status.PAUSED
            : pad.address() != receiver.address() ? Status.ADDRESS : DroneRelay.hold(world, pos, pad);
        if (pad.interrupted || receiver.interrupted) return false;
        Status status = hold == null ? pad.check(receiver) : hold;
        if (status != Status.IDLE || pad.status == Status.UNLOADED) pad.status = status;
        if (pad.carrying() || status == Status.FLYING) {
            busy.add(pos);
            busy.add(dest);
            receiver.select(dest, receiver.indexOf(pad.key(i)));
            fly(world, pos, pad, dest, receiver, displays);
            return true;
        }
        if (status == Status.ADDRESS || status == Status.PAUSED || status == Status.FULL
                || status == Status.FLUID || status == Status.FILTERED) receiver.status = status;
        return false;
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
        if (pad.landing()) return "Receiving";
        if (!pad.linked()) {
            return pad.stowProgress() > 0 ? "Retrieving" : Assembly.BUILT;
        }
        if (!pad.stowed()) {
            return "Stowing";
        }
        // A paused flight keeps its clear deck and its exact hatch position at both ends.
        if (pad.departing()) {
            return "Working";
        }
        if (pad.receiving()) {
            return "Receiving";
        }
        return switch (pad.status()) {
            case PAUSED, UNLOADED -> "Paused";
            case FULL, FLUID, FILTERED, ADDRESS, RESTRICTED, CYCLE -> "Full";
            default -> "Linked";
        };
    }

    private static void moveBay(World world, long pos, DroneStation pad) {
        if (pad.moveBay(world.getTps())) {
            changed(world, pos);
        }
    }

    private static void fly(World world, long from, DroneStation sender, long to, DroneStation receiver,
                            TransmissionDisplays displays) {
        if (!sender.carrying()) {
            sender.launch(world.getName(), from);
            sound(world, from, "Drone_Launch");
        }
        if (sender.direct() && sender.status == Status.FLYING) {
            sender.commit(receiver);
            changed(world, from);
            arrival(world, to, receiver, false, sender, displays);
            return;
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

    private static void arrival(World world, long pos, DroneStation pad, boolean stopped, DroneStation source,
                                TransmissionDisplays displays) {
        pad.status = stopped ? Status.PAUSED : Status.RECEIVING;
        if (!stopped) {
            boolean arrived = pad.advance(world.getTps());
            changed(world, pos);
            if (arrived && pad.land()) {
                sound(world, pos, "Drone_Land");
                var deck = TransmissionDisplays.deck(world, pos);
                ParticleUtil.spawnParticleEffect("Circuitry_Drone_Land", deck.add(0, -.25, 0), world.getEntityStore().getStore());
                if (source != null) source.touchdown();
                return;
            }
        }
        if (source != null) {
            source.preview(pad.progress(), pad.duration(), pad.cargo(), pad.cargoCount(), pad.fluidType(), pad.fluidCargo(), stopped);
            displays.flight(world, pad.target(), pos, pad);
        }
    }
}
