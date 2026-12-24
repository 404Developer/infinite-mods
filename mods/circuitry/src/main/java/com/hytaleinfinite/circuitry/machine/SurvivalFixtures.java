package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.states.CoopBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.portals.components.PortalDevice;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.meta.state.LaunchPad;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Placement evidence only. No change to the native farming clock, player interactions or item drops. */
final class SurvivalFixtures implements Component<ChunkStore> {
    static final String PORTAL = "Portal_Device", TRAP = "Tool_Fishing_Trap";
    private static final String LAUNCHPAD = "Launchpad";
    static final Set<String> FLOORED = Set.of(PORTAL, CoopFixtures.ID, LAUNCHPAD);
    static final Set<String> ITEMS;

    static {
        var items = new java.util.HashSet<>(FieldThorns.CACTI);
        items.addAll(FLOORED);
        items.addAll(FieldPlants.STARTS);
        items.add(TRAP);
        ITEMS = Set.copyOf(items);
    }
    private static final WorldCache<WeakHashMap<LaunchPad.LaunchPadSettingsPage, Set<Long>>> EDITORS = new WorldCache<>();

    // Every recoverable farm stage lasts at least 1,000 game seconds. Only allow a short
    // undo before any credited progress, even if native ticking was suspended.
    private static final Duration UNDO = Duration.ofSeconds(600);
    private static final BuilderCodec<SurvivalFixtures> CODEC = BuilderCodec.builder(SurvivalFixtures.class, SurvivalFixtures::new)
        .documentation("Original placement of a recoverable native device.")
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (f, id) -> f.builder = id, f -> f.builder).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (f, id) -> f.world = id, f -> f.world).add()
        .append(new KeyedCodec<>("Item", Codec.STRING), (f, item) -> f.item = item, f -> f.item).add()
        .append(new KeyedCodec<>("Site", Codec.LONG), (f, pos) -> f.site = pos, f -> f.site).add()
        .append(new KeyedCodec<>("Rotation", Codec.INTEGER), (f, rot) -> f.turn = rot, f -> f.turn).add()
        .append(new KeyedCodec<>("Started", Codec.INSTANT), (f, time) -> f.started = time, f -> f.started).add()
        .build();
    private static ComponentType<ChunkStore, SurvivalFixtures> type;
    private UUID builder, world;
    private String item;
    private long site;
    private int turn;
    @Nullable private Instant started;
    @Nullable private Component<ChunkStore> original;

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        type = registry.registerComponent(SurvivalFixtures.class, "CircuitryFixtureOrigin", CODEC);
        registry.registerSystem(new Placements());
        plugin.getEntityStoreRegistry().registerSystem(new LaunchpadEditors());
    }

    static boolean supported(BlockType block) {
        var data = block.getBlockEntity();
        if (block.isState() || data == null || data.getArchetype().count() != 1 || block.getGathering() == null) return false;
        if (CoopFixtures.ID.equals(block.getId())) return CoopFixtures.stock(block);
        if (LAUNCHPAD.equals(block.getId())) {
            var breaking = block.getGathering().getBreaking();
            return block.getFarming() == null && idle(data.getComponent(LaunchPad.getComponentType()))
                && breaking != null && breaking.getQuantity() <= 1 && breaking.getDropListId() == null
                && (breaking.getItemId() == null || LAUNCHPAD.equals(breaking.getItemId()));
        }
        if (PORTAL.equals(block.getId())) {
            var kind = ChunkStore.REGISTRY.getData().getComponentType("Portal");
            return kind != null && data.getComponent(kind) instanceof PortalDevice device
                && unused(device) && block.getFarming() == null;
        }
        var trap = data.getComponent(FarmingBlock.getComponentType());
        var farm = block.getFarming();
        var stages = farm == null || farm.getStages() == null ? null : farm.getStages().get("Default");
        return TRAP.equals(block.getId()) && FieldWork.single(block) && empty(trap, "Default") && trap.getLastTickGameTime() == null
            && stages != null && stages.length == 2 && stages[0].getDuration() != null
            && stages[0].getDuration().min >= 40_000 && "Default".equals(farm.getStartingStageSet())
            && block.getGathering().isSoft() && block.getGathering().getBreaking() == null
            && TRAP.equals(block.getGathering().getSoft().getItemId()) && block.getGathering().getSoft().getDropListId() == null;
    }

    private static boolean idle(@Nullable LaunchPad pad) {
        return pad != null && pad.getVelocityX() == 0 && pad.getVelocityY() == 0 && pad.getVelocityZ() == 0
            && !pad.isPlayersOnly();
    }

    /** The native page holds a private live block reference. Bind the actual page to its Use
     * target, never just the last position clicked by this player. */
    private static final class LaunchpadEditors extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        LaunchpadEditors() { super(UseBlockEvent.Pre.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return Player.getComponentType(); }

        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var world = store.getExternalData().getWorld();
            var at = event.getTargetBlock();
            if (event.isCancelled() || event.getInteractionType() != InteractionType.Use || event.getChunkGrid() != world.getChunkStore()
                    || at == null || event.getBlockType() == null || !LAUNCHPAD.equals(event.getBlockType().getId())
                    || Blocks.type(world, at.x, at.y, at.z) != event.getBlockType()) return;
            long site = Blocks.origin(world, at.x, at.y, at.z);
            var manager = chunk.getComponent(i, Player.getComponentType()).getPageManager();
            var before = manager.getCustomPage();
            world.execute(() -> {
                if (!event.isCancelled() && manager.getCustomPage() instanceof LaunchPad.LaunchPadSettingsPage page && page != before
                        && Blocks.origin(world, at.x, at.y, at.z) == site) {
                    // If two Uses arrive together, protect both possible targets until this page closes.
                    EDITORS.computeIfAbsent(world, w -> new WeakHashMap<>()).computeIfAbsent(page, p -> new HashSet<>()).add(site);
                }
            });
        }
    }

    private static boolean editingLaunchpad(World world, long site) {
        var actors = world.getEntityStore().getStore();
        for (var user : world.getPlayerRefs()) {
            var actor = user.getReference();
            if (actor == null || !actor.isValid() || actor.getStore() != actors) continue;
            var player = actors.getComponent(actor, Player.getComponentType());
            if (player != null && player.getPageManager().getCustomPage() instanceof LaunchPad.LaunchPadSettingsPage page) {
                // A page opened outside a native Use has no reliable target. Wait for it to close.
                var editors = EDITORS.get(world);
                var sites = editors == null ? null : editors.get(page);
                if (sites == null || sites.contains(site)) return true;
            }
        }
        return false;
    }

    private static boolean unused(@Nullable PortalDevice device) {
        // Even opening the native page sets a base key. A destination UUID can outlive the loaded world.
        return device != null && device.getConfig() != null && device.getBaseBlockTypeKey() == null
            && device.getDestinationWorldUuid() == null && !device.isLoadingWorld();
    }

    private static boolean empty(@Nullable FarmingBlock trap, String firstSet) {
        return trap != null && firstSet != null && firstSet.equals(trap.getCurrentStageSet()) && trap.getGeneration() == 0
            && trap.getExecutions() == 0 && trap.getGrowthProgress() == 0 && trap.getSpreadRate() == 1
            && trap.getPreviousBlockType() == null;
    }

    private static Instant clock(World world) {
        return world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
    }

    /** Only a direct planting carries an origin stamp. Packet crops keep their native component layout. */
    static boolean canGrow(World world, FieldWork.Cell at, @Nullable UUID owner) {
        var ref = at.source();
        if (ref == null || !ref.isValid()) return false;
        var store = ref.getStore();
        var tag = store.getComponent(ref, type);
        if (tag == null) return true;
        return owner != null && owner.equals(tag.builder) && at.ownerAllows(owner)
            && tag.site == at.pos() && tag.turn == at.rotation().index()
            && world.getWorldConfig().getUuid().equals(tag.world)
            && Blocks.withoutState(at.block()).getId().equals(tag.item) && FieldPlants.STARTS.contains(tag.item)
            && tag.started != null && tag.original != null && tag.original == store.getComponent(ref, FarmingBlock.getComponentType());
    }

    static boolean stamped(Ref<ChunkStore> ref) {
        return ref.getStore().getComponent(ref, type) != null;
    }

    static boolean removable(World world, FieldWork.Cell at, Ref<ChunkStore> ref, @Nullable UUID owner) {
        var store = ref.getStore();
        var tag = store.getComponent(ref, type);
        if (tag == null || owner == null || !owner.equals(tag.builder) || tag.site != at.pos() || at.fluid() != null
                || !world.getWorldConfig().getUuid().equals(tag.world) || tag.turn != at.rotation().index()) return false;
        if (!at.block().getId().equals(tag.item)) return false;
        if (LAUNCHPAD.equals(tag.item)) {
            var pad = store.getComponent(ref, LaunchPad.getComponentType());
            return tag.started == null && tag.original == pad && idle(pad) && !editingLaunchpad(world, tag.site)
                && Blocks.rotate(at.rotation(), 0, 1, 0).y == 1
                && MachineFixtures.empty(world, at, ref, owner, false);
        }
        if (CoopFixtures.ID.equals(tag.item)) {
            // Compare both resident records and all five produce slots, even before the first egg.
            return tag.started == null && tag.original == store.getComponent(ref, CoopBlock.getComponentType())
                && MachineFixtures.empty(world, at, ref, owner, false)
                && CoopFixtures.clear(world, at, at.block(), owner);
        }
        if (PORTAL.equals(tag.item)) {
            var device = store.getComponent(ref, PortalDevice.getComponentType());
            return tag.started == null && tag.original == device && unused(device)
                && MachineFixtures.pristine(world, at, ref, owner, false, false);
        }
        var trap = store.getComponent(ref, FarmingBlock.getComponentType());
        var farm = at.block().getFarming();
        if (tag.original != trap || farm == null || !empty(trap, farm.getStartingStageSet())
                || tag.started == null || !tag.started.equals(trap.getLastTickGameTime())) return false;
        var elapsed = Duration.between(tag.started, clock(world));
        return !elapsed.isNegative() && elapsed.compareTo(UNDO) < 0;
    }

    @Nullable
    private Component<ChunkStore> device(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer) {
        var name = switch (item) {
            case PORTAL -> "Portal";
            case LAUNCHPAD -> "LaunchPad";
            case TRAP -> "FarmingBlock";
            case CoopFixtures.ID -> "Coop";
            case null -> null;
            default -> FieldThorns.CACTI.contains(item) || FieldPlants.STARTS.contains(item) ? "FarmingBlock" : null;
        };
        var kind = name == null ? null : ChunkStore.REGISTRY.getData().getComponentType(name);
        return kind == null ? null : buffer.getComponent(ref, kind);
    }

    /** BlockStateInfo is available even on servers where the optional Portal module is disabled. */
    private static final class Placements extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }

        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {
            if (reason == AddReason.LOAD) {
                var tag = buffer.getComponent(ref, type);
                if (tag != null) tag.original = tag.device(ref, buffer);
                return;
            }
            if (reason != AddReason.SPAWN) return;
            var placed = PlacedBlockTracker.take(ref, buffer, ITEMS);
            if (placed == null || buffer.getComponent(ref, type) != null) return;
            var stack = placed.stack();
            if (!stack.equals(new ItemStack(stack.getItemId(), stack.getQuantity()))) return;
            var world = buffer.getExternalData().getWorld();
            var tag = new SurvivalFixtures();
            tag.builder = placed.builder();
            tag.site = placed.site();
            tag.world = world.getWorldConfig().getUuid();
            tag.turn = Blocks.rotation(world, BlockPos.x(tag.site), BlockPos.y(tag.site), BlockPos.z(tag.site)).index();
            tag.item = stack.getItemId();
            tag.original = tag.device(ref, buffer);
            if (tag.original instanceof FarmingBlock) tag.started = clock(world);
            if (tag.original == null) return;
            buffer.addComponent(ref, type, tag);
            buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                              CommandBuffer<ChunkStore> buffer) {}
    }

    @Override public SurvivalFixtures clone() { return new SurvivalFixtures(); }

    @Override public SurvivalFixtures cloneSerializable() {
        var copy = new SurvivalFixtures();
        copy.builder = builder;
        copy.item = item;
        copy.world = world;
        copy.site = site;
        copy.turn = turn;
        copy.started = started;
        return copy;
    }
}
