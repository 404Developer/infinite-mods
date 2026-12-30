package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.machine.PlacedBlockTracker;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.ui.FilterPage;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Routes are positional. Resolve ports on the world thread for each attempt, never across unloads. */
public final class Transport {
    private static final WorldCache<Transport> WORLDS = new WorldCache<>();
    private final List<Route> routes = new ArrayList<>();
    private final GlassCargo glass = new GlassCargo();
    private final Long2LongOpenHashMap boosters = new Long2LongOpenHashMap();
    private final LongOpenHashSet loaded = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<ItemPipe> removed = new Long2ObjectOpenHashMap<>();
    private LongOpenHashSet changed = new LongOpenHashSet();
    private long step;
    private final PowerClock.Steps clock = new PowerClock.Steps();

    private Transport() {}

    private static Transport of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new Transport());
    }

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        ItemPipe.type = registry.registerComponent(ItemPipe.class, ItemPipe.ID, ItemPipe.CODEC);
        PipeConnections.register(ItemPipe.type, PipeConnections.Kind.ITEM, (world, x, y, z, face) -> {
            var pipe = ItemPipe.at(world, x, y, z);
            return pipe != null && pipe.open(face);
        });
        ItemFilter.type = registry.registerComponent(ItemFilter.class, ItemFilter.ID, ItemFilter.CODEC);
        ItemSplitter.type = registry.registerComponent(ItemSplitter.class, ItemSplitter.ID, ItemSplitter.CODEC);
        PipeBooster.type = registry.registerComponent(PipeBooster.class, PipeBooster.ID, PipeBooster.CODEC);
        ItemLookup.registerProvider(ItemFilter::lookup);
        ItemLookup.registerComponent(ItemSplitter.type);
        EnergyLookup.registerComponent(PipeBooster.type);
        for (String id : List.of("Circuitry_Item_Pipe", "Circuitry_Framed_Item_Pipe", "Circuitry_Item_Pipe_Duct",
                GlassCargo.ID)) {
            CarriedComponent.register(id, ItemPipe.type, ItemPipe::turn, ItemPipe::remap);
        }
        CarriedComponent.register("Circuitry_Item_Filter", ItemFilter.type);
        CarriedComponent.register("Circuitry_Item_Splitter", ItemSplitter.type, ItemSplitter::rotate);
        CarriedComponent.register("Circuitry_Pipe_Booster", PipeBooster.type);
        Inspector.register(Transport::inspect);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, FilterPage.class, FilterPage.ID, FilterPage::open);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryDirectControl", DirectControl.class, DirectControl.CODEC);
        WrenchInteraction.register(PipeInteraction::wrench);
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new PlacedBlockTracker<>(ItemFilter.type, Set.of(FilterPage.ID)) {
            @Override protected void installed(ItemFilter filter, ItemStack stack, UUID builder) {
                filter.installed(builder);
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(ItemSplitter.type, ItemSplitter::contents, true) {});
        registry.registerSystem(new KeepEnergy<>(PipeBooster.type, "Circuitry_Pipe_Booster", PipeBooster::setEnergy) {});
        plugin.getEntityStoreRegistry().registerSystem(new TransportPlacement());
        BlockTracker splitters = new BlockTracker(ItemSplitter.type) {};
        BlockTracker boosts = new BlockTracker(PipeBooster.type) {};
        registry.registerSystem(new PipeChanges());
        registry.registerSystem(splitters);
        registry.registerSystem(boosts);
        WorldTicks.register(world -> of(world).tick(world, splitters, boosts));
    }

    /** The game replaces a block entity when its placement rules reshape a neighbour.
     * Keep its data until the matching spawn, or drop any waiting items on a genuine break. */
    private static final class PipeChanges extends RefSystem<ChunkStore> {
        @Override
        public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var at = BlockEntities.position(ref, buffer);
            if (at == null) {
                return;
            }
            Transport t = of(buffer.getExternalData().getWorld());
            long pos = BlockPos.pack(at.x, at.y, at.z);
            ItemPipe pipe = buffer.getComponent(ref, ItemPipe.type);
            if (pipe != null) {
                t.loaded.add(pos);
                if (reason == AddReason.SPAWN) {
                    ItemPipe old = t.removed.remove(pos);
                    if (old != null) {
                        pipe.restore(old);
                    }
                }
            }
            t.refresh(pos);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var at = BlockEntities.position(ref, buffer);
            if (at == null) {
                return;
            }
            World world = buffer.getExternalData().getWorld();
            Transport t = of(world);
            long pos = BlockPos.pack(at.x, at.y, at.z);
            t.refresh(pos);
            ItemPipe pipe = buffer.getComponent(ref, ItemPipe.type);
            if (pipe != null) {
                t.loaded.remove(pos);
                BlockFrames.of(world).letGo(at.x, at.y, at.z);
                if (reason == RemoveReason.REMOVE && !StorageTransfer.moving(world, pos)) {
                    t.removed.put(pos, pipe);
                }
            }
        }
    }

    private void refresh(long pos) {
        if (loaded.isEmpty()) {
            return;
        }
        if (loaded.contains(pos)) {
            changed.add(pos);
        }
        for (Direction face : Direction.ALL) {
            long adjacent = BlockPos.offset(pos, face);
            if (loaded.contains(adjacent)) {
                changed.add(adjacent);
            }
        }
    }

    static Direction facing(World world, long pos) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x(pos), y(pos), z(pos)), 0, 1, 0));
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        of(world).refresh(pos);
    }

    public static boolean attached(World world, long pipe, long neighbour) {
        var units = of(world).boosters;
        return units.containsKey(pipe) && units.get(pipe) == neighbour;
    }

    /** Share the item network's one-booster rule and clock. A closed or rotated joint stops immediately. */
    public static boolean boostFluid(World world, long pos, FluidPipe pipe, boolean simulate) {
        var transport = of(world);
        if (!transport.boosters.containsKey(pos)) return false;
        long unit = transport.boosters.get(pos);
        var booster = PipeBooster.at(world, x(unit), y(unit), z(unit));
        if (booster == null || !booster.attached() || !booster.ready()) return false;
        var direction = facing(world, unit);
        if (BlockPos.offset(unit, direction) != pos || !pipe.open(direction.opposite())) return false;
        if (!simulate) {
            booster.run(transport.step);
            BlockEntities.markChanged(world, x(unit), y(unit), z(unit));
        }
        return true;
    }

    /** Follow mounted filters backwards to notify every pipe drawing from this storage. */
    static void storageChanged(World world, long base, SideMode flow) {
        Transport transport = of(world);
        if (transport.loaded.isEmpty()) {
            return;
        }
        var queue = new LongArrayFIFOQueue();
        queue.enqueue(base);
        while (!queue.isEmpty()) {
            long pos = queue.dequeueLong();
            for (Direction d : Direction.ALL) {
                long next = BlockPos.offset(pos, d);
                ItemPipe pipe = ItemPipe.at(world, x(next), y(next), z(next));
                if (pipe != null) {
                    pipe.follow(d.opposite(), flow);
                    transport.changed.add(next);
                } else if (ItemFilter.at(world, x(next), y(next), z(next)) != null
                        && facing(world, next) == d.opposite()) {
                    // Each filter points to exactly one parent. A cycle cannot reach the container.
                    queue.enqueue(next);
                }
            }
        }
    }

    /** A sealed item store offers no port, but its face must still catch the player's click. */
    static boolean sealed(World world, long pos) {
        LongOpenHashSet seen = null;
        while (ItemFilter.at(world, x(pos), y(pos), z(pos)) != null) {
            if (seen == null) {
                seen = new LongOpenHashSet();
            }
            if (!seen.add(pos)) {
                return false;
            }
            pos = BlockPos.offset(pos, facing(world, pos));
        }
        return StorageUse.flow(world, x(pos), y(pos), z(pos)) == SideMode.OFF
            && PortableTank.at(world, x(pos), y(pos), z(pos)) == null;
    }

    public static boolean showing(World world, int x, int y, int z) {
        return GlassCargo.showing(world, x, y, z);
    }

    private void tick(World world, BlockTracker splitters, BlockTracker boosts) {
        for (var entry : removed.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            if (entry.getValue().pending != null) {
                DroppedItems.scatter(world, x(pos), y(pos), z(pos), entry.getValue().contents());
            }
        }
        removed.clear();
        // Refresh shapes and routes on the next world tick even between transfer steps.
        boolean refreshed = !changed.isEmpty();
        if (refreshed) {
            rebuild(world, loaded.toLongArray(), boosts.positions(world));
        }
        int steps = clock.advance(world.getTps());
        for (int turn = 0; turn < steps; turn++) {
            step++;
            for (long pos : splitters.positions(world)) {
                ItemSplitter s = ItemSplitter.at(world, x(pos), y(pos), z(pos));
                if (s != null) {
                    if (s.tick()) {
                        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
                    }
                    Blocks.setState(world, x(pos), y(pos), z(pos), s.state());
                }
            }
            long[] units = boosts.positions(world);
            if (!refreshed && step % 5 == 0 && (!loaded.isEmpty() || units.length > 0)) {
                // Dynamic ports can change availability without a block being placed or broken.
                rebuild(world, loaded.toLongArray(), units);
            }
            for (Route route : routes) {
                route.transfer(world, step, boosters);
            }
            for (long pos : units) {
                PipeBooster b = PipeBooster.at(world, x(pos), y(pos), z(pos));
                if (b != null) {
                    Blocks.setState(world, x(pos), y(pos), z(pos), b.state(step));
                }
            }
        }
        glass.tick(world);
    }

    private record End(long pos, Direction face, long base) {
        ItemFilter.End resolve(World world) {
            ItemFilter.End end = ItemFilter.resolve(world, pos, face);
            return end != null && end.base() == base ? end : null;
        }

        int distance(long start) {
            return Math.abs(x(pos) - x(start)) + Math.abs(y(pos) - y(start)) + Math.abs(z(pos) - z(start));
        }
    }

    /** Walk each connected set once, even for loops. Direction order and position break distance ties. */
    private void rebuild(World world, long[] places, long[] units) {
        LongOpenHashSet edits = changed;
        if (!edits.isEmpty()) {
            changed = new LongOpenHashSet();
        }
        routes.clear();
        glass.reset();
        boosters.clear();
        var pipes = new Long2ObjectOpenHashMap<ItemPipe>();
        Arrays.sort(places);
        for (long pos : places) {
            ItemPipe pipe = ItemPipe.at(world, x(pos), y(pos), z(pos));
            if (pipe != null) {
                pipes.put(pos, pipe);
            }
        }
        Arrays.sort(units);
        for (long unit : units) {
            PipeBooster booster = PipeBooster.at(world, x(unit), y(unit), z(unit));
            if (booster == null) {
                continue;
            }
            Direction side = facing(world, unit);
            long at = BlockPos.offset(unit, side);
            ItemPipe pipe = pipes.get(at);
            var fluid = pipe == null ? FluidPipe.at(world, x(at), y(at), z(at)) : null;
            boolean open = pipe != null ? pipe.open(side.opposite()) : fluid != null && fluid.open(side.opposite());
            booster.attach(open && !boosters.containsKey(at), step);
            if (booster.attached()) {
                boosters.put(at, unit);
            }
        }
        var visited = new LongOpenHashSet();
        var sourceStores = new LongOpenHashSet();
        var queue = new ArrayDeque<Long>();
        for (long start : places) {
            if (!pipes.containsKey(start) || !visited.add(start)) {
                continue;
            }
            queue.add(start);
            sourceStores.clear();
            List<End> destinations = new ArrayList<>();
            record Feed(long pos, List<End> inputs) {}
            List<Feed> sources = new ArrayList<>();
            boolean edited = false;
            boolean visible = false;
            while (!queue.isEmpty()) {
                long pos = queue.removeFirst();
                edited |= edits.contains(pos);
                visible |= glass.register(world, pos);
                ItemPipe pipe = pipes.get(pos);
                List<End> inputs = new ArrayList<>();
                int sides = 0, pulling = 0;
                for (Direction d : Direction.ALL) {
                    pipe.follow(d, null);
                    if (!pipe.open(d)) {
                        continue;
                    }
                    long other = BlockPos.offset(pos, d);
                    ItemPipe adjacent = pipes.get(other);
                    if (adjacent != null) {
                        if (!adjacent.open(d.opposite())) {
                            continue;
                        }
                        if (visited.add(other)) {
                            queue.add(other);
                        }
                    } else if (!boosters.containsKey(pos) || boosters.get(pos) != other) {
                        var block = Blocks.type(world, x(other), y(other), z(other));
                        if (block == null || Blocks.isClear(block)) {
                            continue;
                        }
                        ItemFilter.End resolved = ItemFilter.resolve(world, other, d.opposite());
                        if (resolved == null) {
                            if (sealed(world, other)) {
                                pipe.follow(d, SideMode.OFF);
                            }
                            continue;
                        }
                        long base = resolved.base();
                        SideMode flow = StorageUse.flow(world, x(base), y(base), z(base));
                        var splitter = resolved.side().axis() == 1 ? null : ItemSplitter.at(world, x(base), y(base), z(base));
                        pipe.followPort(d, flow, resolved.port().canExtract(), splitter != null && splitter.output(resolved.side()));
                        End end = new End(other, d.opposite(), base);
                        if (pipe.pulls(d)) {
                            pulling |= ItemPipe.bit(d);
                            inputs.add(end);
                            if (flow != null) {
                                sourceStores.add(base);
                            }
                        } else if (resolved.port().canInsert()) {
                            destinations.add(end);
                        }
                    }
                    sides |= ItemPipe.bit(d);
                }
                show(world, pos, sides, pulling);
                if (!inputs.isEmpty() || pipe.pending != null) {
                    sources.add(new Feed(pos, inputs));
                }
            }
            // A line that wraps two stores must not shuttle their contents back through other faces.
            if (!sourceStores.isEmpty()) {
                destinations.removeIf(end -> sourceStores.contains(end.base));
            }
            for (Feed source : sources) {
                if (edited) {
                    pipes.get(source.pos).connected();
                }
                var outputs = new ArrayList<>(destinations);
                outputs.sort(Comparator.comparingInt((End e) -> e.distance(source.pos))
                    .thenComparingLong(End::pos).thenComparing(End::face));
                routes.add(new Route(source.pos, source.inputs, outputs, visible));
            }
        }
        routes.sort(Comparator.comparingLong(Route::pos));
    }

    private static void show(World world, long pos, int mask, int pull) {
        int x = x(pos), y = y(pos), z = z(pos);
        BlockFrames frames = BlockFrames.of(world);
        String state = (pull == 0 ? "Pipe" : "Pull") + mask;
        boolean changed = !state.equals(Blocks.state(world, x, y, z));
        if (changed) {
            Blocks.setState(world, x, y, z, state);
        }
        if (pull == 0) {
            if (changed || frames.frame(x, y, z) >= 0) {
                frames.letGo(x, y, z);
            }
            return;
        }
        float frame = (pull + .5f) * 3;
        if (changed || frames.frame(x, y, z) != frame) {
            frames.hold(x, y, z, frame);
        }
    }

    private record Route(long pos, List<End> inputs, List<End> outputs, boolean visible) {
        // Retain the exact pipe connection even when several filters wrap a single inventory.
        private record Target(End output, ItemFilter.End resolved) {}

        void transfer(World world, long step, Long2LongOpenHashMap units) {
            ItemPipe pipe = ItemPipe.at(world, x(pos), y(pos), z(pos));
            if (pipe == null) {
                return;
            }
            long unit = units.get(pos);
            PipeBooster booster = units.containsKey(pos) ? PipeBooster.at(world, x(unit), y(unit), z(unit)) : null;
            boolean fast = booster != null && booster.ready();
            if (!pipe.due(step, fast)) {
                return;
            }
            List<Target> targets = new ArrayList<>();
            for (End output : outputs) {
                ItemFilter.End end = output.resolve(world);
                if (end != null && end.port().canInsert()) {
                    targets.add(new Target(output, end));
                }
            }
            boolean moved = false;
            if (pipe.pending != null) {
                // A saved remainder has no live inlet. Resolve the origin again for identity only.
                var origin = ItemLookup.find(world, x(pipe.origin), y(pipe.origin), z(pipe.origin), null);
                var source = origin == null ? null : new ItemFilter.End(pipe.origin, null, origin);
                boolean delivered = deliver(world, targets, pipe, null, source);
                pipe.attempted(step, fast, delivered);
                return;
            }
            if (!targets.isEmpty()) {
                for (End input : inputs) {
                    ItemFilter.End from = input.resolve(world);
                    if (from == null || !from.port().canExtract()) {
                        continue;
                    }
                    boolean boost = booster != null && booster.ready();
                    if (move(world, pipe, from, input.face.opposite(), targets, boost ? 64 : 8)) {
                        moved = true;
                        if (boost) {
                            booster.run(step);
                            BlockEntities.markChanged(world, x(unit), y(unit), z(unit));
                        }
                    }
                    if (pipe.pending != null) {
                        break;
                    }
                }
            }
            pipe.attempted(step, booster != null && booster.ready(), moved);
        }

        private boolean move(World world, ItemPipe pipe, ItemFilter.End from, Direction inlet, List<Target> targets, int limit) {
            int remaining = limit;
            long source = from.storage();
            var products = from.port().outputsOnly();
            while (remaining > 0) {
                // Offer at most the remaining pull budget. Exact-batch ports can reject a short
                // first stack even when a later stack of the same item would fit.
                int budget = remaining;
                ItemStack offer = products.extract(budget, item -> room(targets, from,
                    item.withQuantity(Math.min(budget, item.getQuantity()))) > 0, true);
                if (ItemStack.isEmpty(offer)) {
                    break;
                }
                int count = room(targets, from, offer);
                if (count <= 0) {
                    break;
                }
                ItemStack taken = products.extract(count,
                    item -> item.getQuantity() >= count && item.isStackableWith(offer), false);
                if (ItemStack.isEmpty(taken)) {
                    break;
                }
                remaining -= taken.getQuantity();
                // Reserve the stack before calling external ports. Keep any shortfall saved on the
                // pipe for the next attempt, including when the source only allows extraction.
                pipe.origin = source;
                pipe.pending = taken;
                BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
                deliver(world, targets, pipe, inlet, from);
                if (pipe.pending != null || ItemSplitter.at(world, x(from.base()), y(from.base()), z(from.base())) != null) {
                    break;
                }
            }
            return remaining < limit;
        }

        private static ItemStack rest(ItemStack stack, int sent) {
            return sent >= stack.getQuantity() ? null : stack.withQuantity(stack.getQuantity() - sent);
        }

        private static boolean same(ItemFilter.End from, ItemFilter.End to) {
            return from.storage() == to.storage()
                || from.port().storageKey(from.base()).equals(to.port().storageKey(to.base()));
        }

        /** Probe just one destination at a time. Two filters may expose the same free slot. */
        private static int room(List<Target> targets, ItemFilter.End from, ItemStack stack) {
            for (var target : targets) {
                var end = target.resolved;
                if (!same(from, end) && stack.getQuantity() >= end.port().minimumInsert()) {
                    int n = end.port().previewInsertFrom(from.port(), stack);
                    if (n > 0) {
                        return Math.min(n, stack.getQuantity());
                    }
                }
            }
            return 0;
        }

        private boolean deliver(World world, List<Target> targets, ItemPipe pipe, @Nullable Direction inlet,
                                @Nullable ItemFilter.End from) {
            boolean moved = false;
            for (var target : targets) {
                var end = target.resolved;
                if (end.base() == pipe.origin || end.storage() == pipe.origin
                        || from != null && (same(from, end) || end.port().previewInsertFrom(from.port(), pipe.pending) <= 0)) {
                    continue;
                }
                ItemStack stack = pipe.pending;
                int n = end.port().insert(stack, false);
                if (n > 0) {
                    // Before calling another port, commit this one. Two fronts can share a chest.
                    pipe.pending = rest(stack, n);
                    moved = true;
                    BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
                    if (visible) {
                        var output = target.output;
                        of(world).glass.transfer(world, pos, inlet == null ? output.face : inlet,
                            BlockPos.offset(output.pos, output.face), output.face.opposite(), stack);
                    }
                    if (pipe.pending == null) {
                        break;
                    }
                }
            }
            return moved;
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = BlockPos.pack(x, y, z);
        ItemPipe p = ItemPipe.at(world, x, y, z);
        if (p != null) {
            List<String> pulling = new ArrayList<>();
            List<String> closed = new ArrayList<>();
            List<String> controlled = new ArrayList<>();
            for (Direction face : Direction.ALL) {
                ItemPipe other = ItemPipe.at(world, x + face.dx, y + face.dy, z + face.dz);
                if (!p.open(face) || other != null && !other.open(face.opposite())) {
                    closed.add(face.name());
                } else if (other == null) {
                    if (p.pulls(face)) {
                        pulling.add(face.name());
                    }
                    if (p.storageControls(face)) {
                        controlled.add(face.name());
                    }
                }
            }
            if (!pulling.isEmpty()) {
                lines.add("Pulls from " + String.join(", ", pulling));
            } else if (controlled.isEmpty()) {
                lines.add("To draw items, wrench a pipe end or the connected machine face.");
            }
            if (!controlled.isEmpty()) {
                lines.add("Storage controls " + String.join(", ", controlled) + ". Wrench the container to change flow.");
            }
            if (!closed.isEmpty()) {
                lines.add("Disconnected on " + String.join(", ", closed));
            }
            if (p.pending != null) {
                lines.add("Waiting to deliver " + p.pending.getQuantity() + " items");
            }
        }
        ItemSplitter splitter = ItemSplitter.at(world, x, y, z);
        if (splitter != null) {
            lines.add("Split mode " + splitter.mode() + ", holding " + splitter.count());
            for (Direction d : Direction.ALL) {
                if (splitter.output(d)) {
                    lines.add(d + " output" + (splitter.mode() == ItemSplitter.Mode.ROUND_ROBIN ? "" : " reserved " + splitter.reserved(d)));
                }
            }
        }
        PipeBooster b = PipeBooster.at(world, x, y, z);
        if (b != null) {
            lines.add(!b.attached() ? "Place against an extracting item or fluid pipe" : b.ready() ? "Boost ready" : "Needs 32 E to boost");
        }
        ItemFilter filter = ItemFilter.at(world, x, y, z);
        if (filter != null) {
            lines.add((filter.blocksListed() ? "Blocks" : "Allows") + " listed items "
                + (filter.inputOnly() ? "on input only" : "both ways") + ". Faces " + facing(world, pos));
        }
    }
}
