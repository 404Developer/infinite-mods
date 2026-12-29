package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidCooling;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.PumpPath.Tap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A single pressure step on the world thread. Each pump has one budget even when it draws
 * from a local tank and relays several other pumps. No live port survives this step.
 */
final class PumpPressure implements PumpPath.Flow {
    private static final int MAX_DRIVES = 64;

    private record Drive(MechanicalPump pump, int rate, Direction outlet, List<Tap> intake, List<Tap> discharge,
                         List<PumpPath.Step> joints, FluidSet bypass) {
        int remaining() { return rate - pump.moved; }

        boolean accepts(String fluid) {
            return remaining() > 0 && (pump.moved == 0 || pump.fluid.equals(fluid))
                && !bypass.allows(fluid);
        }
    }

    private record Stream(String fluid, Direction direction) {}
    private record Feed(Tap tap, PumpPath.Storage source) {}

    /** A relay receives the pressure left after all its siblings have been allocated their shares. */
    private static final class Branch {
        final Drive drive;
        final Branch parent;
        final Tap fromParent;
        int free;

        Branch(Drive drive, Branch parent, Tap fromParent) {
            this.drive = drive;
            this.parent = parent;
            this.fromParent = fromParent;
            free = drive.remaining();
        }

        int reserve(int amount) {
            for (Branch b = this; b != null; b = b.parent) amount = Math.min(amount, b.free);
            for (Branch b = this; b != null; b = b.parent) b.free -= amount;
            return amount;
        }

        void record(PumpPressure pressure, String fluid, int amount) {
            for (Branch b = this; b != null; b = b.parent) {
                var pump = b.drive.pump;
                pump.moved += amount;
                pump.fluid = fluid;
                pump.status = "Pumping";
                pump.relaying |= parent != null;
                if (b.fromParent != null) b.fromParent.count(pressure, fluid, amount, false);
            }
        }
    }

    private static final class Share {
        final Tap tap;
        final PumpPath.Storage storage;
        final Branch branch;
        final int capacity;
        int assigned;

        Share(Tap tap, PumpPath.Storage storage, Branch branch, int capacity) {
            this.tap = tap;
            this.storage = storage;
            this.branch = branch;
            this.capacity = capacity;
        }
    }

    private final Long2ObjectOpenHashMap<Drive> drives = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Stream> streams = new Long2ObjectOpenHashMap<>();
    private final PumpPath.Ports ports;
    private final PumpPath.Flow traffic;

    PumpPressure(PumpPath.Ports ports, PumpPath.Flow traffic) {
        this.ports = ports;
        this.traffic = traffic;
    }

    void add(long pos, MechanicalPump pump, PumpPath path, boolean reverse, int rate) {
        if (path.bypass().equals(FluidSet.ALL)) {
            pump.status = "Inlet and outlet joined";
            return;
        }
        Direction outlet = reverse ? path.front().opposite() : path.front();
        var input = reverse ? path.ahead() : path.back();
        var output = reverse ? path.back() : path.ahead();
        drives.put(pos, new Drive(pump, rate, outlet, input.taps(), output.taps(), output.joints(), path.bypass()));
    }

    boolean clear(long pos, String fluid, Direction direction) {
        Stream stream = streams.get(pos);
        return stream == null || stream.fluid.equals(fluid) && stream.direction != direction.opposite();
    }

    @Override
    public void passed(long pos, String fluid, Direction direction, int amount) {
        streams.put(pos, new Stream(fluid, direction));
        traffic.passed(pos, fluid, direction, amount);
    }

    /** A powered relay alone has no supply. Start a traversal only at a live extraction port. */
    void run(long pos) {
        Drive drive = drives.get(pos);
        if (drive == null || drive.remaining() == 0) return;
        var pump = drive.pump;
        var fluids = new ArrayList<String>();
        var sources = new ArrayList<Feed>();
        for (Tap tap : drive.intake) {
            if (drives.containsKey(tap.pos())) continue;
            for (var source : ports.find(tap.pos(), tap.face())) {
                if (!tap.supplies(source.port(), drive.bypass)) continue;
                String id = source.port().fluid();
                if (id.isEmpty() || !drive.accepts(id) || !tap.clear(this, id, true)) continue;
                if (!fluids.contains(id)) fluids.add(id);
                sources.add(new Feed(tap, source));
            }
        }
        if (sources.isEmpty()) {
            if (pump.moved == 0) pump.status = "No supply";
            return;
        }
        int first = pump.cursor++;
        Collections.rotate(fluids, first);
        for (String fluid : fluids) {
            var seen = new HashSet<>();
            var in = new ArrayList<Share>();
            int supply = 0;
            for (Feed feed : sources) {
                var source = feed.source;
                FluidPort port = source.port();
                if (!fluid.equals(port.fluid()) || seen.contains(source.identity())) continue;
                int amount = port.extract(fluid, Math.min(drive.remaining(), port.amount()), true);
                if (amount > 0) {
                    seen.add(source.identity());
                    in.add(new Share(feed.tap, source, null, amount));
                    supply = Math.min(drive.remaining(), supply + amount);
                }
            }
            if (supply == 0) continue;
            var out = outlets(pos, drive, seen, fluid, supply);
            if (out.isEmpty()) continue;
            Collections.rotate(out, first);
            Collections.rotate(in, first);
            int budget = allocate(out, supply);
            allocate(in, budget);
            if (deliver(in, out, fluid)) return;
        }
        if (pump.moved == 0) pump.status = "No compatible outlet with space";
    }

    private record Front(long pos, Drive drive, FluidPort tank, String liquid, int distance) {}

    /** Compare pressure at physical joints. A flowing branch can meet another supply at a tee,
     *  even where an upstream filter keeps the two liquids out of one another's supply arms. */
    void meet(World world, Cooling.Contacts contacts, long[] order) {
        if (drives.size() < 2) return;
        var fronts = new Long2ObjectOpenHashMap<Front>();
        var used = new LongOpenHashSet();
        for (long pos : order) {
            var drive = drives.get(pos);
            if (drive == null || drive.joints.isEmpty()) continue;
            var tank = reservoir(drive);
            if (tank == null) continue;
            var liquid = tank.fluid();
            Front other = null;
            long where = 0;
            int best = Integer.MAX_VALUE;
            for (var joint : drive.joints) {
                if (!joint.allowed().allows(liquid)) continue;
                var held = fronts.get(joint.pos());
                if (held == null || used.contains(held.pos) || held.liquid.equals(liquid)) {
                    if (held == null || used.contains(held.pos) || joint.distance() < held.distance) {
                        fronts.put(joint.pos(), new Front(pos, drive, tank, liquid, joint.distance()));
                    }
                    continue;
                }
                // Prefer the midpoint of a straight run and the closest contested joint at a fork.
                int distance = Math.max(joint.distance(), held.distance);
                if (distance < best && Cooling.joint(world, joint.pos())) {
                    best = distance;
                    where = joint.pos();
                    other = held;
                }
            }
            if (other == null) continue;
            used.add(other.pos);
            used.add(pos);
            String product = FluidCooling.product(other.liquid, liquid, false);
            int rate = Math.min(drive.rate, other.drive.rate);
            var a = other.drive.pump;
            var b = drive.pump;
            if (contacts.press(where, other.pos, pos, other.liquid, liquid, rate)
                    && Cooling.inside(world, where, product, other.tank, tank, other.liquid, liquid)) {
                a.fluid = other.liquid;
                b.fluid = liquid;
                a.moved = Math.max(a.moved, rate);
                b.moved = Math.max(b.moved, rate);
                a.status = b.status = product == null ? "Incompatible liquids burst the pipe" : "Liquids hardened in the pipe";
            } else {
                a.status = b.status = "Opposing liquids";
            }
        }
    }

    // Only shared tank ports guarantee that both withdrawals can commit together on the world thread.
    private FluidPort reservoir(Drive drive) {
        for (Tap tap : drive.intake) {
            if (drives.containsKey(tap.pos())) continue;
            for (var source : ports.find(tap.pos(), tap.face())) {
                var port = source.port();
                if (source.identity() instanceof TankVolume && tap.supplies(port, drive.bypass)
                        && (drive.pump.moved == 0 || drive.pump.fluid.equals(port.fluid()))
                        && tap.clear(this, port.fluid(), true)
                        && port.extract(port.fluid(), Cooling.MEASURE, true) == Cooling.MEASURE) return port;
            }
        }
        return null;
    }

    /** Follow only aligned, powered inlets. A cycle or a second route never creates another budget. */
    private List<Share> outlets(long pos, Drive start, Set<Object> seen, String fluid, int limit) {
        var out = new ArrayList<Share>();
        var queue = new ArrayDeque<Branch>();
        var visited = new LongOpenHashSet();
        visited.add(pos);
        queue.add(new Branch(start, null, null));
        while (!queue.isEmpty()) {
            Branch branch = queue.removeFirst();
            for (Tap tap : branch.drive.discharge) {
                if (!tap.accepts(fluid) || !tap.clear(this, fluid, false)) continue;
                Drive next = drives.get(tap.pos());
                if (next != null) {
                    if (next.outlet == tap.face().opposite() && next.accepts(fluid)
                            && visited.size() < MAX_DRIVES && visited.add(tap.pos())) {
                        queue.addLast(new Branch(next, branch, tap));
                    }
                    continue;
                }
                // Top up a matching reservoir before occupying another. One coupling receives one share.
                Share best = null;
                for (var sink : ports.find(tap.pos(), tap.face())) {
                    if (!sink.port().canInsert() || seen.contains(sink.identity())) continue;
                    int amount = sink.port().insert(fluid, Math.min(limit, branch.free), true);
                    if (amount <= 0) continue;
                    boolean match = fluid.equals(sink.port().fluid());
                    if (best == null || match) best = new Share(tap, sink, branch, amount);
                    if (match) break;
                }
                if (best != null) {
                    seen.add(best.storage.identity());
                    out.add(best);
                }
            }
        }
        return out;
    }

    /** Redistribute unused shares, respecting the slowest pump on every path. */
    private static int allocate(List<Share> ends, int budget) {
        int available = budget, active = ends.size();
        while (available > 0 && active > 0) {
            int each = Math.max(1, available / active);
            active = 0;
            for (Share end : ends) {
                int take = Math.min(available, Math.min(each, end.capacity - end.assigned));
                if (take <= 0) continue;
                if (end.branch != null) take = end.branch.reserve(take);
                if (take == 0) continue;
                end.assigned += take;
                available -= take;
                if (end.assigned < end.capacity) active++;
            }
        }
        return budget - available;
    }

    /** Simulate again for each actual pair so shared stores and finite world sources stay authoritative. */
    private boolean deliver(List<Share> in, List<Share> out, String fluid) {
        boolean moved = false;
        int i = 0, j = 0;
        while (i < in.size() && j < out.size()) {
            Share source = in.get(i), sink = out.get(j);
            int take = Math.min(source.assigned, sink.assigned);
            FluidPort from = source.storage.port();
            if (take > 0 && fluid.equals(from.fluid())) {
                int n = sink.storage.identity() instanceof HosePulley hose
                    ? hose.receive(from, fluid, take)
                    : sink.storage.port() instanceof PipeEnd end ? end.receive(from, fluid, take)
                    : FluidLookup.move(from, sink.storage.port(), take);
                if (n > 0) {
                    source.tap.count(this, fluid, n, true);
                    sink.branch.record(this, fluid, n);
                    sink.tap.count(this, fluid, n, false);
                    moved = true;
                }
            }
            source.assigned -= take;
            sink.assigned -= take;
            if (source.assigned == 0) i++;
            if (sink.assigned == 0) j++;
        }
        return moved;
    }
}
