package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.events.ChunkSectionPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.CubicTestWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.DummyWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.FlatWorldGenProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Positive proof of natural terrain. Only a newly generated section gets a survey. It can lose
 * cells as players build but never gain them. A separate permission covers an owner's marked pit.
 */
public final class QuarryGround implements Component<ChunkStore> {
    private static final Set<String> ROCK = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Slate", "Rock_Shale",
        "Rock_Sandstone", "Rock_Marble", "Rock_Calcite", "Rock_Chalk", "Rock_Lime", "Rock_Volcanic", "Rock_Quartzite");
    private static final Set<String> SOIL = Set.of("Soil_Dirt", "Soil_Grass", "Soil_Sand", "Soil_Gravel", "Soil_Clay");
    private static final Set<String> COBBLE = Set.of("Rock_Stone_Cobble", "Rock_Basalt_Cobble", "Rock_Slate_Cobble",
        "Rock_Shale_Cobble", "Rock_Sandstone_Cobble", "Rock_Marble_Cobble", "Rock_Calcite_Cobble", "Rock_Chalk_Cobble",
        "Rock_Lime_Cobble", "Rock_Volcanic_Cobble", "Rock_Quartzite_Cobble", "Rock_Sandstone_Red_Cobble",
        "Rock_Sandstone_White_Cobble", "Rock_Aqua_Cobble", "Rock_Ledge_Cobble", "Rock_Magma_Cooled_Cobble", "Rock_Peach_Cobble");
    // World-thread access inside each world. Unloading a controller or world must not keep it alive.
    private static final Map<World, Set<QuarryPlan>> CUTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ScopedValue<BreakCheck> CHECK = ScopedValue.newInstance();
    private static ComponentType<ChunkStore, QuarryGround> type;

    public static final BuilderCodec<QuarryGround> CODEC = BuilderCodec.builder(QuarryGround.class, QuarryGround::new)
        .documentation("Remaining untouched soil and stone in a naturally generated section.")
        .append(new KeyedCodec<>("Ground", Codec.LONG_ARRAY), (g, v) -> {
            if (v.length <= ChunkUtil.SIZE_BLOCKS / Long.SIZE) {
                g.cells = BitSet.valueOf(v);
            }
        }, g -> g.cells.toLongArray())
        .documentation("One bit per eligible natural block.").add()
        .build();

    private BitSet cells = new BitSet();
    private boolean pending; // Never saved. Only the generator can issue this one-use flag.

    public static ComponentType<ChunkStore, QuarryGround> getComponentType() { return type; }

    public static boolean terrain(String id) { return id != null && (ROCK.contains(id) || SOIL.contains(id)); }

    static boolean cover(String id) { return id != null && (terrain(id) || COBBLE.contains(id)); }

    static void watch(World world, QuarryPlan plan) {
        if (!plan.approved.isEmpty()) {
            CUTS.computeIfAbsent(world, w -> Collections.newSetFromMap(new WeakHashMap<>())).add(plan);
        }
    }

    static void stop(World world, QuarryPlan plan) {
        plan.cutting = false;
        plan.approved.clear();
        plan.approved.trim();
        var active = CUTS.get(world);
        if (active != null) active.remove(plan);
    }

    @Override
    public QuarryGround clone() {
        var copy = new QuarryGround();
        copy.cells = (BitSet) cells.clone();
        copy.pending = pending;
        return copy;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(QuarryGround.class, "CircuitryQuarryGround", CODEC);
        plugin.getEventRegistry().registerGlobal(ChunkSectionPreLoadProcessEvent.class, QuarryGround::fresh);
        plugin.getChunkStoreRegistry().registerSystem(new FirstLoad());
        plugin.getEntityStoreRegistry().registerSystem(new QuarryPlacement());
        Blocks.onReplaced(QuarryGround::protect);
    }

    private static void fresh(ChunkSectionPreLoadProcessEvent event) {
        if (!event.isNewlyGenerated()) {
            return;
        }
        var config = event.getWorld().getWorldConfig();
        var provider = config.getWorldGenProvider();
        if (provider == null || provider instanceof FlatWorldGenProvider || provider instanceof VoidWorldGenProvider
                || provider instanceof DummyWorldGenProvider || provider instanceof CubicTestWorldGenProvider) {
            return;
        }
        var holder = event.getHolder();
        var blocks = holder.getComponent(BlockSection.getComponentType());
        if (blocks == null || blocks.isSolidAir() || holder.getComponent(type) != null) {
            return;
        }
        var ground = new QuarryGround();
        var section = holder.getComponent(ChunkSection.getComponentType());
        if (section == null) {
            // Some providers attach coordinates when the section enters the chunk store.
            ground.pending = true;
        } else {
            ground.survey(config.getSeed(), section, blocks, holder.getComponent(FluidSection.getComponentType()),
                holder.getComponent(BlockComponentSection.getComponentType()));
            if (ground.cells.isEmpty()) {
                return;
            }
        }
        holder.addComponent(type, ground);
    }

    private void survey(long seed, ChunkSection section, BlockSection blocks, @Nullable FluidSection fluids,
                        @Nullable BlockComponentSection components) {
        pending = false;
        var profile = profile(seed, section.getX(), section.getY(), section.getZ(), blocks, fluids, components);
        cells = profile.ground();
        var assets = BlockType.getAssetMap();
        for (var cell : profile.deposits()) {
            int id = assets.getIndexOrDefault(cell.id(), -1);
            if (id > BlockType.EMPTY_ID && blocks.set(cell.index(), id, RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER)) {
                cells.clear(cell.index());
            }
        }
        if (!cells.isEmpty() || !profile.deposits().isEmpty()) {
            section.markNeedsSaving();
        }
    }

    public record Profile(BitSet ground, List<OreGeneration.Cell> deposits) {}

    /** A detached preview of the generator's decisions. Does not modify the input section. */
    public static Profile profile(long seed, int sx, int sy, int sz, BlockSection blocks,
                                  @Nullable FluidSection fluids, @Nullable BlockComponentSection components) {
        var hosts = new IntOpenHashSet();
        var terrain = new IntOpenHashSet();
        var assets = BlockType.getAssetMap();
        for (var it = blocks.values().iterator(); it.hasNext();) {
            int id = it.nextInt();
            var block = assets.getAsset(id);
            if (block != null && terrain(block.getId()) && !block.isState() && block.getBlockEntity() == null) {
                terrain.add(id);
                if (ROCK.contains(block.getId())) {
                    hosts.add(id);
                }
            }
        }
        if (terrain.isEmpty()) {
            return new Profile(new BitSet(), List.of());
        }
        long[] mask = new long[ChunkUtil.SIZE_BLOCKS / Long.SIZE];
        blocks.mask(terrain::contains, mask);
        var cells = BitSet.valueOf(mask);
        for (int i = cells.nextSetBit(0); i >= 0; i = cells.nextSetBit(i + 1)) {
            if (blocks.getFiller(i) != FillerBlockUtil.NO_FILLER || blocks.getRotationIndex(i) != RotationTuple.NONE_INDEX
                    || fluids != null && fluids.getFluidId(i) != Fluid.EMPTY_ID
                    || components != null && components.hasBlockComponents(i)) {
                cells.clear(i);
            }
        }
        return new Profile(cells, hosts.isEmpty() ? List.of() : OreGeneration.plan(seed, sx, sy, sz,
            i -> cells.get(i) && hosts.contains(blocks.get(i))));
    }

    public static boolean natural(World world, long pos) {
        return visit(world, pos, false);
    }

    private static final class BreakCheck {
        final World world;
        final long pos;
        boolean notified;

        BreakCheck(World world, long pos) {
            this.world = world;
            this.pos = pos;
        }
    }

    /**
     * BlockBreaks reports an accepted permission event as a replacement before we have actually
     * removed the block. Defer that one notice until the final checks have read the original proof.
     * A second change at this cell or a change elsewhere still revokes permission immediately.
     */
    static boolean checkBreak(World world, long pos, Runnable permission, BooleanSupplier commit) {
        if (CHECK.isBound()) return false;
        var check = new BreakCheck(world, pos);
        try {
            ScopedValue.where(CHECK, check).run(permission);
            return commit.getAsBoolean();
        } finally {
            if (check.notified) protect(world, pos);
        }
    }

    static void protect(World world, long pos) {
        if (CHECK.isBound()) {
            var check = CHECK.get();
            if (check.world == world && check.pos == pos && !check.notified) {
                check.notified = true;
                return;
            }
        }
        // A replacement, even the same type of cobble, was never part of the confirmed cover.
        var active = CUTS.get(world);
        if (active != null) {
            for (var plan : active) plan.approved.remove(pos);
        }
        visit(world, pos, true);
    }

    private static boolean visit(World world, long pos, boolean remove) {
        if (type == null) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) {
            return false;
        }
        var store = world.getChunkStore().getStore();
        var survey = store.getComponent(ref, type);
        int i = ChunkUtil.indexBlock(x, y, z);
        if (survey == null || !survey.cells.get(i)) {
            return false;
        }
        if (remove) {
            survey.cells.clear(i);
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            if (section != null) {
                section.markNeedsSaving();
            }
        }
        return true;
    }

    private static final class FirstLoad extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(type, ChunkSection.getComponentType(), BlockSection.getComponentType());
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                                  @Nonnull CommandBuffer<ChunkStore> buffer) {
            var ground = buffer.getComponent(ref, type);
            if (ground != null && ground.pending) {
                ground.survey(store.getExternalData().getWorld().getWorldConfig().getSeed(),
                    buffer.getComponent(ref, ChunkSection.getComponentType()), buffer.getComponent(ref, BlockSection.getComponentType()),
                    buffer.getComponent(ref, FluidSection.getComponentType()), buffer.getComponent(ref, BlockComponentSection.getComponentType()));
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                                   @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }
}
