package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.freight.Parcel;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** One world tick. Settle the drive, move existing hooks, then route waiting loads in stable block order. */
final class ChainLine {
    static final int STROKE = 24;
    private static final double SPACING = .85;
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
        for (var hook : c.hooks) if (hook.exit >= 0 && c.links[hook.exit] == 0) hook.dock();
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
        float rpm = 0;
        boolean settling = false;
        KineticNetworks.Network network = null;
        var power = KineticNetworks.of(world);
        for (int i = 0; i < group.size(); i++) {
            Wheel w = group.get(i);
            Site at = w.at;
            paused |= at.paused();
            if (w.blocked) fault = "Clear the chain and the space below it";
            var shaft = power.node(at.x(), at.y(), at.z());
            if (shaft == null) {
                settling = true;
            } else {
                if (network != null && network != shaft.network()) settling = true;
                network = shaft.network();
                rpm = shaft.speed();
            }
            for (Wheel other : w.peers) {
                if (other != null && !other.visited) {
                    group.add(other);
                    other.visited = true;
                }
            }
        }
        if (group.size() > KineticNetworks.MAX_NETWORK_SIZE) fault = "Split this line into smaller runs";
        // Keep the connection through a jam or overload, so the next solve sees the same
        // conflicting sources and demand. Only a physical disconnect or pause opens the line.
        for (Wheel w : group) {
            if (publish(w, !paused && fault == null)) settling = true;
        }
        if (network != null && network.status() != KineticNetworks.Status.IDLE
                && network.status() != KineticNetworks.Status.RUNNING && fault == null && !settling) {
            fault = "Check the drive shaft · " + network.status();
        }
        if (settling) rpm = 0;
        for (Wheel w : group) {
            w.paused = paused;
            w.jammed = fault != null;
            w.node.rpm = paused || w.jammed ? 0 : rpm;
            w.node.status = paused ? "Paused by signal" : fault != null ? fault : rpm == 0 ? "Connect a shaft above or below"
                : w.node.connections() == 0 ? "Select a second wheel with a spool" : "Running";
            if (w.tray != null && w.node.rpm == 0) w.tray.node().status = w.node.status;
        }
    }

    private boolean publish(Wheel w, boolean active) {
        var current = w.node.driveLinks;
        int count = 0;
        boolean changed = false;
        if (active) {
            for (var other : w.peers) {
                if (other == null) continue;
                if (count >= current.size() || current.getLong(count) != other.at.pos()) changed = true;
                count++;
            }
        }
        if (!changed && count == current.size()) return false;
        long[] next = new long[count];
        if (active) {
            int index = 0;
            for (var other : w.peers) if (other != null) next[index++] = other.at.pos();
        }
        w.node.driveLinks = LongList.of(next);
        KineticNetworks.of(world).markDirty(w.at.x(), w.at.y(), w.at.z());
        return true;
    }

    private void advance(Wheel w) {
        var c = w.node;
        if (c.rpm == 0 || c.hooks.isEmpty()) return;
        double step = ChainDisplays.step(world, c.rpm);
        boolean changed = false;
        // Each lane advances from front to back. Arrival order on the wheel need not be
        // distance order after an exit was blocked or a returning hook docked.
        for (int side = 0; side < 4; side++) {
            var lane = new ArrayList<ChainHook>();
            for (var hook : c.hooks) if (hook.exit == side) lane.add(hook);
            if (lane.isEmpty()) continue;
            var next = w.peers[side];
            if (next == null) {
                w.waitFor("Waiting for the next wheel to load");
                continue;
            }
            if ((c.links[side] > 0) != (c.rpm > 0)) {
                for (var hook : lane) {
                    hook.distance -= step;
                    if (hook.distance <= 0) hook.dock();
                }
                c.status = "Returning";
                changed = true;
                continue;
            }
            lane.sort((a, b) -> Double.compare(b.distance, a.distance));
            int length = c.length(side);
            double end = length;
            for (var hook : lane) {
                if (!next.node.room()) end = Math.min(end, length - SPACING);
                if (hook.distance < end) {
                    hook.distance = Math.min(end, hook.distance + step);
                    changed = true;
                    c.status = "Moving";
                } else if (end == length - SPACING) {
                    w.waitFor("Next wheel full");
                }
                if (hook.distance >= length && next.node.room()) {
                    c.hooks.remove(hook);
                    hook.dock();
                    next.node.hooks.add(hook);
                    next.at.save();
                    c.transfers++;
                    changed = true;
                    end = length - SPACING;
                } else {
                    end = Math.max(0, hook.distance - SPACING);
                }
            }
        }
        if (changed) w.at.save();
    }

    private void receive(Wheel w) {
        var c = w.node;
        if (w.tray == null || c.hooks.isEmpty()) return;
        var t = w.tray.node();
        if (t.cargo != null || t.stroke > 0) return;
        for (int i = 0; i < c.hooks.size(); i++) {
            var hook = c.hooks.get(i);
            if (hook.exit < 0 && w.receiver(hook.destination, !Parcel.box(hook.cargo))) {
                t.cargo = c.hooks.remove(i).cargo;
                dock(w, "Received");
                return;
            }
        }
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
        if (c.rpm == 0) return;
        if (c.room() && w.tray != null) {
            var t = w.tray.node();
            if (t.sending && !w.tray.paused() && t.stroke == 0) {
                if (t.cargo == null && due(w.tray))
                    ChainPort.pull(w.tray, s -> route(w, t.destination(s), t.loose) != null);
                if (t.cargo != null) {
                    String address = t.destination(t.cargo);
                    if (route(w, address, t.loose) == null) {
                        t.status = "No open route to " + address;
                        w.waitFor(t.status);
                    } else {
                        c.hooks.add(new ChainHook(t.take(), address));
                        dock(w, "Sent");
                    }
                }
            }
        }
        // A waiting parcel must not obstruct useful work on a different branch.
        int busy = 0;
        for (var hook : c.hooks) if (hook.exit >= 0 && hook.distance < SPACING) busy |= 1 << hook.exit;
        for (var hook : c.hooks) {
            if (hook.exit >= 0) continue;
            Integer side = route(w, hook.destination, !Parcel.box(hook.cargo));
            if (side == null || side < 0) {
                w.waitFor("Waiting for an open receiver at " + hook.destination);
            } else if ((busy & 1 << side) == 0) {
                hook.exit = side;
                hook.distance = 0;
                busy |= 1 << side;
                if (!w.waiting) c.status = "Departing";
                w.at.save();
            }
        }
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
