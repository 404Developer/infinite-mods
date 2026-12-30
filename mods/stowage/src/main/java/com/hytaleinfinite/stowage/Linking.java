package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** All changes are quoted against both placements. No force-loading or writes during a region scan. */
final class Linking {
    private Linking() {}
    record Target(long pos, Cabinet store, Cistern tank, long revision) {
        static Target at(World world, long p) {
            if (StorageTransfer.moving(world, p)) return null;
            var store = Cabinet.at(world, p);
            if (store != null && store.available()) return new Target(p, store, null, store.revision());
            var tank = Cistern.at(world, p);
            if (tank != null && tank.intact() && !tank.busy && tank.identity() != null) {
                return new Target(p, null, tank, tank.revision());
            }
            return null;
        }
        boolean current(World world) { return equals(at(world, pos)); }
        boolean drawer() { return tank != null ? tank.spec().drawer() : store.drawer(); }
        boolean hub() { return store != null && store.hub(); }
        boolean eligible() { return !hub() && (store == null || store.node() != NetworkNode.CONNECTOR); }
        StoreLinks links() { return store == null ? tank.links() : store.links(); }
        UUID id() { return store == null ? tank.identity() : store.id(); }
        String title() { return store != null ? store.spec().title() : tank.id().substring(8).replace('_', ' '); }
        void apply(World world, StoreLinks next) {
            var previous = links();
            if (store != null) store.links(next);
            else tank.links(next);
            if (hub() || previous.parent() != next.parent() || previous.isolated() != next.isolated()
                    || previous.priority() != next.priority()) Routes.changed(world, pos);
            dirty(world, pos);
        }
    }

    static void dirty(World world, long p) { BlockEntities.markChanged(world, x(p), y(p), z(p)); }
    static boolean allowed(Carry carry, long p) {
        return Wall.permitted(carry.world(), p, null, carry.player().getUuid()) && Workshop.editable(carry, p);
    }

    /** A missing component during a load or a move is not evidence that the block was broken. */
    private static boolean gone(World world, long pos, UUID id) {
        if (StorageTransfer.moving(world, pos)) return false;
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        if (block == null || block.isUnknown()) return false;
        var store = Cabinet.at(world, pos);
        if (store != null) return store.id() != null && !id.equals(store.id());
        var tank = Cistern.at(world, pos);
        if (tank != null) return tank.identity() != null && !id.equals(tank.identity());
        return Blocks.template(block, Cabinet.type) == null && Blocks.template(block, Cistern.type) == null;
    }

    static boolean orphan(World world, Target child) {
        var old = child.links().parent();
        if (old == null) return false;
        if (gone(world, old.pos(), old.id())) return true;
        var hub = Target.at(world, old.pos());
        return hub != null && hub.hub() && old.id().equals(hub.id())
            && !StorageTransfer.moving(world, old.pos()) && !hub.links().contains(child.pos(), child.id());
    }

    static StoreLinks prune(World world, Target controller) {
        var links = controller.links();
        var next = links;
        for (int i = 0; i < links.size(); i++) {
            var p = links.get(i);
            var child = Target.at(world, p.pos());
            var parent = child == null ? null : child.links().parent();
            if (gone(world, p.pos(), p.id()) || child != null && p.id().equals(child.id())
                    && (parent == null || !parent.matches(controller.pos(), controller.id()))) {
                next = next.edit(p.pos(), null);
            }
        }
        return next;
    }

    /** Wait for the block transaction to finish. A tier or appearance change can retain the identity. */
    static void removed(World world, long pos, UUID id, StoreLinks old) {
        if (id == null || old == null || old.parent() == null && old.size() == 0) return;
        world.execute(() -> {
            if (!gone(world, pos, id)) return;
            var p = old.parent();
            if (p != null) {
                var hub = Target.at(world, p.pos());
                if (hub != null && hub.hub() && p.id().equals(hub.id()) && hub.links().contains(pos, id))
                    hub.apply(world, hub.links().edit(pos, null));
            }
            for (int i = 0; i < old.size(); i++) {
                var point = old.get(i);
                var child = Target.at(world, point.pos());
                if (child == null || !point.id().equals(child.id())) continue;
                var parent = child.links().parent();
                if (parent != null && parent.matches(pos, id)) child.apply(world, child.links().bind(null));
            }
        });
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
            // Claim callbacks can load or restore a different hub after the quote.
            for (var target : targets) {
                var prior = target.links().parent();
                if (prior != null && !prior.matches(controller.pos, master.id()) && !orphan(world, target))
                    return "The old controller is active or unloaded. Unlink it first.";
            }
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
        if (controller == null || controller.store != hub) return Order.reject("Controller unavailable.");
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
            if (StorageTransfer.moving(world, p)) return Order.reject("A selected block is moving. Try again.");
            var target = Target.at(world, p);
            if (target == null || region && !target.drawer()) continue;
            if (!target.eligible()) return Order.reject("This block cannot be marked.");
            var parent = target.links().parent();
            boolean here = parent != null && parent.matches(mark.pos(), hub.id());
            if (parent != null && !here && (!add || !orphan(world, target)))
                return Order.reject("Unlink the other controller first.");
            if (add) {
                int radius = target.drawer() ? next.radius() : NetworkNode.reach();
                if (Routes.distance(mark.pos(), p) > radius) return Order.reject("Outside the " + radius + "-block range.");
                if (here && next.contains(p, target.id())) continue;
                if (next.size() >= NetworkNode.MAX_LINKS && next.index(p) < 0) return Order.reject("Controller link limit reached.");
                next = next.edit(p, target.id());
            } else {
                if (parent == null && (region || target.links().isolated())) continue;
                if (parent == null && !region && Routes.distance(mark.pos(), p) > NetworkNode.reach()) {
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
        if (add ? old.range() > 0 || old.radius() == StowageSettings.current().drawerRadius(true)
                : old.range() == 0) return "Range limit reached.";
        var next = old.boost(add ? 1 : -1);
        var part = new ItemStack(NetworkNode.RANGE);
        if (!add) {
            for (int i = 0; next.radius() < old.radius() && i < old.size(); i++) {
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
