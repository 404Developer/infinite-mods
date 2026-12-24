package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.circuitry.ui.StoragePage;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

/** Common hooks for portable storage. All transfers run on the owning world's thread. */
public final class IndustrialStorage {
    private static final Set<String> ITEMS = Set.of(PortableTank.SMALL, PortableTank.LARGE, CarryCase.ITEM,
        BulkStore.SMALL, BulkStore.LARGE);
    static ComponentType<ChunkStore, PortableTank> tanks;
    static ComponentType<ChunkStore, CarryCase> cases;
    static ComponentType<ChunkStore, BulkStore> bulk;

    private IndustrialStorage() {}

    public static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        tanks = registry.registerComponent(PortableTank.class, PortableTank.ID, PortableTank.CODEC);
        cases = registry.registerComponent(CarryCase.class, CarryCase.ID, CarryCase.CODEC);
        bulk = registry.registerComponent(BulkStore.class, BulkStore.ID, BulkStore.CODEC);
        FluidLookup.registerComponent(tanks);
        ItemLookup.registerComponent(cases);
        ItemLookup.registerComponent(bulk);
        CarriedComponent.register(PortableTank.SMALL, tanks);
        CarriedComponent.register(PortableTank.LARGE, tanks);
        BlockMotion.registerFitting(CarryCase.ITEM, (world, pos) -> {
            var box = CarryCase.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return box == null || box.viewed() ? null : CarriedComponent.capture(world, pos, cases, null);
        });
        CarriedComponent.register(BulkStore.SMALL, bulk);
        CarriedComponent.register(BulkStore.LARGE, bulk);
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register(StorageUse.ID, StorageUse.class, StorageUse.CODEC);
        interactions.register(TankPour.ID, TankPour.class, TankPour.CODEC);
        WrenchInteraction.register(StorageUse::wrench);
        Inspector.register(IndustrialStorage::inspect);
        for (String id : List.of(CarryCase.ITEM, BulkStore.SMALL, BulkStore.LARGE)) {
            SignalReadings.register(id, IndustrialStorage::reading);
        }
        StoragePage.setup();
    }

    public static void start(JavaPlugin plugin) {
        var placements = new StoragePlacement();
        plugin.getEntityStoreRegistry().registerSystem(placements);
        var registry = plugin.getChunkStoreRegistry();
        var reservoirs = new StorageTracker<>(tanks, PortableTank.CODEC, placements) {};
        var trays = new StorageTracker<>(cases, CarryCase.CODEC, placements) {};
        var stores = new StorageTracker<>(bulk, BulkStore.CODEC, placements) {};
        registry.registerSystem(reservoirs);
        registry.registerSystem(trays);
        registry.registerSystem(stores);
        WorldTicks.register(world -> {
            placements.expire(world);
            reservoirs.tick(world);
            trays.tick(world);
            stores.tick(world);
        });
    }

    public static boolean isStorage(@Nullable String id) {
        return id != null && ITEMS.contains(id);
    }

    @Nullable
    static <T extends StorageBlock<T>> T get(ComponentType<ChunkStore, T> type, World world, int x, int y, int z) {
        if (type == null || Blocks.sectionRef(world, x, y, z) == null) return null;
        T instance = BlockEntities.get(type, world, x, y, z);
        return instance == null || instance.detached ? null : instance;
    }

    @Nullable
    static StorageBlock<?> at(World world, int x, int y, int z) {
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (type == null) return null;
        return switch (type.getId()) {
            case PortableTank.SMALL, PortableTank.LARGE -> PortableTank.at(world, x, y, z);
            case CarryCase.ITEM -> CarryCase.at(world, x, y, z);
            case BulkStore.SMALL, BulkStore.LARGE -> BulkStore.at(world, x, y, z);
            default -> null;
        };
    }

    /** An item payload can never choose another block's capacity, kind or number of copies. */
    @Nullable
    static <T extends StorageBlock<T>> T read(ItemStack stack, Codec<T> codec) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1) return null;
        try {
            T saved = stack.getFromMetadataOrNull(StorageBlock.DATA, codec);
            if (saved == null || !saved.item().equals(stack.getItemId()) || !saved.validContents()) return null;
            return saved;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** The Placer accepts only complete, round-trippable storage items, including their labels and payloads. */
    public static boolean placeable(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !isStorage(stack.getItemId())) return false;
        if (!StorageBlock.hasData(stack)) return stack.equals(new ItemStack(stack.getItemId()));
        var saved = unpack(stack);
        return saved != null && stack.equals(saved.packed());
    }

    @Nullable
    private static StorageBlock<?> unpack(ItemStack stack) {
        return switch (stack.getItemId()) {
            case PortableTank.SMALL, PortableTank.LARGE -> read(stack, PortableTank.CODEC);
            case CarryCase.ITEM -> read(stack, CarryCase.CODEC);
            case BulkStore.SMALL, BulkStore.LARGE -> read(stack, BulkStore.CODEC);
            default -> null;
        };
    }

    private static final ScopedValue<Install> INSTALL = ScopedValue.newInstance();

    private static final class Install {
        final World world;
        final long target;
        final ItemStack stack;
        boolean accepted;

        Install(World world, long target, ItemStack stack) {
            this.world = world;
            this.target = target;
            this.stack = stack;
        }
    }

    /** The Placer has already debited the item. Hand it to exactly one newly created component. */
    static <T extends StorageBlock<T>> boolean install(World world, long target, T unit, Codec<T> codec) {
        if (!INSTALL.isBound()) return false;
        var request = INSTALL.get();
        if (request.world != world || request.target != target || request.accepted
                || !unit.item().equals(request.stack.getItemId()) || !unit.pristine()) return false;
        if (StorageBlock.hasData(request.stack)) {
            T saved = read(request.stack, codec);
            if (saved == null) return false;
            unit.copyFrom(saved);
        }
        request.accepted = true;
        return true;
    }

    public static boolean place(World world, int x, int y, int z, ItemStack stack) {
        if (!world.isInThread() || !placeable(stack) || Blocks.type(world, x, y, z) != BlockType.EMPTY) return false;
        long target = BlockPos.pack(x, y, z);
        var request = new Install(world, target, stack);
        boolean placed = ScopedValue.where(INSTALL, request).call(
            () -> Blocks.place(world, x, y, z, stack.getItemId(), Direction.UP));
        if (request.accepted) return true;
        // Never consume a packed item for a shell that did not take its contents.
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (placed && block != null && stack.getItemId().equals(block.getId())) {
            StorageTransfer.during(world, pos -> pos == target, () -> Blocks.place(world, x, y, z, "air", Direction.UP));
        }
        return false;
    }

    static boolean valid(ItemStack stack) {
        return unpack(stack) != null;
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        if (kind != SignalReadings.Kind.ITEMS) return null;
        var shelf = BulkStore.at(world, x, y, z);
        if (shelf != null) return new SignalReadings.Reading(kind, shelf.count(), shelf.capacity());
        var tray = CarryCase.at(world, x, y, z);
        return tray == null ? null : SignalReadings.inventory(tray.items());
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var storage = at(world, x, y, z);
        if (storage == null) return;
        lines.addAll(storage.describe().lines().toList());
        lines.add(storage.flowHint());
        switch (storage) {
            case PortableTank tank -> lines.add(switch (tank.valve()) {
                case BOTH -> "F with a full or empty canister transfers 1,000 mB";
                case EXPORT -> "F with an empty canister draws 1,000 mB";
                case IMPORT -> "F with a full canister adds 1,000 mB";
                case OFF -> "The seal also blocks canisters and held tanks";
            });
            case CarryCase tray -> lines.add("F opens both trays even while automation is sealed");
            case BulkStore store -> {
                lines.add("F deposits the held item or takes a stack with an empty hand");
                lines.add("Crouch + F toggles the type lock");
                lines.add("Crouch + Wrench toggles overflow to the inventory below");
                if (store.queued() > 0 && store.automation() != SideMode.OFF) {
                    lines.add(store.overflow() ? "Check the outlet below for space" : "Enable overflow or withdraw the surplus");
                }
            }
            default -> { }
        }
    }

    static void sound(World world, int x, int y, int z, String id) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_" + id, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .65, z + .5,
                world.getEntityStore().getStore());
        }
    }
}
