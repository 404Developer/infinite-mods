package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.freight.Parcel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** One world tick. Settle the drive, move existing hooks, then route waiting loads in stable block order. */
final class ChainLine {
    static final int STROKE = 24;
    private final World world;
    private final List<Wheel> wheels = new ArrayList<>();
    private final List<Site> trays = new ArrayList<>();
    private final Long2ObjectOpenHashMap<Wheel> byPosition = new Long2ObjectOpenHashMap<>();
    private record Route(String destination, boolean loose) {}
    private final Map<Route, Map<Wheel, Integer>> routes = new HashMap<>();

    static final class Wheel {
        final Site at;
        final ChainNode node;
        final Wheel[] peers = new Wheel[4];
        Site tray;
        boolean visited, blocked, paused, jammed, waiting;
        int visible;

        Wheel(Site at) {
            this.at = at;
            node = at.node();
        }

        boolean out(int side) {
            return peers[side] != null && node.rpm != 0 && (node.links[side] > 0) == (node.rpm > 0)
                && (node.branch < 0 || node.branch == side);
        }

        boolean receiver(String address, boolean loose) {
            if (tray == null || node.rpm == 0) return false;
            var t = tray.node();
            return !t.sending && Parcel.matches(t.destination(), address) && t.loose == loose && !tray.paused();
        }

        void waitFor(String reason) {
            waiting = true;
            node.status = reason;
        }
    }

    ChainLine(World world, long[] positions) {
        this.world = world;
        for (long pos : positions) {
            Site at = ChainConveyors.site(world, pos);
            if (at == null) continue;
            if (at.node().station()) {
                trays.add(at);
            } else {
                Wheel wheel = new Wheel(at);
                positions[wheels.size()] = pos;
                wheels.add(wheel);
                byPosition.put(pos, wheel);
            }
        }
        // A station can replace a wheel in the same tick. Keep displays for current wheels only.
        ChainDisplays.keep(world, Arrays.copyOf(positions, wheels.size()));
    }

    void tick() {
        for (Site tray : trays) {
            Wheel w = byPosition.get(BlockPos.offset(tray.pos(), Direction.UP));
            if (w != null) w.tray = tray;
            var t = tray.node();
            if (!tray.paused()) {
                if (t.stroke > 0) {
                    t.stroke--;
                    tray.save();
                }
                if (!t.sending && t.stroke == 0 && due(tray)) ChainPort.push(tray);
            }
            t.status = w == null ? "Place a wheel above" : t.cargo != null ? "Tray loaded" : "Ready";
        }
        for (Wheel w : wheels) connect(w);
        for (Wheel w : wheels) {
            if (!w.visited) drive(w);
        }
        // A handoff resets the exit. This prevents a hook from crossing a second span this tick.
        for (Wheel w : wheels) advance(w);
        for (Wheel w : wheels) receive(w);
        for (Wheel w : wheels) dispatch(w);
        for (Wheel w : wheels) {
            var c = w.node;
            String state = w.paused ? "Paused" : w.jammed || w.waiting ? "Jammed"
                : c.rpm < 0 ? "RunningBack" : c.rpm > 0 ? "Running" : Blocks.DEFAULT_STATE;
            if (c.kind == ChainNode.JUNCTION && c.branch >= 0 && !w.paused && !w.jammed && !w.waiting) {
                w.at.state((c.rpm == 0 ? "Pinned" : state) + c.branch);
            } else {
                w.at.state(state);
            }
            c.visuals.draw(w.at, w.visible, state);
        }
        for (Site tray : trays) {
            var t = tray.node();
            if (tray.paused()) t.status = "Paused by signal";
            tray.state(tray.paused() ? "Paused" : t.stroke > 0 ? (t.sending ? "Sending" : "Receiving")
                : t.cargo != null ? "Full" : t.sending ? "ReadySend" : "ReadyReceive");
        }
    }

    private boolean due(Site tray) {
        return Math.floorMod(world.getTick() + tray.x() * 3L + tray.z(), 5) == 0;
    }

    private void connect(Wheel w) {
        var c = w.node;
        if (c.cargo == null || c.exit >= 0 && c.links[c.exit] == 0) c.dock();
        for (int i = 0; i < 4; i++) {
            if (c.links[i] == 0) continue;
            long pos = c.other(w.at.pos(), i);
            var other = byPosition.get(pos);
            if (other == null) {
                var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                // A sleeping wheel still has a block type. Never mistake sleep or unload for a break.
                var template = Blocks.template(type, ChainNode.type);
                if (type != null && (template == null || template.station())) w.at.detach(i, w.at);
                continue;
            }
            if (other.node.links[i ^ 2] != -c.links[i]) {
                w.at.detach(i, w.at);
                continue;
            }
            w.peers[i] = other;
            if (c.links[i] > 0) {
                if (ChainConveyors.clear(w.at, i, c.length(i))) {
                    w.visible |= 1 << i;
                    other.visible |= 1 << (i ^ 2);
                } else {
                    w.blocked = true;
                }
            }
        }
    }

    private void drive(Wheel start) {
        List<Wheel> group = new ArrayList<>();
        group.add(start);
        start.visited = true;
        boolean paused = false;
        String fault = null;
        float rpm = 0, spare = 0;
        int remote = 0;
        var sources = new HashSet<KineticNetworks.Network>();
        var power = KineticNetworks.of(world);
        for (int i = 0; i < group.size(); i++) {
            Wheel w = group.get(i);
            Site at = w.at;
            paused |= at.paused();
            if (w.blocked) fault = "Clear the chain and the space below it";
            var shaft = power.node(at.x(), at.y(), at.z());
            if (shaft != null && shaft.isTurning()) {
                if (rpm != 0 && Math.abs(rpm - shaft.speed()) > .0001f) fault = "Drives disagree on speed or direction";
                rpm = shaft.speed();
                var network = shaft.network();
                if (sources.add(network)) spare += network.capacity() - network.stress();
            } else {
                if (shaft != null && shaft.network().status() != KineticNetworks.Status.IDLE)
                    fault = "Check the drive shaft · " + shaft.network().status();
                remote++;
            }
            for (Wheel other : w.peers) {
                if (other != null && !other.visited) {
                    group.add(other);
                    other.visited = true;
                }
            }
        }
        if (group.size() > KineticNetworks.MAX_NETWORK_SIZE) fault = "Split this line into smaller runs";
        // Direct hubs are charged by the shaft network. Charge the remaining hubs against its headroom.
        if (fault == null && remote * 2 * Math.abs(rpm) > spare + .0001f) fault = "Overloaded · Add drive capacity";
        for (Wheel w : group) {
            w.paused = paused;
            w.jammed = fault != null;
            w.node.rpm = paused || w.jammed ? 0 : rpm;
            w.node.status = paused ? "Paused by signal" : fault != null ? fault : rpm == 0 ? "Connect a shaft above"
                : w.node.connections() == 0 ? "Select a second wheel with a spool" : "Running";
            if (w.tray != null && w.node.rpm == 0) w.tray.node().status = w.node.status;
        }
    }

    private void advance(Wheel w) {
        var c = w.node;
        if (c.rpm == 0 || c.cargo == null || c.exit < 0) return;
        Wheel next = w.peers[c.exit];
        if (next == null) {
            w.waitFor("Waiting for the next wheel to load");
            return;
        }
        double step = ChainDisplays.step(world, c.rpm);
        if ((c.links[c.exit] > 0) != (c.rpm > 0)) {
            // Reversing brings the same hook home. Its cargo never changes owners partway through a span.
            c.distance -= step;
            if (c.distance <= 0) c.dock();
            c.status = "Returning";
            w.at.save();
            return;
        }
        int length = c.length(c.exit);
        double end = next.node.cargo == null ? length : length - .8;
        if (c.distance >= end) {
            w.waitFor("Next hook occupied");
            return;
        }
        c.distance = Math.min(end, c.distance + step);
        c.status = "Moving";
        if (c.distance >= length) {
            next.node.address(c.destination());
            next.node.cargo = c.take();
            next.node.dock();
            next.at.save();
            c.transfers++;
        }
        w.at.save();
    }

    private void receive(Wheel w) {
        var c = w.node;
        if (c.cargo == null || c.exit >= 0 || !w.receiver(c.destination(), !Parcel.box(c.cargo))) return;
        var t = w.tray.node();
        if (t.cargo != null || t.stroke > 0) return;
        t.cargo = c.take();
        dock(w, "Received");
    }

    private void dock(Wheel w, String status) {
        var t = w.tray.node();
        t.status = status;
        t.transfers++;
        t.stroke = STROKE;
        w.tray.save();
        w.at.save();
        w.tray.sound();
    }

    private void dispatch(Wheel w) {
        var c = w.node;
        if (c.rpm == 0 || c.exit >= 0) return;
        if (c.cargo == null && w.tray != null) {
            var t = w.tray.node();
            if (t.sending && !w.tray.paused() && t.stroke == 0) {
                if (t.cargo == null && due(w.tray))
                    ChainPort.pull(w.tray, s -> route(w, t.destination(s), t.loose) != null);
                if (t.cargo == null) return;
                String address = t.destination(t.cargo);
                if (route(w, address, t.loose) == null) {
                    t.status = "No open route to " + address;
                    w.waitFor(t.status);
                    return;
                }
                c.address(address);
                c.cargo = t.take();
                dock(w, "Sent");
            }
        }
        if (c.cargo == null) return;
        Integer side = route(w, c.destination(), !Parcel.box(c.cargo));
        if (side == null || side < 0) {
            w.waitFor("Waiting for an open receiver at " + c.destination());
            return;
        }
        c.exit = side;
        c.distance = 0;
        c.status = "Departing";
        w.at.save();
    }

    @Nullable
    private Integer route(Wheel w, String address, boolean loose) {
        var key = new Route(address, loose);
        return routes.computeIfAbsent(key, k -> paths(wheels, address, loose)).get(w);
    }

    /** One reverse breadth-first search per requested address and load type, even on a loop. */
    static Map<Wheel, Integer> paths(List<Wheel> wheels, String address, boolean loose) {
        Map<Wheel, Integer> exits = new HashMap<>();
        ArrayDeque<Wheel> queue = new ArrayDeque<>();
        for (Wheel w : wheels) {
            if (w.receiver(address, loose) && w.tray.node().cargo == null && w.tray.node().stroke == 0) {
                queue.add(w);
                exits.put(w, -1);
            }
        }
        while (!queue.isEmpty()) {
            Wheel current = queue.remove();
            for (int i = 0; i < 4; i++) {
                Wheel from = current.peers[i];
                if (from != null && from.out(i ^ 2) && exits.putIfAbsent(from, i ^ 2) == null) queue.add(from);
            }
        }
        return exits;
    }
}
