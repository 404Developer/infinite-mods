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

/** One live entrance. An access point follows its bound controller and never another port. */
final class Wall implements ItemPort {
    record Member(long pos, Cabinet store, int closed) {
        boolean inlet() { return (closed & 1) == 0; }
        boolean outlet() { return (closed & 2) == 0; }
        void changed(World world) { BlockEntities.markChanged(world, x(pos), y(pos), z(pos)); }
    }
    record Route(List<Member> members, int unavailable, long epoch, long entry, Routes.Watch path) {
        Route(List<Member> members, int unavailable) { this(members, unavailable, 0, 0, null); }
        List<Cabinet> copies() { return members.stream().map(m -> m.store.clone()).toList(); }
    }
    record Group(Set<UUID> ids) {}

    final World world;
    final long pos;
    final Cabinet root, hub;
    final long hubPos;
    private final StoreLinks.Point binding;
    private final Direction face;
    final UUID actor;
    private final boolean automation, surfaceOnly;

    private Wall(World world, long pos, Cabinet root, Direction face, UUID actor, boolean automation, boolean surfaceOnly) {
        this.world = world;
        this.pos = pos;
        this.root = root;
        hub = root.node() == null ? root : Routes.head(world, pos, root);
        binding = root.node() == null ? null : root.links().parent();
        hubPos = binding != null ? binding.pos() : pos;
        this.face = face;
        this.actor = actor;
        this.automation = automation;
        this.surfaceOnly = surfaceOnly;
    }

    /** Painting an unbound endpoint touches its shell and never confers a route to the controller. */
    static Wall surface(World world, long pos, UUID actor) {
        if (!world.isInThread()) return null;
        var root = Cabinet.at(world, pos);
        if (root == null || !root.available() || !permitted(world, pos, null, actor)) return null;
        return new Wall(world, pos, root, null, actor, false, root.node() != null);
    }

    static Wall open(World world, long pos, Direction face, UUID actor) {
        return open(world, pos, face, actor, actor == null);
    }

    static Wall open(World world, long pos, Direction face, UUID actor, boolean automation) {
        if (!world.isInThread()) return null;
        var root = Cabinet.at(world, pos);
        if (root == null || !root.available()) return null;
        if (root.node() != null && (!root.node().entrance() || !automation && root.node() != NetworkNode.ACCESS)) return null;
        var port = new Wall(world, pos, root, face, actor, automation, false);
        return port.live() ? port : null;
    }

    boolean live() {
        return world.isInThread() && root.available() && Cabinet.at(world, pos) == root
            && permitted(world, pos, face, actor)
            && (surfaceOnly || root.node() == null || hub != null && binding == root.links().parent()
                && Routes.head(world, pos, root) == hub
                && permitted(world, hubPos, null, actor));
    }

    int closed() {
        if (!automation) return 0;
        return root.closed(face) | (root == hub ? 0 : hub.closed(null) | root.node().closed);
    }

    UUID home() { return hub.id(); }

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
        if (surfaceOnly || !live()) return new Route(List.of(), 1);
        var stores = new ArrayList<Member>();
        var seen = new HashSet<UUID>();
        if (!root.controller()) {
            int unavailable = append(stores, seen, pos, root, face, 0);
            return new Route(List.copyOf(stores), unavailable);
        }
        var result = Routes.resolve(this);
        return new Route(result.items(), result.missing(), hub.revision(), root.revision(), result.path());
    }

    int shut(Cabinet store, Direction approach) {
        return automation ? closed() | store.closed(approach) : 0;
    }

    int append(List<Member> members, Set<UUID> seen, long p, Cabinet store, Direction approach, int previous) {
        int shut = previous | shut(store, approach);
        store = Channels.stock(store);
        if (store == null) return 1;
        if (shut == 3 || !seen.add(store.id())) return shut == 3 ? 1 : 0;
        var first = new Member(p, store, shut);
        members.add(first);
        if (store.partner() == null) return 0;
        var dir = store.side();
        long next = offset(p, dir);
        var peer = Cabinet.at(world, next);
        if (peer == null || !peer.available() || peer.spec() != store.spec() || !store.partner().equals(peer.id())
                || !store.id().equals(peer.partner()) || peer.side() != dir.opposite()
                || !permitted(world, next, dir.opposite(), actor)) return 1;
        if (root.controller() && (Routes.distance(hubPos, next) > NetworkNode.reach()
                || peer.links().isolated() || peer.links().parent() != null
                && !Routes.attached(hub, hubPos, next, peer.id(), peer.links()))) return 1;
        int other = shut | (automation ? peer.closed(dir.opposite()) : 0);
        if (other == 3) return 1;
        if (seen.add(peer.id())) {
            // Use the same physical order from either half.
            members.add(next < p ? members.size() - 1 : members.size(), new Member(next, peer, other));
        }
        return 0;
    }

    boolean clearLid() {
        if (root.spec().family() != StoreKind.Family.CHEST) return true;
        for (var m : route().members) {
            var above = Blocks.type(world, x(m.pos), y(m.pos) + 1, z(m.pos));
            if (above == null || above.getMaterial() == com.hypixel.hytale.protocol.BlockMaterial.Solid) return false;
        }
        return true;
    }

    @Override public StockStamp stockStamp() {
        if (!root.controller() || surfaceOnly || !live()) return null;
        // A policy may change without changing a block. Do not expose private edit timing.
        if (root != hub || MachinePermissions.registered()) return Routes.DYNAMIC;
        return FittingProviders.observe(Routes.stamp(this));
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
        var route = route();
        return route.members.stream().filter(Member::outlet)
            .<ItemPort>map(member -> new Source(this, member, route, null, -1)).toList();
    }

    @Override public int extractStock(ItemStack sample, int amount, boolean simulate) {
        // ItemPort's default calls the physical extract path. A measured order must
        // only consume the same canonical, finite stock that visitStock reported.
        if (amount <= 0 || !Cargo.resolved(sample)) return 0;
        int limit = Math.min(amount, sample.getItem().getMaxStack());
        for (var source : stockSources()) {
            var result = source.extract(limit, offer -> Cargo.same(sample, offer), simulate);
            if (!ItemStack.isEmpty(result)) return result.getQuantity();
        }
        return 0;
    }

    @Override public void visitStock(java.util.function.BiConsumer<ItemStack, Long> sink) {
        for (var source : stockSources()) source.visitStock(sink);
    }

    @Override public List<ItemPort> stockInputs(ItemStack sample) {
        if (!Cargo.allowed(sample)) return List.of();
        var route = route();
        var locked = new ArrayList<ItemPort>();
        var matching = new ArrayList<ItemPort>();
        var free = new ArrayList<ItemPort>();
        var overflow = new ArrayList<ItemPort>();
        for (var member : route.members) {
            if (!member.inlet()) continue;
            int rank = inputRank(member.store, sample);
            if (rank < 0) continue;
            var input = new Source(this, member, route, sample, rank);
            switch (rank) {
                case 0 -> locked.add(input);
                case 1 -> matching.add(input);
                case 2 -> free.add(input);
                case 3 -> overflow.add(input);
            }
        }
        locked.addAll(matching);
        locked.addAll(free);
        locked.addAll(overflow);
        return List.copyOf(locked);
    }

    // One key per physical tray. A full locked front must not put the free fronts of a
    // divided drawer ahead of another drawer's lock. A new query can offer the next rank.
    private static boolean divided(Cabinet store) {
        return store.drawer() && store.spec().compartments() > 1 && !store.spec().compact();
    }

    static int inputRank(Cabinet store, ItemStack sample) {
        // A full armed drawer must never outrank actual storage on this route.
        if (store.portOverflow(sample) && store.acceptAmount(sample, 1, true) == 0) return 3;
        if (!divided(store)) return store.routePriority(sample);
        int best = 3;
        for (int i=0; i<store.spec().compartments(); i++) {
            int rank = store.routePriority(i,sample);
            if (rank >= 0 && rank < best && (rank == 2 || store.count(i) < store.capacity(i))) best = rank;
        }
        return best == 3 ? -1 : best;
    }

    static int inputLimit(Cabinet store, ItemStack sample, int rank, int amount) {
        if (!divided(store) || rank >= 2) return amount;
        long space = 0;
        for (int i=0; i<store.spec().compartments(); i++) {
            int current = store.routePriority(i,sample);
            if (current >= 0 && current <= rank) space += Math.max(0, store.capacity(i) - store.count(i));
        }
        return (int)Math.min(space, amount);
    }

    /** Keep the controller in the access path, even when a ledger selects just one drawer. */
    private static final class Source implements ItemPort {
        private final Wall wall;
        private Member member;
        private final Routes.Watch path;
        private final ItemStack key;
        private final int rank, limit;
        private final Cabinet endpoint;
        Source(Wall wall, Member member, Route route, ItemStack key, int rank) {
            this.wall = wall;
            this.member = member;
            this.path = route.path;
            this.key = key;
            this.rank = rank;
            // A lone tray has no other priority to pre-empt.
            this.limit = route.members.size() == 1 ? 2 : rank;
            this.endpoint = member.store.shared ? Cabinet.at(wall.world, member.pos) : member.store;
        }
        @Override public long storageBase(long adjacent) { return member.pos; }
        @Override public Object storageKey(long adjacent) { return new Group(Set.of(member.store.id())); }
        private boolean present() {
            if (!member.store.shared) return Routes.present(wall, member, path);
            if (!Routes.current(wall,path) || Cabinet.at(wall.world, member.pos) != endpoint) return false;
            for (var next : wall.route().members) {
                if (next.pos == member.pos && next.closed == member.closed && next.store.shared
                        && next.store.id().equals(member.store.id())) {
                    member = next;
                    return true;
                }
            }
            return false;
        }
        @Override public boolean canInsert() {
            if (key == null || !member.inlet() || !present()) return false;
            int now = inputRank(member.store, key);
            return now >= 0 && now <= rank;
        }
        @Override public boolean canExtract() { return key == null && member.outlet() && present(); }
        @Override public List<ItemPort> stockSources() { return canExtract() ? List.of(this) : List.of(); }
        @Override public List<ItemPort> stockInputs(ItemStack sample) {
            return Cargo.same(key,sample) && canInsert() ? List.of(this) : List.of();
        }
        @Override public boolean designated(ItemStack sample) {
            return Cargo.same(key,sample) && canInsert() && inputRank(member.store, key) < 2;
        }
        @Override public int previewInsertFrom(ItemPort source, ItemStack offer) {
            if (source.storageKey(Long.MIN_VALUE) instanceof Group g && (!source.canExtract() || g.ids.contains(member.store.id()))) return 0;
            return insert(offer,true);
        }
        @Override public void visitStock(java.util.function.BiConsumer<ItemStack, Long> sink) {
            if (!canExtract()) return;
            var store = member.store;
            long revision = store.revision();
            store.report((sample,n) -> {
                // A sink can withdraw through another entrance or revoke the claim.
                if (canExtract() && member.store == store && store.revision() == revision) sink.accept(sample,n);
            });
        }
        @Override public int insert(ItemStack stack, boolean simulate) {
            return ItemStack.isEmpty(stack) ? 0 : insertStock(stack.withQuantity(1), stack.getQuantity(), simulate);
        }
        @Override public boolean canInsertAll(List<ItemStack> stacks) {
            if (!canInsert() || stacks.isEmpty()) return false;
            var original = member.store;
            long revision = original.revision();
            var copy = original.clone();
            for (var item : stacks) {
                if (!Cargo.same(key,item) || !Cargo.allowed(item)
                        || inputLimit(copy,key,limit,item.getQuantity()) < item.getQuantity()
                        || copy.acceptAmount(key,item.getQuantity(),false) != item.getQuantity()
                            && !discardable(copy, key)) return false;
            }
            return canInsert() && original == member.store && original.revision() == revision;
        }
        @Override public boolean bulkStock() { return true; }
        @Override public int insertStock(ItemStack sample, int amount, boolean simulate) {
            if (amount <= 0 || !Cargo.same(key,sample) || !canInsert()) return 0;
            return bulk(sample,inputLimit(member.store,sample,limit,amount),simulate,true);
        }
        @Override public int extractStock(ItemStack sample, int amount, boolean simulate) {
            if (!canExtract()) return 0;
            return bulk(sample, amount, simulate, false);
        }
        private boolean discardable(Cabinet target, ItemStack sample) {
            if (!target.portOverflow(sample)) return false;
            for (var other : wall.route().members) {
                if (other.inlet() && !other.store.id().equals(target.id())
                        && other.store.acceptAmount(sample, 1, true) > 0) return false;
            }
            return canInsert() || present() && member.inlet() && member.store.portOverflow(sample);
        }
        private int bulk(ItemStack sample, int amount, boolean simulate, boolean add) {
            var before = member.store;
            var target = before.shared && !simulate ? before.clone() : before;
            int n = add ? target.acceptAmount(sample, amount, simulate) : target.withdrawAmount(sample, amount, simulate);
            if (add && n < amount && discardable(target, sample)) n = amount;
            if (!simulate && n > 0) {
                if (before.shared) return Channels.replace(before, target) ? n : 0;
                member.changed(wall.world);
            }
            return n;
        }
        @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
            return canExtract() ? wall.take(member, path, max, filter, simulate, false) : null;
        }
    }

    @Override public int previewInsertFrom(ItemPort source, ItemStack offer) {
        var key = source.storageKey(Long.MIN_VALUE);
        if (key instanceof Group other) {
            if (!source.canExtract()) return 0;
            for (var m : route().members) if (other.ids.contains(m.store.id())) return 0;
        }
        return insert(offer, true);
    }

    @Override public boolean canInsert() { return available(1); }
    @Override public boolean canExtract() { return available(2); }

    /** Pipe connection checks need a single permitted face. Real transfers still resolve the live route. */
    private boolean available(int mask) {
        if (surfaceOnly || !live() || (closed() & mask) != 0) return false;
        if (root.controller()) return Routes.available(this,mask);
        for (var member : route().members) if ((member.closed() & mask) == 0) return true;
        return false;
    }

    @Override public boolean canInsertAll(List<ItemStack> batch) {
        long policy = FittingProviders.revision();
        var before = route();
        if (before.members.isEmpty() || batch.isEmpty()) return false;
        var inputs = before.members.stream().filter(Member::inlet).toList();
        if (inputs.isEmpty()) return false;
        var revisions = inputs.stream().mapToLong(m -> m.store.revision()).toArray();
        var trial = inputs.stream().map(m -> m.store.clone()).toList();
        for (var stack : batch) {
            if (!Cargo.allowed(stack) || portInsert(trial, stack, false) != stack.getQuantity()) return false;
        }
        // A provider can supply a live list backed by another port. Never advertise a fit
        // based on trays that changed while the caller was enumerating its offers.
        if (!before.equals(route()) || policy != FittingProviders.revision()) return false;
        for (int i=0; i<inputs.size(); i++) if (inputs.get(i).store.revision()!=revisions[i]) return false;
        return true;
    }

    /** A matching transfer never designates a new drawer or starts a new item type in a chest. */
    static int distribute(List<Cabinet> stores, ItemStack offer, boolean matchesOnly, boolean simulate) {
        if (!Cargo.allowed(offer)) return 0;
        int left = offer.getQuantity();
        for (int rank = 0; rank <= (matchesOnly ? 1 : 2); rank++) {
            for (var store : stores) {
                if (!store.available()) continue;
                for (int part = 0; part < store.spec().compartments(); part++) {
                    if (store.routePriority(part, offer) != rank) continue;
                    left -= store.put(part, offer.withQuantity(left), simulate);
                    if (left == 0) return offer.getQuantity();
                }
            }
        }
        return offer.getQuantity() - left;
    }

    @Override public int insert(ItemStack stack, boolean simulate) {
        return deposit(stack, false, simulate, true);
    }

    static int portInsert(List<Cabinet> stores, ItemStack stack, boolean simulate) {
        int stored = distribute(stores, stack, false, simulate);
        if (!ItemStack.isEmpty(stack) && stored < stack.getQuantity()) {
            for (var store : stores) if (store.portOverflow(stack)) return stack.getQuantity();
        }
        return stored;
    }

    int deposit(ItemStack stack, boolean matching, boolean simulate) {
        return deposit(stack, matching, simulate, false);
    }

    private int deposit(ItemStack stack, boolean matching, boolean simulate, boolean port) {
        var members = route().members.stream().filter(Member::inlet).toList();
        if (members.isEmpty()) return 0;
        if (!simulate && members.stream().anyMatch(m -> m.store.shared)) {
            var copies = members.stream().map(m -> m.store.clone()).toList();
            int n = port ? portInsert(copies, stack, false) : distribute(copies, stack, matching, false);
            return n > 0 && apply(members, copies, () -> true) ? n : 0;
        }
        long[] before = members.stream().mapToLong(m -> m.store.revision()).toArray();
        var stores = members.stream().map(Member::store).toList();
        int n = port ? portInsert(stores, stack, simulate) : distribute(stores, stack, matching, simulate);
        if (!simulate && n > 0) {
            for (int i = 0; i < members.size(); i++) {
                if (members.get(i).store.revision() != before[i]) members.get(i).changed(world);
            }
        }
        return n;
    }

    /** Freeze local trays against inventory callbacks. Shared snapshots are exchanged by version. */
    boolean apply(List<Member> members, List<Cabinet> trials, java.util.function.BooleanSupplier pay) {
        boolean shared = false;
        for (var m : members) {
            if (m.store.shared) shared = true;
            else m.store.busy = true;
        }
        try {
            if (shared ? !Channels.commit(members.stream().map(Member::store).toList(), trials, pay)
                    : !pay.getAsBoolean()) return false;
            for (int i = 0; i < members.size(); i++) {
                var m = members.get(i);
                if (m.store.shared || m.store.revision() == trials.get(i).revision()) continue;
                m.store.adopt(trials.get(i));
                m.changed(world);
            }
            return true;
        } finally {
            for (var m : members) if (!m.store.shared) m.store.busy = false;
        }
    }

    @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
        if (max < 1) return null;
        var route = route();
        for (var m : route.members) {
            if (!m.outlet()) continue;
            // Only the physical output, never a paid stock source or player transaction.
            boolean machine = automation && actor == null && !Disposal.preserving();
            var supply = machine ? m.store.rule(Fitting.SUPPLY) : null;
            if (supply != null && supply.vending != null) {
                long before = m.store.revision();
                var copy = SupplyPort.copy(world, m.pos, m.store, supply, max, m.store::allowsOutput, filter,
                    () -> readable(m, route.path) && before == m.store.revision());
                if (copy != null) return copy;
                continue;
            }
            if (machine && m.store.bulk() && m.store.fittings().provider(-1) != null) {
                long revision = m.store.revision(), policy = FittingProviders.revision();
                for (int slot = 0; slot < DrawerFittings.UTILITY_SLOTS; slot++) {
                    var tool = m.store.fittings().tool(slot);
                    var offer = DrawerVending.offer(world, m.pos, m.store, tool, max);
                    if (offer == null) continue;
                    boolean selected = filter.test(offer);
                    if (!readable(m,route.path) || revision != m.store.revision() || policy != FittingProviders.revision()) return null;
                    if (selected) return offer.equals(DrawerVending.offer(world, m.pos, m.store, tool, max)) ? offer : null;
                }
            }
            var got = take(m, route.path, max, filter, simulate, machine);
            if (got != null) return got;
        }
        return null;
    }

    private boolean readable(Member m, Routes.Watch path) {
        return m.store.shared ? Routes.current(this,path) && route().members.contains(m) : Routes.present(this,m,path);
    }

    private ItemStack take(Member m, Routes.Watch path, int max, Predicate<ItemStack> filter, boolean simulate, boolean forms) {
        // A consumer's predicate can re-enter, replace a block or revoke a claim.
        var target = m.store.shared && !simulate ? m.store.clone() : m.store;
        var got = target.take(max, held -> readable(m,path) && filter.test(held) && readable(m,path), simulate, forms);
        if (!simulate && got != null) {
            if (m.store.shared) return Channels.replace(m.store, target) ? got : null;
            m.changed(world);
        }
        return got;
    }

    SignalReadings.Reading reading() {
        double filled = 0;
        double capacity = 0;
        for (var member : route().members) {
            if (!member.outlet()) continue;
            var reading = member.store.reading();
            // A drawer can signal one selected front. A controller always reports its full route.
            if (member.store == root && !root.channel() && root.spec().rack()) return reading;
            filled += reading.amount();
            capacity += reading.capacity();
        }
        return new SignalReadings.Reading(SignalReadings.Kind.ITEMS, filled, capacity);
    }
}
