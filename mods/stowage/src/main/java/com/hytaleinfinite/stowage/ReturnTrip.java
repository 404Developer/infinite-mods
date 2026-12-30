package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** One quote for one exact carried pack. Consume it once, on the world's thread. */
public final class ReturnTrip {
    public enum Mode { STOW, RESTOCK, BOTH }
    public record Line(ItemStack sample, long stowed, long supplied, long left, String reason) {}
    /** A child is only a detached editing view. Every change must replace the original outer stack first. */
    private static final class Parent {
        final Slot owner;
        final long policy = FittingProviders.revision();
        ItemStack expected;
        ItemStack prior;
        final Pack bag;
        Parent(Slot owner, ItemStack expected, Pack bag) {
            this.owner = owner;
            this.expected = expected;
            this.bag = bag;
        }
    }

    public record Slot(ItemContainer container, short index, Parent parent) {
        public Slot(ItemContainer container, short index) { this(container, index, null); }

        Slot root() { return parent == null ? this : parent.owner; }
        ItemStack outerBefore() { return parent == null ? null : parent.prior; }
        boolean follows(Slot owner, ItemStack before) {
            return parent != null && parent.owner.equals(owner) && parent.expected == before;
        }
        boolean operational() {
            return parent == null || StowageSettings.current().nestedFittings()
                && get() != null && !parent.bag.protectedSlot(index) && parent.bag.fitted(Fitting.NEST.id);
        }
        boolean accepts(ItemStack sample) { return parent == null || parent.bag.input(sample); }
        boolean releases(ItemStack sample) { return parent == null || parent.bag.output(sample); }

        /** Share one checked outer edit across siblings. Re-read the outer after its own work. */
        void visit(java.util.function.Consumer<Slot> action) {
            var shell = get();
            if (parent != null || !StowageSettings.current().nestedFittings()
                    || !Pack.hasModule(shell, kind -> kind == Fitting.NEST)) {
                action.accept(this);
                return;
            }
            var bag = Pack.read(shell);
            var rule = bag == null ? null : Fitting.NEST.active(bag.sockets());
            if (rule == null) {
                action.accept(this);
                return;
            }
            if (!rule.childFirst) {
                action.accept(this);
                if (shell != get()) {
                    shell = get();
                    var changed = Pack.read(shell);
                    if (changed == null || !changed.id().equals(bag.id()) || !changed.fitted(Fitting.NEST.id)) return;
                    bag = changed;
                }
            }
            var state = new Parent(this, shell, bag);
            for (short i = 0; i < bag.items().getCapacity(); i++) {
                if (get() != state.expected || state.policy != FittingProviders.revision()) return;
                if (bag.protectedSlot(i) || !Pack.isPack(bag.items().getItemStack(i))) continue;
                action.accept(new Slot(bag.items(), i, state));
            }
            if (rule.childFirst && get() == state.expected && state.policy == FittingProviders.revision()) action.accept(this);
        }

        Slot child(ItemStack expected, short slot) {
            if (parent != null || get() != expected) return null;
            var bag = Pack.read(expected);
            if (bag == null || !bag.fitted(Fitting.NEST.id) || slot < 0 || slot >= bag.items().getCapacity()
                    || !Pack.isPack(bag.items().getItemStack(slot))) return null;
            return new Slot(bag.items(), slot, new Parent(this, expected, bag));
        }

        public ItemStack get() {
            if (parent != null && (parent.owner.get() != parent.expected || parent.policy != FittingProviders.revision())) return null;
            return container != null && index >= 0 && index < container.getCapacity() ? container.getItemStack(index) : null;
        }

        boolean replace(ItemStack expected, ItemStack next) {
            if (next == null || expected == null || get() != expected) return false;
            if (parent == null) return container.replaceItemStackInSlot(index, expected, next).succeeded();
            if (!Pack.isPack(next)) return false;
            parent.bag.items().setItemStackForSlot(index, next, false);
            var changed = parent.bag.write(parent.expected);
            if (changed != null && parent.owner.replace(parent.expected, changed)) {
                parent.prior = parent.expected;
                parent.expected = changed;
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
    private final long policy = FittingProviders.revision();
    private final ItemStack original, ticket;
    private final List<Line> lines = new ArrayList<>();
    private ItemStack result;
    private boolean used;
    private PlayerRef viewer;
    private String problem = "";

    public static boolean bind(World world, long pos, UUID actor, Slot tag) {
        if (actor == null || tag == null || insideBag(tag) || !world.isInThread()) return false;
        var wall = Wall.open(world, pos, null, actor);
        var held = tag.get();
        return wall != null && wall.root.controller() && isTag(held)
            && tag.replace(held, held.withMetadata(Pack.HOME, wall.home()));
    }

    static boolean isTag(ItemStack item) {
        return !ItemStack.isEmpty(item) && Pack.TAG.equals(item.getItemId()) && item.getQuantity() == 1
            && !Containers.holdsItems(item);
    }

    private static boolean insideBag(Slot slot) {
        return slot != null && (slot.parent != null || Containers.isPortableSlot(slot.container, slot.index));
    }

    public static ReturnTrip preview(World world, long pos, UUID actor, Slot pack, Slot tag, Mode mode) {
        // Return Tags are actor operations. A null actor would open the sided machine path instead.
        if (actor == null || mode == null || insideBag(pack) || insideBag(tag)) return null;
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
        var before = variants.stream().mapToLong(bag::total).toArray();
        // A restock can free the last slot in a chest and stowing can free one in the pack.
        // Each pass moves only towards the target, so a second press cannot make further progress.
        boolean moved;
        do {
            moved = false;
            for (var sample : variants) {
                if (!Cargo.automatic(sample)) continue;
                long surplus = bag.total(sample) - Cargo.count(bag.targets(), sample);
                if (surplus > 0 && mode != Mode.RESTOCK && bag.permits(Fitting.DEPOSIT, sample)) moved |= stow(bag, sample, surplus);
                if (surplus < 0 && mode != Mode.STOW && bag.permits(Fitting.RESTOCK, sample)) moved |= supply(bag, sample, Math.toIntExact(-surplus));
            }
        } while (moved && mode == Mode.BOTH);

        int i = 0;
        for (var sample : variants) {
            long after = bag.total(sample);
            long delta = after - before[i++];
            long surplus = after - Cargo.count(bag.targets(), sample);
            String reason = "";
            long left = 0;
            if (!Cargo.automatic(sample)) { left = after; reason = "Equipment or fitting"; }
            else if (surplus > 0 && mode != Mode.RESTOCK) {
                left = surplus;
                boolean match = trial.stream().anyMatch(c -> c.priority(sample) == 0 || c.priority(sample) == 1);
                reason = !bag.permits(Fitting.DEPOSIT, sample) ? "Filtered" : !movable(bag, sample) ? "Protected" : match ? "Store full" : "No matching store";
            } else if (surplus < 0 && mode != Mode.STOW) {
                left = -surplus;
                if (!bag.permits(Fitting.RESTOCK, sample)) reason = "Filtered";
                else reason = trial.stream().anyMatch(c -> c.quantity(sample) > 0) ? "Pack full" : "Short supply";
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

    private boolean stow(Pack bag, ItemStack sample, long surplus) {
        long left = surplus;
        for (short i = (short) (bag.items().getCapacity() - 1); i >= 0 && left > 0; i--) {
            var stack = bag.items().getItemStack(i);
            if (bag.protectedSlot(i) || !Cargo.same(stack, sample)) continue;
            int offered = (int) Math.min(left, bag.units(i));
            int pending = offered;
            for (int rank = 0; rank < 2 && pending > 0; rank++) {
                for (var store : trial) {
                    if (!store.available()) continue;
                    for (int part = 0; part < store.spec().compartments() && pending > 0; part++) {
                        if (store.routePriority(part, sample) == rank) pending -= store.receive(part, sample, pending);
                    }
                }
            }
            if (pending == offered) break;
            bag.debit(i, offered - pending);
            left -= offered - pending;
        }
        return left != surplus;
    }

    private boolean supply(Pack bag, ItemStack sample, int missing) {
        int left = missing;
        for (var store : trial) {
            while (left > 0) {
                var offer = store.take(left, s -> Cargo.same(sample, s), true);
                if (offer == null) break;
                int n = bag.restock(offer);
                if (n == 0) return left != missing;
                store.take(n, s -> Cargo.same(sample, s), false);
                left -= n;
            }
        }
        return left != missing;
    }

    public List<Line> lines() { return List.copyOf(lines); }
    public long stowed() { return lines.stream().mapToLong(Line::stowed).sum(); }
    public long supplied() { return lines.stream().mapToLong(Line::supplied).sum(); }
    public int unavailable() { return route.unavailable(); }
    public String problem() { return problem; }

    public boolean current() { return !used && stillCurrent(); }

    private boolean stillCurrent() {
        if (!wall.world.isInThread() || policy != FittingProviders.revision()) return false;
        if (viewer != null) {
            var here = Carry.of(wall.world, viewer);
            long p = wall.pos;
            if (here == null || here.at().distanceSquared(BlockPos.x(p)+.5, BlockPos.y(p)+.5, BlockPos.z(p)+.5) > 36
                    || !Objects.equals(pack, here.pack()) || tag != null && !tag.equals(here.hand())) return false;
        }
        if (!wall.live() || pack == null || pack.get() != original || tag != null && tag.get() != ticket
                || !route.equals(wall.route())) return false;
        for (int i = 0; i < revisions.length; i++) {
            if (route.members().get(i).store().revision() != revisions[i]) return false;
        }
        return policy == FittingProviders.revision();
    }

    /** Detached API inventories rely on their caller for ownership. The player page uses local(). */
    public boolean confirm() {
        if (used || !wall.world.isInThread()) return false;
        // Consume the request before consulting policies or inventories that can call back into it.
        used = true;
        if (result == null || !stillCurrent()) return false;
        return wall.apply(route.members(), trial, () -> policy == FittingProviders.revision() && pack.replace(original, result));
    }
}
