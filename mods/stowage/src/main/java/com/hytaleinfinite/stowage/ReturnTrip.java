package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** One quote for one exact carried pack. Consume it once, on the world's thread. */
public final class ReturnTrip {
    public enum Mode { STOW, RESTOCK, BOTH }
    public record Line(ItemStack sample, int stowed, int supplied, int left, String reason) {}
    /** A child is only a detached editing view. Every change must replace the original outer stack first. */
    private static final class Parent {
        final Slot owner;
        ItemStack expected;
        final Pack bag;
        Parent(Slot owner, ItemStack expected, Pack bag) {
            this.owner = owner;
            this.expected = expected;
            this.bag = bag;
        }
    }

    public record Slot(ItemContainer container, short index, Parent parent) {
        public Slot(ItemContainer container, short index) { this(container, index, null); }

        Slot child(ItemStack expected, short slot) {
            if (parent != null || get() != expected) return null;
            var bag = Pack.read(expected);
            if (bag == null || !bag.fitted(Fitting.NEST.id) || slot < 0 || slot >= bag.items().getCapacity()
                    || !Pack.isPack(bag.items().getItemStack(slot))) return null;
            return new Slot(bag.items(), slot, new Parent(this, expected, bag));
        }

        public ItemStack get() {
            if (parent != null && parent.owner.get() != parent.expected) return null;
            return container != null && index >= 0 && index < container.getCapacity() ? container.getItemStack(index) : null;
        }

        boolean replace(ItemStack expected, ItemStack next) {
            if (next == null || expected == null || get() != expected) return false;
            if (parent == null) return container.replaceItemStackInSlot(index, expected, next).succeeded();
            if (!Pack.isPack(next)) return false;
            parent.bag.items().setItemStackForSlot(index, next, false);
            var changed = parent.bag.write(parent.expected);
            if (changed != null && parent.owner.replace(parent.expected, changed)) {
                parent.expected = parent.owner.get();
                return true;
            }
            parent.bag.items().setItemStackForSlot(index, expected, false);
            return false;
        }
    }

    private final Wall wall;
    private final Wall.Route route;
    private final List<Cabinet> trial;
    private final long[] revisions;
    private final Slot pack, tag;
    private final ItemStack original, ticket;
    private final List<Line> lines = new ArrayList<>();
    private ItemStack result;
    private boolean used;
    private com.hypixel.hytale.server.core.universe.PlayerRef viewer;
    private String problem = "";

    public static boolean bind(World world, long pos, UUID actor, Slot tag) {
        var wall = Wall.open(world, pos, null, actor);
        var held = tag.get();
        return wall != null && wall.root.controller() && isTag(held)
            && tag.replace(held, held.withMetadata(Pack.HOME, wall.home()));
    }

    static boolean isTag(ItemStack item) {
        return !ItemStack.isEmpty(item) && Pack.TAG.equals(item.getItemId()) && item.getQuantity() == 1;
    }

    public static ReturnTrip preview(World world, long pos, UUID actor, Slot pack, Slot tag, Mode mode) {
        var wall = Wall.open(world, pos, null, actor);
        return wall == null ? null : new ReturnTrip(wall, pack, tag, mode);
    }

    /** Interactive quotes also bind reach, active tag and the selected pack to this player. */
    static ReturnTrip local(Carry carry, long pos, Slot pack, Slot tag, Mode mode) {
        var trip = preview(carry.world(), pos, carry.player().getUuid(), pack, tag, mode);
        if (trip != null) trip.viewer = carry.player();
        return trip;
    }

    private ReturnTrip(Wall wall, Slot pack, Slot tag, Mode mode) {
        this.wall = wall;
        this.pack = pack;
        this.tag = wall.root.controller() ? tag : null;
        original = pack == null ? null : pack.get();
        ticket = this.tag == null ? null : this.tag.get();
        route = wall.route();
        revisions = route.members().stream().mapToLong(m -> m.store().revision()).toArray();
        trial = route.copies();
        var bag = Pack.read(original);
        if (wall.root.controller() && (!isTag(ticket) || !wall.home().equals(ticket.getFromMetadataOrNull(Pack.HOME)))) {
            problem = "Hold a Return Tag and bind it to this controller.";
        } else if (bag == null) problem = "Carry a readable Stowage pack.";
        else if (mode != Mode.RESTOCK && !bag.fitted(Pack.DEPOSIT)) problem = "Fit Deposit to this pack.";
        else if (mode != Mode.STOW && !bag.fitted(Pack.RESTOCK)) problem = "Fit Restock to this pack.";
        else if (route.members().isEmpty()) problem = "No accessible stores. Check placement and claims.";
        else plan(bag, mode);
    }

    private void plan(Pack bag, Mode mode) {
        var variants = new LinkedHashSet<ItemStack>();
        for (var stack : Containers.stacks(bag.items())) variants.add(stack.withQuantity(1));
        for (var stack : Containers.stacks(bag.targets())) variants.add(stack.withQuantity(1));
        var before = variants.stream().mapToInt(v -> Cargo.count(bag.items(), v)).toArray();
        // A restock can free the last slot in a chest and stowing can free one in the pack.
        // Each pass moves only towards the target, so a second press cannot make further progress.
        boolean moved;
        do {
            moved = false;
            for (var sample : variants) {
                if (!Cargo.automatic(sample)) continue;
                int surplus = Cargo.count(bag.items(), sample) - Cargo.count(bag.targets(), sample);
                if (surplus > 0 && mode != Mode.RESTOCK && bag.permits(Fitting.DEPOSIT, sample)) moved |= stow(bag, sample, surplus);
                if (surplus < 0 && mode != Mode.STOW && bag.permits(Fitting.RESTOCK, sample)) moved |= supply(bag, sample, -surplus);
            }
        } while (moved && mode == Mode.BOTH);

        int i = 0;
        for (var sample : variants) {
            int after = Cargo.count(bag.items(), sample);
            int delta = after - before[i++];
            int surplus = after - Cargo.count(bag.targets(), sample);
            String reason = "";
            int left = 0;
            if (!Cargo.automatic(sample)) { left = after; reason = "Equipment or fitting"; }
            else if (surplus > 0 && mode != Mode.RESTOCK) {
                left = surplus;
                boolean match = trial.stream().anyMatch(c -> c.priority(sample) == 0 || c.priority(sample) == 1);
                reason = !bag.permits(Fitting.DEPOSIT, sample) ? "Filtered" : !movable(bag, sample) ? "Protected" : match ? "Store full" : "No matching store";
            } else if (surplus < 0 && mode != Mode.STOW) {
                left = -surplus;
                reason = !bag.permits(Fitting.RESTOCK, sample) ? "Filtered" : trial.stream().anyMatch(c -> c.quantity(sample) > 0) ? "Pack full" : "Short supply";
            }
            if (delta != 0 || left != 0) lines.add(new Line(sample, Math.max(-delta, 0), Math.max(delta, 0), left, reason));
        }
        if (stowed() + supplied() > 0) {
            result = bag.write(original);
            if (result == null) problem = "This load cannot be saved safely. No items moved.";
        }
    }

    private static boolean movable(Pack bag, ItemStack sample) {
        for (short i = 0; i < bag.items().getCapacity(); i++) {
            if (!bag.protectedSlot(i) && Cargo.same(bag.items().getItemStack(i), sample)) return true;
        }
        return false;
    }

    private boolean stow(Pack bag, ItemStack sample, int surplus) {
        int left = surplus;
        for (short i = (short) (bag.items().getCapacity() - 1); i >= 0 && left > 0; i--) {
            var stack = bag.items().getItemStack(i);
            if (bag.protectedSlot(i) || !Cargo.same(stack, sample)) continue;
            int n = Wall.distribute(trial, stack.withQuantity(Math.min(left, stack.getQuantity())), true, false);
            if (n == 0) break;
            Cargo.remove(bag.items(), i, n);
            left -= n;
        }
        return left != surplus;
    }

    private boolean supply(Pack bag, ItemStack sample, int missing) {
        int left = missing;
        for (var store : trial) {
            while (left > 0) {
                var offer = store.take(left, s -> Cargo.same(sample, s), true);
                if (offer == null) break;
                int n = bag.insert(offer);
                if (n == 0) return left != missing;
                store.take(n, s -> Cargo.same(sample, s), false);
                left -= n;
            }
        }
        return left != missing;
    }

    public List<Line> lines() { return List.copyOf(lines); }
    public int stowed() { return lines.stream().mapToInt(Line::stowed).sum(); }
    public int supplied() { return lines.stream().mapToInt(Line::supplied).sum(); }
    public int unavailable() { return route.unavailable(); }
    public String problem() { return problem; }

    public boolean current() {
        if (viewer != null) {
            var here = Carry.of(wall.world, viewer);
            long p = wall.pos;
            if (here == null || here.at().distanceSquared(com.hytaleinfinite.api.world.BlockPos.x(p)+.5,
                    com.hytaleinfinite.api.world.BlockPos.y(p)+.5, com.hytaleinfinite.api.world.BlockPos.z(p)+.5) > 36
                    || !java.util.Objects.equals(pack, here.pack()) || tag != null && !tag.equals(here.hand())) return false;
        }
        if (used || !wall.live() || pack == null || pack.get() != original || tag != null && tag.get() != ticket
                || !route.equals(wall.route())) return false;
        for (int i = 0; i < revisions.length; i++) {
            if (route.members().get(i).store().revision() != revisions[i]) return false;
        }
        return true;
    }

    /** Detached API inventories rely on their caller for ownership. The player page uses local(). */
    public boolean confirm() {
        boolean ready = result != null && current();
        used = true;
        if (!ready) return false;
        return wall.apply(route.members(), trial, () -> pack.replace(original, result));
    }
}
