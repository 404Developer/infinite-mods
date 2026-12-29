package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** All changes are quoted against both placements. No force-loading or writes during a region scan. */
final class Linking {
    private Linking() {}
    record Target(long pos, Cabinet store, Cistern tank, long revision) {
        static Target at(World world, long p) {
            var store = Cabinet.at(world, p);
            if (store != null && store.available()) return new Target(p, store, null, store.revision());
            var tank = Cistern.at(world, p);
            if (tank != null && tank.intact() && !tank.busy && tank.spec().drawer() && tank.identity() != null) {
                return new Target(p, null, tank, tank.revision());
            }
            return null;
        }
        boolean current(World world) { return equals(at(world, pos)); }
        boolean drawer() { return tank != null || store.drawer(); }
        boolean hub() { return store != null && store.hub(); }
        boolean eligible() { return !hub() && (store == null || store.node() != NetworkNode.CONNECTOR); }
        StoreLinks links() { return store == null ? tank.links() : store.links(); }
        UUID id() { return store == null ? tank.identity() : store.id(); }
        String title() { return store != null ? store.spec().title() : tank.id().substring(8).replace('_', ' '); }
        void apply(World world, StoreLinks next) {
            var previous = links();
            if (store != null) store.links(next);
            else tank.links(next);
            if (hub() || previous.parent() != next.parent() || previous.isolated() != next.isolated()) Routes.changed(world, pos);
            dirty(world, pos);
        }
    }

    static void dirty(World world, long p) { BlockEntities.markChanged(world, x(p), y(p), z(p)); }
    static boolean allowed(Carry carry, long p) {
        return Wall.permitted(carry.world(), p, null, carry.player().getUuid()) && Workshop.editable(carry, p);
    }

    record Order(Target controller, List<Target> targets, boolean add, StoreLinks result, String error) {
        static Order reject(String reason) { return new Order(null, List.of(), false, null, reason); }
        String commit(Carry carry, ItemStack tool) {
            if (!error.isEmpty()) return error;
            var world = carry.world();
            if (!allowed(carry, controller.pos)) return "Controller access denied.";
            for (var target : targets) if (!allowed(carry, target.pos)) return "A protected store blocked the edit.";
            if (carry.hand().get() != tool || !controller.current(world) || targets.stream().anyMatch(t -> !t.current(world))) {
                return "Selection or stock changed. Try again.";
            }
            var master = controller.store;
            var parent = new StoreLinks.Point(controller.pos, master.id());
            for (var target : targets) target.apply(world, target.links().bind(add ? parent : null));
            controller.apply(world, result);
            NetworkTool.highlight(carry.player(), controller.pos, true);
            for (var t : targets) NetworkTool.highlight(carry.player(), t.pos, false);
            return (add ? "Linked " : "Unlinked ") + targets.size() + " stores and ports.";
        }
    }

    static Order prepare(Carry carry, NetworkTool.Selection mark, Target end, boolean region, boolean add) {
        var world = carry.world();
        var hub = mark == null ? null : mark.resolve(world);
        if (hub == null) return Order.reject("Select a loaded controller in this world first.");
        if (!end.current(world) || !end.eligible()) return Order.reject("Choose a store or an endpoint.");
        if (region && (mark.corner() == null || !end.drawer())) return Order.reject("Mark the first drawer corner.");
        var controller = Target.at(world, mark.pos());
        var next = hub.links();
        long start = region ? mark.corner() : end.pos;
        int x0 = Math.min(x(start), x(end.pos)), x1 = Math.max(x(start), x(end.pos));
        int y0 = Math.min(y(start), y(end.pos)), y1 = Math.max(y(start), y(end.pos));
        int z0 = Math.min(z(start), z(end.pos)), z1 = Math.max(z(start), z(end.pos));
        if (x1-x0 >= 4096 || y1-y0 >= 4096 || z1-z0 >= 4096 || 1L * (x1-x0+1) * (y1-y0+1) * (z1-z0+1) > 4096)
            return Order.reject("Select at most 4,096 blocks.");
        var targets = new ArrayList<Target>();
        for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            if (Blocks.sectionRef(world, x, y, z) == null) return Order.reject("Part of the selection is unloaded.");
            long p = pack(x, y, z);
            var target = Target.at(world, p);
            if (target == null || region && !target.drawer()) continue;
            if (!target.eligible()) return Order.reject("This block cannot be marked.");
            var parent = target.links().parent();
            if (parent != null && !parent.matches(mark.pos(), hub.id())) return Order.reject("Unlink the other controller first.");
            if (add) {
                int radius = target.drawer() ? next.radius() : NetworkNode.ENVELOPE;
                if (Routes.distance(mark.pos(), p) > radius) return Order.reject("Outside the " + radius + "-block range.");
                if (parent != null && next.contains(p, target.id())) continue;
                if (next.size() >= NetworkNode.MAX_LINKS && next.index(p) < 0) return Order.reject("Controller link limit reached.");
                next = next.edit(p, target.id());
            } else {
                if (parent == null && (region || target.links().isolated())) continue;
                if (parent == null && !region && Routes.distance(mark.pos(), p) > NetworkNode.ENVELOPE) {
                    return Order.reject("This store is outside the connected wall.");
                }
                next = next.edit(p, null);
            }
            targets.add(target);
        }
        if (targets.isEmpty()) return Order.reject("No changes in this selection.");
        return new Order(controller, List.copyOf(targets), add, next, "");
    }

    static String range(Carry carry, Target target, boolean add) {
        var old = target.links();
        if (!target.hub() || !allowed(carry, target.pos) || !target.current(carry.world())) return "Cannot edit range.";
        if (add ? old.range() >= NetworkNode.MAX_RANGE : old.range() == 0) return "Range limit reached.";
        var next = old.boost(add ? 1 : -1);
        var part = new ItemStack(NetworkNode.RANGE);
        if (!add) {
            for (int i = 0; i < old.size(); i++) {
                var p = old.get(i).pos();
                if (Routes.distance(target.pos, p) <= next.radius()) continue;
                var t = Target.at(carry.world(), p);
                if (t == null || t.drawer()) return "Unlink distant drawers before reducing range.";
            }
            if (carry.receiver().insert(part, true) != 1) return "Make room for the fitting.";
        } else {
            boolean paid = false;
            for (var bag : List.of(carry.pockets(), carry.bar())) {
                for (short i = 0; i < bag.getCapacity() && !paid; i++) {
                    var held = bag.getItemStack(i);
                    if (Cargo.same(held, part)) paid = bag.removeItemStackFromSlot(i, held, 1, true, true).succeeded();
                }
                if (paid) break;
            }
            if (!paid) return "Carry a Range Fitting.";
        }
        if (!allowed(carry, target.pos) || !target.current(carry.world())) {
            if (add) carry.recover(part);
            return "Controller changed. Nothing spent.";
        }
        target.apply(carry.world(), next);
        if (!add) carry.recover(part);
        return "Drawer radius " + next.radius() + " blocks.";
    }
}
