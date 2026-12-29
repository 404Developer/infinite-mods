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

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A one-use quote. Each physical tray keeps its identity throughout the edit. */
final class FinishOrder {
    private record Target(Wall.Member member, long revision, BlockType block, RotationTuple rotation, String before) {
        static Target capture(World world, Wall.Member member) {
            long p = member.pos();
            return new Target(member, member.store().revision(), Blocks.type(world, x(p), y(p), z(p)),
                Blocks.rotation(world, x(p), y(p), z(p)), member.store().finish());
        }

        boolean samePlacement(World world) {
            long p = member.pos();
            return Cabinet.at(world, p) == member.store() && revision == member.store().revision()
                && rotation.equals(Blocks.rotation(world, x(p), y(p), z(p)));
        }

        boolean ready(World world, String finish) {
            long p = member.pos();
            return samePlacement(world) && member.store().available() && block != null
                && block == Blocks.type(world, x(p), y(p), z(p))
                && before.equals(Blocks.finish(world, x(p), y(p), z(p)))
                && block.getBlockForState(Blocks.finished(Blocks.state(world, x(p), y(p), z(p)), finish)) != null;
        }

        boolean set(World world, String code) {
            long p = member.pos();
            return samePlacement(world) && Blocks.setFinish(world, x(p), y(p), z(p), code)
                && samePlacement(world) && code.equals(Blocks.finish(world, x(p), y(p), z(p)));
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
    private final boolean linked;
    private final Wall.Route route;
    private final long revision;
    private final long[] revisions;
    private final List<Target> changes = new ArrayList<>();
    private final Slot hand;
    private final ItemStack brush;
    private boolean spent;

    FinishOrder(Wall wall, Carry carry, boolean linked) {
        this.wall = wall;
        this.linked = linked;
        hand = carry.hand();
        brush = hand.get();
        design = Finish.read(brush);
        revision = wall.root.revision();
        route = resolve();
        stores = route.members().size();
        revisions = route.members().stream().mapToLong(member -> member.store().revision()).toArray();
        int n = 0;
        String error = "";
        if (design == null) error = "Save a design at the Finishing Bench first.";
        else if (route.unavailable() != 0) error = "Some stores are unavailable. Check access and loaded neighbours.";
        else if (stores == 0) error = "No linked stores in reach.";
        else {
            for (var member : route.members()) {
                var target = Target.capture(wall.world, member);
                int cost = design.cost(Finish.parse(target.before), bill);
                if (cost == 0) continue;
                changes.add(target);
                n += cost;
                if (!target.ready(wall.world, design.code())) error = "Finish unavailable. Refresh the preview.";
            }
        }
        surfaces = n;
        problem = error;
    }

    private Wall.Route resolve() {
        if (linked || !wall.root.controller()) return wall.route();
        return wall.live() ? new Wall.Route(List.of(new Wall.Member(wall.pos, wall.root, 0)), 0)
            : new Wall.Route(List.of(), 1);
    }

    int changed() { return changes.size(); }

    private boolean current(Carry carry) {
        if (carry == null || carry.world() != wall.world || !carry.player().getUuid().equals(wall.actor)
                || carry.at().distanceSquared(x(wall.pos)+.5, y(wall.pos)+.5, z(wall.pos)+.5) > 36
                || !hand.equals(carry.hand()) || hand.get() != brush || !route.equals(resolve())
                || wall.root.revision() != revision || Cabinet.at(wall.world, wall.pos) != wall.root) return false;
        for (int i = 0; i < stores; i++) {
            if (revisions[i] != route.members().get(i).store().revision()) return false;
        }
        for (var target : changes) if (!target.ready(wall.world, design.code())) return false;
        return true;
    }

    private boolean allowed(Carry carry) {
        for (var target : changes) {
            long p = target.member.pos();
            if (!Wall.permitted(wall.world, p, null, wall.actor) || !Workshop.editable(carry, p)) return false;
            if (!MachinePermissions.registered()) continue;
            for (var side : Direction.ALL) {
                var contact = new MachinePermissions.Contact(wall.world, wall.actor, x(p), y(p), z(p), side,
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
            var now = Carry.of(wall.world, carry.player());
            if (!current(now) || !allowed(now) || !current(Carry.of(wall.world, carry.player()))) {
                return "Access or inventory changed. Payment returned.";
            }
            for (var target : changes) target.member.store().busy = true;
            for (var target : changes) {
                attempted++;
                if (!target.set(wall.world, design.code())) return "Could not finish the group. Payment returned.";
            }
            for (var target : changes) {
                target.member.store().finish(design);
                target.member.changed(wall.world);
            }
            committed = true;
            return "Finished " + changes.size() + (changes.size() == 1 ? " store." : " stores.");
        } finally {
            if (!committed) {
                for (int i = attempted - 1; i >= 0; i--) {
                    var t = changes.get(i);
                    t.set(wall.world, t.before);
                }
            }
            if (attempted != 0) for (var target : changes) target.member.store().busy = false;
            if (!committed) for (int i = 0; i < paid; i++) {
                var debit = debits.get(i);
                carry.recover(debit.original.withQuantity(debit.count));
            }
        }
    }
}
