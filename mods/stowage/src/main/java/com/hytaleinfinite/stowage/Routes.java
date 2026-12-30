package com.hytaleinfinite.stowage;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ItemPort.StockStamp;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Cache physical paths only. Access, side settings, stock and revisions remain live on every call. */
final class Routes {
    private Routes() {}
    private static final WorldCache<HashMap<Long, Plan>> PLANS = new WorldCache<>();
    private record Step(long pos, int parent, Direction side, UUID expected, boolean liquid,
                        boolean through, Long gap, int priority) {}
    private record Plan(UUID controller, StoreLinks settings, List<Step> steps, Set<Long> watched,
                        Map<Long, Integer> paths, Set<Long> boundaries, int missing, Watch watch) {}
    record Reservoir(long pos, Cistern tank, Direction face, int closed) {}
    record Result(List<Wall.Member> items, List<Reservoir> tanks, int missing, Watch path) {}

    static int distance(long a, long b) {
        return Math.max(Math.abs(x(a) - x(b)), Math.max(Math.abs(y(a) - y(b)), Math.abs(z(a) - z(b))));
    }
    static void changed(World world, long pos) {
        var plans = PLANS.get(world);
        if (plans != null) plans.entrySet().removeIf(e -> e.getKey() == pos || e.getValue().watched.contains(pos));
    }
    static boolean attached(Cabinet hub, long origin, long p, UUID id, StoreLinks child) {
        return hub != null && hub.hub() && hub.available() && child.parent() != null
            && child.parent().matches(origin, hub.id()) && hub.links().contains(p, id);
    }
    static Cabinet head(World world, long p, Cabinet node) {
        var parent = node.links().parent();
        if (parent == null || node.node() == null || !node.node().entrance()) return null;
        var hub = Cabinet.at(world, parent.pos());
        return distance(parent.pos(), p) <= NetworkNode.reach()
            && attached(hub, parent.pos(), p, node.id(), node.links()) ? hub : null;
    }

    private static final class Discovery {
        final World world;
        final long origin;
        final Cabinet hub;
        final ArrayList<Step> steps = new ArrayList<>();
        final Set<Long> seen = new HashSet<>(), watched = new HashSet<>(), boundaries = new HashSet<>();
        int missing;

        Discovery(World world, long origin, Cabinet hub) {
            this.world = world;
            this.origin = origin;
            this.hub = hub;
            seen.add(origin);
        }
        Plan build() {
            var links = hub.links();
            // A direct mark takes precedence over an incidental connection.
            for (int i = 0; i < links.size(); i++) {
                var mark = links.get(i);
                visit(mark.pos(), -1, null, mark.id(), null);
            }
            neighbours(origin, -1, false);
            // Drawers are terminal direct marks or immediate neighbours. At this point
            // there are no parent indices to invalidate. Stable ordering before the
            // walk also selects the preferred accessible shell of a shared balance.
            steps.sort(java.util.Comparator.comparingInt(Step::priority).reversed());
            for (int i = 0; i < steps.size(); i++) {
                var step = steps.get(i);
                if (step.through) {
                    var node = Cabinet.at(world, step.pos);
                    neighbours(step.pos, i, node != null && node.node() == NetworkNode.CONNECTOR);
                }
            }
            var paths = new HashMap<Long, Integer>();
            for (int i = 0; i < steps.size(); i++) paths.put(steps.get(i).pos, i);
            return new Plan(hub.id(), links, List.copyOf(steps), Set.copyOf(watched), Map.copyOf(paths),
                Set.copyOf(boundaries), missing, new Watch());
        }

        void neighbours(long pos, int from, boolean bridge) {
            for (var side : Direction.ALL) {
                long next = offset(pos, side);
                if (distance(origin, next) > NetworkNode.reach()) continue;
                visit(next, from, side.opposite(), null, null);
                if (!bridge || seen.contains(next) || Cabinet.at(world, next) != null || Cistern.at(world, next) != null) continue;
                long beyond = offset(next, side);
                if (distance(origin, beyond) <= NetworkNode.reach()) visit(beyond, from, side.opposite(), null, next);
            }
        }
        private static long section(long p) {
            int mask = ChunkUtil.NON_CHUNK_MASK;
            return pack(x(p) & mask, y(p) & mask, z(p) & mask);
        }

        void visit(long p, int from, Direction side, UUID expected, Long gap) {
            if (seen.contains(p)) return;
            watched.add(p);
            var store = Cabinet.at(world, p);
            var tank = store == null ? Cistern.at(world, p) : null;
            boolean direct = expected != null;
            if (store == null && (tank == null || tank.spec() == null)) {
                if (direct) missing++;
                else if (section(p) != section(from < 0 ? origin : steps.get(from).pos)) boundaries.add(section(p));
                return;
            }
            boolean marked = tank != null ? tank.spec().drawer() : store.drawer();
            var node = tank != null ? null : store.node();
            var id = tank != null ? tank.identity() : store.id();
            var links = tank != null ? tank.links() : store.links();
            if (id == null || links == null || store != null && store.hub()) return;
            if (direct) {
                if (!expected.equals(id) || !attached(hub, origin, p, id, links)
                        || distance(origin, p) > (marked ? hub.links().radius() : NetworkNode.reach())) {
                    missing++;
                    return;
                }
                if (node != null && node.entrance()) return;
            } else {
                if (links.isolated() || links.parent() != null || node != null && node != NetworkNode.CONNECTOR) return;
                if (from >= 0 && (marked || tank != null)) return;
                if (node == NetworkNode.CONNECTOR && !hub.links().connected() && from < 0) return;
            }
            if (steps.size() >= NetworkNode.MAX_LINKS) { missing++; return; }
            seen.add(p);
            boolean through = tank == null && !marked && (node == NetworkNode.GROUP || node == NetworkNode.CONNECTOR
                || hub.links().connected() || from >= 0);
            steps.add(new Step(p, from, side, id, tank != null, through, gap, marked ? links.priority() : 0));
        }
    }

    private static Plan plan(World world, long origin, Cabinet hub) {
        var cache = PLANS.computeIfAbsent(world, w -> new HashMap<>());
        var result = cache.get(origin);
        if (result == null || !result.controller.equals(hub.id()) || result.settings != hub.links()) {
            result = new Discovery(world, origin, hub).build();
            cache.put(origin, result);
        }
        return result;
    }

    /** One token per physical plan, invalidated on a committed edit from any of its members. */
    static final class Watch {
        private StockStamp value;
        void invalidate() { value = null; }
    }

    // Dynamic sources can change outside the membership we can observe. A consumer with
    // live subscribers refreshes them on its own clock, without a background inventory walk.
    static final StockStamp DYNAMIC = new StockStamp(new Object(),true);

    static StockStamp stamp(Wall wall) {
        var plan = plan(wall.world,wall.hubPos,wall.hub);
        var watch = plan.watch;
        if (watch.value != null) return watch.value;
        wall.hub.observe(watch);
        for (var step : plan.steps) {
            if (step.liquid || step.gap != null) return watch.value = DYNAMIC;
            var store = Cabinet.at(wall.world,step.pos);
            if (store == null || !step.expected.equals(store.id())) return watch.value = DYNAMIC;
            store.observe(watch);
            if (store.channel() || store.partner() != null) return watch.value = DYNAMIC;
        }
        return watch.value = new StockStamp(new Object(),false);
    }

    private static boolean permitted(Wall wall, Step step) {
        if (!Wall.permitted(wall.world, step.pos, step.side, wall.actor)) return false;
        if (step.gap == null) return true;
        long gap = step.gap;
        return Blocks.type(wall.world, x(gap), y(gap), z(gap)) == com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY
            && Wall.permitted(wall.world, gap, step.side, wall.actor);
    }

    // A previously issued source cannot acquire a different path to the same endpoint.
    // Ordinary stock edits invalidate the hint inside the watch, not the path itself.
    static boolean current(Wall wall, Watch path) {
        if (!wall.live()) return false;
        if (!wall.root.controller()) return path == null;
        var cache = PLANS.get(wall.world);
        var plan = cache == null ? null : cache.get(wall.hubPos);
        return plan != null && plan.watch == path && plan.settings == wall.hub.links();
    }

    /** A stock bus checks one member at a time. Walk only its cached path, still checking every claim. */
    static boolean present(Wall wall, Wall.Member member, Watch path) {
        if (!current(wall, path) || member.store().channel()) return false;
        if (!wall.root.controller() || member.store().partner() != null) return wall.route().members().contains(member);
        var plan = plan(wall.world, wall.hubPos, wall.hub);
        int i = plan.paths.getOrDefault(member.pos(), -1);
        if (i < 0 || Cabinet.at(wall.world, member.pos()) != member.store()) return false;
        int mask = 0;
        while (i >= 0) {
            var step = plan.steps.get(i);
            if (step.liquid || !permitted(wall, step)) return false;
            var store = Cabinet.at(wall.world, step.pos);
            if (store == null || !store.available() || !step.expected.equals(store.id())) return false;
            mask |= wall.shut(store, step.side);
            i = step.parent;
        }
        return mask == member.closed();
    }

    static Result resolve(Wall wall) { return resolve(wall, 0, null); }

    // A group display edit also needs the second physical shell of a shared tray.
    // Normal stock queries continue to return that balance exactly once.
    static Result physical(Wall wall, Set<Long> shells) { return resolve(wall, 0, shells); }

    static boolean available(Wall wall, int mask) {
        return !resolve(wall, mask, null).items().isEmpty();
    }

    private static Result resolve(Wall wall, int mask, Set<Long> shells) {
        var world = wall.world;
        var plan = plan(world, wall.hubPos, wall.hub);
        var masks = new int[plan.steps.size()];
        var stores = new ArrayList<Wall.Member>();
        var tanks = new ArrayList<Reservoir>();
        var seen = new HashSet<UUID>();
        int missing = plan.missing;
        // A connected branch can stop in another section several stores beyond the hub.
        // Report unknown edges once per section without requesting it or polling every cell.
        if (mask == 0) for (long edge : plan.boundaries) {
            if (Blocks.sectionRef(world, x(edge), y(edge), z(edge)) == null) missing++;
        }
        for (int i = 0; i < masks.length; i++) {
            var step = plan.steps.get(i);
            long p = step.pos;
            int previous = step.parent < 0 ? 0 : masks[step.parent];
            masks[i] = 3;
            if (previous == 3 || !permitted(wall, step)) {
                missing++;
                continue;
            }
            if (step.liquid) {
                var tank = Cistern.at(world, p);
                if (tank != null && !tank.busy && tank.intact() && step.expected.equals(tank.identity())) {
                    tanks.add(new Reservoir(p, tank, step.side, previous));
                } else missing++;
                continue;
            }
            var store = Cabinet.at(world, p);
            if (store == null || !store.available() || !step.expected.equals(store.id())) {
                missing++;
                continue;
            }
            masks[i] = previous | wall.shut(store, step.side);
            if (store.node() == null) {
                int first = stores.size();
                int skipped = wall.append(stores, seen, p, store, step.side, previous);
                missing += skipped;
                if (shells != null && skipped == 0 && store.channel()) shells.add(p);
                if (mask != 0) for (int m = first; m < stores.size(); m++) {
                    var member = stores.get(m);
                    if ((member.closed() & mask) == 0) return new Result(List.of(member),List.of(),0,plan.watch);
                }
            }
        }
        if (mask != 0) return new Result(List.of(),List.of(),missing,plan.watch);
        return new Result(List.copyOf(stores), List.copyOf(tanks), missing, plan.watch);
    }

    /** The decorative shells on a resolved route include connectors and explicitly bound entrances.
     * Access to these surfaces never grants a port to the underlying inventory. */
    static Wall.Route surfaces(Wall wall) {
        var resolved = resolve(wall);
        var plan = plan(wall.world, wall.hubPos, wall.hub);
        var out = new ArrayList<>(resolved.items());
        int missing = resolved.missing();
        for (var step : plan.steps) {
            if (step.liquid) continue;
            var tray = Cabinet.at(wall.world, step.pos);
            if (tray != null && tray.node() != null && tray.available() && step.expected.equals(tray.id())
                    && permitted(wall, step)) out.add(new Wall.Member(step.pos, tray, 0));
        }
        var links = wall.hub.links();
        for (int i = 0; i < links.size(); i++) {
            var point = links.get(i);
            var node = Cabinet.at(wall.world, point.pos());
            if (node == null || node.node() == null || !node.node().entrance()) continue;
            if (!node.available() || !point.id().equals(node.id()) || head(wall.world, point.pos(), node) != wall.hub
                    || !Wall.permitted(wall.world, point.pos(), null, wall.actor)) missing++;
            else out.add(new Wall.Member(point.pos(), node, 0));
        }
        return new Wall.Route(List.copyOf(out), missing, wall.hub.revision(), wall.root.revision(), resolved.path);
    }

    /** Even a retained handle to the most favoured armed tank must yield to ordinary
     * capacity. Check the live route, including reopened valves and newly granted access. */
    private static boolean exhausted(Wall wall, Watch path, int closed, Cistern.Body selected, String id) {
        if (!current(wall, path) || wall.closed() != closed) return false;
        for (var source : resolve(wall).tanks()) {
            for (int i = 0; i < source.tank.spec().cells(); i++) {
                var body = source.tank.body(i);
                if (body == null || body == selected || body.amount() >= body.capacity()) continue;
                var other = body.port(source.face, closed | source.closed, () -> true);
                if (other != null && other.insert(id, 1, true) > 0) return false;
            }
        }
        return current(wall, path) && wall.closed() == closed;
    }

    // Like drawers, tanks can only enter through a direct step. A retained handle
    // can check that step without walking all the other tanks on every property read.
    private static boolean present(Wall wall, Watch path, int closed, Reservoir source, Cistern.Body body) {
        if (!current(wall, path) || wall.closed() != closed) return false;
        var plan = plan(wall.world, wall.hubPos, wall.hub);
        var index = plan.paths.get(source.pos);
        if (index == null || plan.watch != path) return false;
        var step = plan.steps.get(index);
        return step.liquid && step.parent == -1 && step.side == source.face && permitted(wall, step)
            && step.expected.equals(source.tank.identity()) && Cistern.at(wall.world, source.pos) == source.tank
            && source.tank.body(body.index()) == body;
    }

    static List<FluidPort> fluids(Wall wall) {
        int closed = wall.closed();
        if (closed == 3 || !wall.live()) return List.of();
        var ports = new ArrayList<FluidPort>();
        var seen = new LinkedHashSet<Cistern.Body>();
        var route = resolve(wall);
        var path = route.path();
        for (var source : route.tanks()) {
            for (int i = 0; i < source.tank.spec().cells(); i++) {
                var body = source.tank.body(i);
                if (body == null || seen.contains(body)) continue;
                var port = body.port(source.face, closed | source.closed, () -> present(wall, path, closed, source, body));
                if (port != null) {
                    seen.add(body);
                    ports.add(FluidStore.limitedInput(port, id -> exhausted(wall, path, closed, body, id)));
                }
            }
        }
        return List.copyOf(ports);
    }
}
