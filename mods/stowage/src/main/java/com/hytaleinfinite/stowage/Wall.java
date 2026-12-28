package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A local route never follows another controller. Resolve loaded neighbours on demand only. */
final class Wall implements ItemPort {
    record Member(long pos, Cabinet store) {
        void changed(World world) { BlockEntities.markChanged(world, x(pos), y(pos), z(pos)); }
    }
    record Route(List<Member> members, int unavailable) {
        List<Cabinet> copies() { return members.stream().map(m -> m.store.clone()).toList(); }
    }
    private record Group(Set<UUID> ids) {}

    final World world;
    final long pos;
    final Cabinet root;
    private final Direction face;
    private final UUID actor;

    private Wall(World world, long pos, Cabinet root, Direction face, UUID actor) {
        this.world = world;
        this.pos = pos;
        this.root = root;
        this.face = face;
        this.actor = actor;
    }

    static Wall open(World world, long pos, Direction face, UUID actor) {
        if (!world.isInThread()) return null;
        var root = Cabinet.at(world, pos);
        if (root == null) return null;
        var port = new Wall(world, pos, root, face, actor);
        return port.live() ? port : null;
    }

    boolean live() {
        return world.isInThread() && root.available() && Cabinet.at(world, pos) == root
            && permitted(world, pos, face, actor);
    }

    static boolean permitted(World world, long pos, Direction face, UUID actor) {
        if (!MachinePermissions.registered()) return true;
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        if (block == null) return false;
        // A whole-block lookup has no privileged face.
        for (var side : Direction.ALL) {
            if (face != null && side != face) continue;
            var contact = new MachinePermissions.Contact(world, actor, x(pos), y(pos), z(pos), side.opposite(),
                MachinePermissions.Kind.USE, block.getId(), block, ItemStack.EMPTY, "");
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
        }
        return true;
    }

    Route route() {
        if (!live()) return new Route(List.of(), 1);
        if (!root.controller()) return new Route(List.of(new Member(pos, root)), 0);
        var stores = new ArrayList<Member>();
        var seen = new HashSet<UUID>();
        int missing = 0;
        for (var side : Direction.ALL) {
            long next = BlockPos.offset(pos, side);
            if (Blocks.sectionRef(world, x(next), y(next), z(next)) == null) {
                missing++;
                continue;
            }
            var store = Cabinet.at(world, next);
            if (store == null || store.controller()) continue;
            if (!store.available() || !permitted(world, next, side.opposite(), actor)) {
                missing++;
                continue;
            }
            if (seen.add(store.id())) stores.add(new Member(next, store));
        }
        return new Route(List.copyOf(stores), missing);
    }

    @Override public long storageBase(long adjacent) {
        if (!root.controller()) return pos;
        var members = route().members;
        return members.size() == 1 ? members.getFirst().pos : pos;
    }

    @Override public Object storageKey(long adjacent) {
        var ids = new HashSet<UUID>();
        for (var member : route().members) ids.add(member.store.id());
        if (ids.isEmpty()) ids.add(root.id());
        return new Group(Set.copyOf(ids));
    }

    @Override public List<ItemPort> stockSources() {
        if (!root.controller()) return List.of(this);
        return route().members.stream().<ItemPort>map(member -> new Source(this, member)).toList();
    }

    /** Keep the controller in the access path, even when a ledger selects just one drawer. */
    private record Source(Wall wall, Member member) implements ItemPort {
        @Override public long storageBase(long adjacent) { return member.pos; }
        @Override public Object storageKey(long adjacent) { return new Group(Set.of(member.store.id())); }
        @Override public boolean canInsert() { return false; }
        @Override public int insert(ItemStack stack, boolean simulate) { return 0; }
        @Override public boolean canExtract() { return wall.route().members.contains(member); }
        @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
            return canExtract() ? wall.take(member, max, filter, simulate) : null;
        }
    }

    @Override public int previewInsertFrom(ItemPort source, ItemStack offer) {
        var key = source.storageKey(Long.MIN_VALUE);
        if (key instanceof Group other) {
            for (var m : route().members) if (other.ids.contains(m.store.id())) return 0;
        }
        return insert(offer, true);
    }

    @Override public boolean canInsert() { return !route().members.isEmpty(); }
    @Override public boolean canExtract() { return canInsert(); }

    @Override public boolean canInsertAll(List<ItemStack> batch) {
        var trial = route().copies();
        for (var stack : batch) {
            if (!Cargo.allowed(stack) || distribute(trial, stack, false, false) != stack.getQuantity()) return false;
        }
        return true;
    }

    /** A matching transfer never designates a new drawer or starts a new item type in a chest. */
    static int distribute(List<Cabinet> stores, ItemStack offer, boolean matchesOnly, boolean simulate) {
        if (!Cargo.allowed(offer)) return 0;
        int left = offer.getQuantity();
        for (int rank = 0; rank <= (matchesOnly ? 1 : 2); rank++) {
            for (var store : stores) {
                if (store.priority(offer) != rank) continue;
                left -= store.put(offer.withQuantity(left), simulate);
                if (left == 0) return offer.getQuantity();
            }
        }
        return offer.getQuantity() - left;
    }

    @Override public int insert(ItemStack stack, boolean simulate) {
        var members = route().members;
        if (members.isEmpty()) return 0;
        long[] before = members.stream().mapToLong(m -> m.store.revision()).toArray();
        int n = distribute(members.stream().map(Member::store).toList(), stack, false, simulate);
        if (!simulate && n > 0) {
            for (int i = 0; i < members.size(); i++) {
                if (members.get(i).store.revision() != before[i]) members.get(i).changed(world);
            }
        }
        return n;
    }

    @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
        for (var m : route().members) {
            var got = take(m, max, filter, simulate);
            if (got != null) return got;
        }
        return null;
    }

    private ItemStack take(Member m, int max, Predicate<ItemStack> filter, boolean simulate) {
        // A consumer's predicate can re-enter, replace a block or revoke a claim.
        var got = m.store.take(max, held -> filter.test(held) && route().members.contains(m), simulate);
        if (!simulate && got != null) m.changed(world);
        return got;
    }

    SignalReadings.Reading reading() {
        double filled = 0;
        int capacity = 0;
        for (var member : route().members) {
            var store = member.store;
            filled += SignalReadings.filledSlots(store.items(), store.slots());
            capacity += store.slots();
        }
        return new SignalReadings.Reading(SignalReadings.Kind.ITEMS, filled, capacity);
    }
}
