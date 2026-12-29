package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.hytaleinfinite.api.world.BlockEntities;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A one-use quote. Each physical tray keeps its identity throughout the edit. */
final class FinishOrder {
    private record Target(long pos, Cabinet store, Cistern tank, long revision, BlockType block,
                          RotationTuple rotation, String before) {
        static Target capture(World world, long p, Cabinet store, Cistern tank) {
            return new Target(p, store, tank, store != null ? store.revision() : tank.revision(),
                Blocks.type(world, x(p), y(p), z(p)), Blocks.rotation(world, x(p), y(p), z(p)),
                store != null ? store.finish() : tank.finish());
        }

        boolean barrel() { return store != null && store.spec().family() == StoreKind.Family.BARREL; }
        boolean samePlacement(World world) {
            return (store != null ? Cabinet.at(world, pos) == store && revision == store.revision()
                : Cistern.at(world, pos) == tank && revision == tank.revision())
                && rotation.equals(Blocks.rotation(world, x(pos), y(pos), z(pos)));
        }

        boolean ready(World world, String finish) {
            return samePlacement(world) && (store != null ? store.available() : tank.intact() && !tank.busy)
                && block != null && block == Blocks.type(world, x(pos), y(pos), z(pos))
                && before.equals(Blocks.finish(world, x(pos), y(pos), z(pos)))
                && block.getBlockForState(Blocks.finished(Blocks.state(world, x(pos), y(pos), z(pos)), finish)) != null;
        }

        boolean set(World world, String code) {
            return samePlacement(world) && Blocks.setFinish(world, x(pos), y(pos), z(pos), code)
                && samePlacement(world) && code.equals(Blocks.finish(world, x(pos), y(pos), z(pos)));
        }
        void busy(boolean value) {
            if (store != null) store.busy = value;
            else tank.busy = value;
        }
        void commit(World world, Finish design) {
            if (store != null) {
                store.finish(design);
                BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            } else tank.finish(design);
        }
    }

    private record Debit(Slot slot, ItemStack original, int count) {
        boolean pay() {
            return slot.get() == original && slot.container().removeItemStackFromSlot(slot.index(), original, count, true, true).succeeded();
        }
    }

    final Map<String, Integer> bill = new LinkedHashMap<>();
    final Finish design;
    final int stores, surfaces;
    final String problem;
    private final Wall wall;
    private final World world;
    private final UUID actor;
    private final long anchor;
    private final List<Target> targets;
    final int skipped;
    private final boolean linked;
    private final Wall.Route route;
    private final long revision;
    private final List<Target> changes = new ArrayList<>();
    private final Slot hand;
    private final ItemStack brush;
    private boolean spent;

    FinishOrder(Wall wall, Carry carry, boolean linked, long pos) {
        this.wall = wall;
        this.world = carry.world();
        this.actor = carry.player().getUuid();
        this.anchor = pos;
        this.linked = linked;
        hand = carry.hand();
        brush = hand.get();
        design = Finish.read(brush);
        revision = wall == null ? 0 : wall.root.revision();
        route = resolve();
        targets = captures(route);
        stores = targets.size();
        int n = 0, excluded = 0;
        String error = "";
        if (design == null) error = "Save a design at the Finishing Bench first.";
        else if (route.unavailable() != 0) error = "Some stores are unavailable. Check access and loaded neighbours.";
        else if (stores == 0) error = "No linked stores in reach.";
        else {
            for (var target : targets) {
                if (design.regional() && !target.barrel()) {
                    excluded++;
                    continue;
                }
                var old = Finish.parse(target.before);
                if (old == null || !Wall.permitted(world, target.pos, null, actor)) {
                    error = "Store unavailable. Check access.";
                    continue;
                }
                int cost = design.cost(old, bill);
                if (cost == 0) continue;
                changes.add(target);
                n += cost;
                if (!target.ready(world, design.code())) error = "Finish unavailable. Refresh the preview.";
            }
            if (excluded == stores) error = "Seven-piece inlays need a tiered barrel.";
        }
        skipped = excluded;
        surfaces = n;
        problem = error;
    }

    private Wall.Route resolve() {
        if (wall == null) return new Wall.Route(List.of(), 0);
        if (linked || !wall.root.controller() && !wall.root.channel()) return wall.route();
        return wall.live() ? new Wall.Route(List.of(new Wall.Member(anchor, wall.root, 0)), 0)
            : new Wall.Route(List.of(), 1);
    }

    private List<Target> captures(Wall.Route resolved) {
        var result = new ArrayList<Target>();
        for (var member : resolved.members()) {
            var shell = member.store().shared ? Cabinet.at(world, member.pos()) : member.store();
            if (shell != null) result.add(Target.capture(world, member.pos(), shell, null));
        }
        if (wall == null) addTank(result, anchor);
        else if (linked && wall.root.hub()) {
            for (var entry : Routes.resolve(wall).tanks()) addTank(result, entry.pos());
        }
        return List.copyOf(result);
    }

    private void addTank(List<Target> result, long p) {
        var tank = Cistern.at(world, p);
        if (tank != null && tank.spec() != null && tank.spec().drawer()) result.add(Target.capture(world, p, null, tank));
    }

    int changed() { return changes.size(); }

    private boolean current(Carry carry) {
        if (carry == null || carry.world() != world || !carry.player().getUuid().equals(actor)
                || carry.at().distanceSquared(x(anchor)+.5, y(anchor)+.5, z(anchor)+.5) > 36
                || !hand.equals(carry.hand()) || hand.get() != brush || !route.equals(resolve())
                || wall != null && (wall.root.revision() != revision || Cabinet.at(world, anchor) != wall.root)
                || !targets.equals(captures(route))) return false;
        for (var target : changes) if (!target.ready(world, design.code())) return false;
        return true;
    }

    private boolean allowed(Carry carry) {
        for (var target : changes) {
            long p = target.pos;
            if (!Wall.permitted(world, p, null, actor) || !Workshop.editable(carry, p)) return false;
            if (!MachinePermissions.registered()) continue;
            for (var side : Direction.ALL) {
                var contact = new MachinePermissions.Contact(world, actor, x(p), y(p), z(p), side,
                    MachinePermissions.Kind.USE, Finish.BRUSH, target.block, brush, design.code());
                if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
            }
        }
        return true;
    }

    /** Native, unmodified materials only. Never spend equipment, nested items or named supplies. */
    static int stock(Carry carry, String id) {
        return collect(carry, id, Integer.MAX_VALUE, null);
    }

    private static int collect(Carry carry, String id, int required, List<Debit> into) {
        int left = required;
        var plain = new ItemStack(id, 1);
        for (var bag : List.of(carry.pockets(), carry.bar())) {
            for (short i = 0; i < bag.getCapacity() && left > 0; i++) {
                var stack = bag.getItemStack(i);
                if (!Cargo.same(plain, stack)) continue;
                int n = Math.min(left, stack.getQuantity());
                if (into != null) into.add(new Debit(new Slot(bag, i), stack, n));
                left -= n;
            }
        }
        return required - left;
    }

    String apply(Carry carry) {
        if (spent) return "Refresh the preview first.";
        spent = true;
        if (!problem.isEmpty()) return problem;
        if (changes.isEmpty()) return "Already matches. Nothing spent.";
        if (!current(carry)) return "Stores or brush changed. Refresh first.";
        if (!allowed(carry)) return "Access denied. Nothing spent.";
        var debits = new ArrayList<Debit>();
        for (var line : bill.entrySet()) {
            if (collect(carry, line.getKey(), line.getValue(), debits) < line.getValue()) {
                return "Missing materials. Nothing spent.";
            }
        }
        if (!current(carry)) return "Stores changed during checks. Refresh first.";
        int paid = 0, attempted = 0;
        boolean committed = false;
        try {
            for (var debit : debits) {
                if (!debit.pay()) return "Materials moved. Payment returned.";
                paid++;
            }
            // Inventory hooks can replace a block, change the active hand or revoke permission.
            var now = Carry.of(world, carry.player());
            if (!current(now) || !allowed(now) || !current(Carry.of(world, carry.player()))) {
                return "Access or inventory changed. Payment returned.";
            }
            for (var target : changes) target.busy(true);
            for (var target : changes) {
                attempted++;
                if (!target.set(world, design.code())) return "Could not finish the group. Payment returned.";
            }
            for (var target : changes) target.commit(world, design);
            committed = true;
            return "Finished " + changes.size() + (changes.size() == 1 ? " store." : " stores.");
        } finally {
            if (!committed) {
                for (int i = attempted - 1; i >= 0; i--) {
                    var t = changes.get(i);
                    t.set(world, t.before);
                }
            }
            if (attempted != 0) for (var target : changes) target.busy(false);
            if (!committed) for (int i = 0; i < paid; i++) {
                var debit = debits.get(i);
                carry.recover(debit.original.withQuantity(debit.count));
            }
        }
    }
}
