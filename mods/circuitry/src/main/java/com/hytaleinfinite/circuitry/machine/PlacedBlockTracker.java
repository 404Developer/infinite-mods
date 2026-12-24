package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.HolderSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Bind a player's identity or item contents only to the block created by that placement. */
public abstract class PlacedBlockTracker<T extends Component<ChunkStore>> extends BlockTracker {
    record Placement(long site, ItemStack stack, UUID builder) {}
    private record Pending(PlaceBlockEvent event, ItemStack stack, UUID builder, long tick, BooleanSupplier paid) {}
    private record Installation(World world, FieldWork.Cell target, ItemStack stack, @Nullable UUID builder,
                                @Nullable Charge charge) {}
    private static final class Charge {
        final long amount;
        boolean settled;
        Charge(long amount) { this.amount = amount; }
    }
    private static final ScopedValue<Installation> INSTALL = ScopedValue.newInstance();
    private static final WorldCache<Map<Long, Pending>> PENDING = new WorldCache<>();
    private static final Set<String> WATCHED = new HashSet<>();
    private final ComponentType<ChunkStore, T> type;
    private final Set<String> items;

    protected PlacedBlockTracker(ComponentType<ChunkStore, T> type, Set<String> items) {
        super(type);
        this.type = type;
        this.items = items;
        WATCHED.addAll(items);
    }

    public static void setup(JavaPlugin plugin) {
        WATCHED.addAll(SurvivalFixtures.ITEMS);
        SurvivalFixtures.setup(plugin);
        plugin.getEntityStoreRegistry().registerSystem(new Placements());
        WorldTicks.register(world -> {
            var pending = PENDING.get(world);
            if (pending == null) return;
            pending.values().removeIf(entry -> entry.tick != world.getTick() || entry.event.isCancelled());
            if (pending.isEmpty()) PENDING.remove(world);
        });
    }

    // A sleeping section stores a holder and later reports LOAD. It cannot attach the paid
    // item's data or distinguish a new builder from the owner of a saved or copied block.
    static boolean awake(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        return section != null && section.getStore().getComponent(section, ChunkStore.REGISTRY.getNonTickingComponentType()) == null;
    }

    /** The field head has already passed all placement checks and paid for exactly this item. */
    static boolean install(World world, FieldWork.Cell target, String id, ItemStack stack, @Nullable UUID builder, RotationTuple turn) {
        long amount = Batteries.HIGH_CAPACITY.equals(id) ? ItemEnergy.get(stack) : 0;
        if (amount > 0 && !awake(world, target.x(), target.y(), target.z())) return false;
        var charge = amount > 0 ? new Charge(amount) : null;
        boolean placed = ScopedValue.where(INSTALL, new Installation(world, target, stack, builder, charge))
            .call(() -> Blocks.place(world, target.x(), target.y(), target.z(), id, turn));
        // A direct write bypasses the native player interaction that normally stamps a
        // fitting. Only stamp a newly paid installation and never overwrite an existing owner.
        var fitting = StockFitting.of(id);
        if (placed && builder != null && (fitting != null || SimpleSignals.secured(id)
                || BlockMotion.stockStorage(BlockType.getAssetMap().getAsset(id)) != null)
                && Blocks.type(world, target.x(), target.y(), target.z()) == BlockType.getAssetMap().getAsset(id)) {
            var ref = BlockModule.getBlockEntity(world, target.x(), target.y(), target.z());
            var marker = PlacedByInteractionComponent.getComponentType();
            if (ref != null && ref.isValid() && ref.getStore().getComponent(ref, marker) == null) {
                if (fitting != null) fitting.installed(ref, builder);
                ref.getStore().putComponent(ref, marker, new PlacedByInteractionComponent(builder));
                BlockEntities.markChanged(world, target.x(), target.y(), target.z());
            }
        }
        // A SPAWN observer can replace or remove a paid block. Never refund an issued case.
        return placed || charge != null && charge.settled;
    }

    /** Restore the reserve to the new holder before a SPAWN observer can charge, drain or
     * replace its battery. A later coordinate lookup might already find a different component. */
    public static final class PortableCharge extends HolderSystem<ChunkStore> {
        private final ComponentType<ChunkStore, Battery> type;

        public PortableCharge(ComponentType<ChunkStore, Battery> type) { this.type = type; }

        @Override public Query<ChunkStore> getQuery() { return type; }
        @Override public Set<Dependency<ChunkStore>> getDependencies() { return RootDependency.firstSet(); }

        @Override public void onEntityAdd(@Nonnull Holder<ChunkStore> holder, @Nonnull AddReason reason,
                                          @Nonnull Store<ChunkStore> store) {
            if (reason != AddReason.SPAWN || !INSTALL.isBound()) return;
            var install = INSTALL.get();
            var charge = install.charge;
            if (charge == null || charge.settled || store.getExternalData().getWorld() != install.world) return;
            var at = install.target;
            var state = holder.getComponent(BlockModule.BlockStateInfo.getComponentType());
            var pos = new Vector3i();
            if (state == null || state.getSectionRef() != Blocks.sectionRef(install.world, at.x(), at.y(), at.z())
                    || !state.fillWorldPos(store, pos) || !pos.equals(at.x(), at.y(), at.z())) return;
            var battery = holder.getComponent(type);
            var block = BlockType.getAssetMap().getAsset(Batteries.HIGH_CAPACITY);
            if (Blocks.type(install.world, at.x(), at.y(), at.z()) != block || battery == null
                    || battery == Blocks.template(block, type) || !battery.expandable() || battery.large()
                    || charge.amount > battery.portableCapacity() - battery.getAmount()) return;
            charge.settled = true;
            battery.setEnergy(battery.getAmount() + charge.amount);
            state.markNeedsSaving();
        }

        @Override public void onEntityRemoved(@Nonnull Holder<ChunkStore> holder, @Nonnull RemoveReason reason,
                                              @Nonnull Store<ChunkStore> store) {}
    }

    protected abstract void installed(T block, ItemStack stack, UUID builder);

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                              @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        if (reason != AddReason.SPAWN) return;
        var placement = take(ref, buffer, items);
        if (placement == null) return;
        var block = buffer.getComponent(ref, type);
        if (block == null) return;
        installed(block, placement.stack, placement.builder);
        var state = buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (state != null) state.markNeedsSaving();
    }

    /** Consume only the matching placement, since a native block and a Circuitry tracker
     * may both observe this addition. Never bind a copied block or an unrelated item. */
    @Nullable
    static Placement take(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, Set<String> items) {
        var world = buffer.getExternalData().getWorld();
        var pending = PENDING.get(world);
        var install = INSTALL.isBound() ? INSTALL.get() : null;
        if (pending == null && install == null) return null;
        var pos = BlockEntities.position(ref, buffer);
        if (pos == null) return null;
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        var entry = pending == null ? null : pending.get(key);
        ItemStack stack;
        UUID builder;
        if (install != null && install.world == world && install.target.pos() == key) {
            stack = install.stack;
            builder = install.builder;
        } else {
            if (entry == null || entry.tick != world.getTick() || !entry.paid.getAsBoolean()
                    || !pos.equals(entry.event.getTargetBlock()) || !entry.stack.equals(entry.event.getItemInHand())) return null;
            stack = entry.stack;
            builder = entry.builder;
        }
        if (!items.contains(stack.getItemId())) return null;
        if (pending != null) pending.remove(key);
        if (builder == null || StorageTransfer.moving(world, key)) return null;
        var asset = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        return asset != null && stack.getItemId().equals(asset.getId()) ? new Placement(key, stack, builder) : null;
    }

    private static final class Placements extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placements() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var pos = event.getTargetBlock();
            if (pos == null || FieldContacts.placing(event) || !event.getChunkGrid().isMainChunkGrid()) return;
            var world = store.getExternalData().getWorld();
            long key = BlockPos.pack(pos.x, pos.y, pos.z);
            var map = PENDING.get(world);
            if (map != null) map.remove(key);
            var stack = event.getItemInHand();
            if (event.isCancelled() || ItemStack.isEmpty(stack) || !WATCHED.contains(stack.getItemId())) return;
            if (!awake(world, pos.x, pos.y, pos.z)) {
                event.setCancelled(true);
                Blocks.resend(world, pos.x, pos.y, pos.z);
                return;
            }
            var user = chunk.getComponent(index, PlayerRef.getComponentType());
            if (user != null) PENDING.computeIfAbsent(world, w -> new HashMap<>())
                .put(key, new Pending(event, stack, user.getUuid(), world.getTick(), BlockDrops.payment(world, event, user)));
        }
    }
}
