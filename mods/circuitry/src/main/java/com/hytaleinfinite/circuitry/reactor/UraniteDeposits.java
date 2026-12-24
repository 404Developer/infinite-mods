package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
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
import java.util.Set;
import java.util.SplittableRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A small lens of ore around a richer centre, only in newly generated underground rock. */
public final class UraniteDeposits {
    private static final Set<String> ROCKS = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Shale", "Rock_Slate", "Rock_Volcanic");
    private static ComponentType<ChunkStore, NewSection> fresh;

    private UraniteDeposits() {}

    static void setup(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        fresh = registry.registerComponent(NewSection.class, NewSection::new);
        registry.registerSystem(new DepositSystem());
        plugin.getEventRegistry().registerGlobal(EventPriority.EARLY, ChunkSectionPreLoadProcessEvent.class, event -> {
            if (!event.isNewlyGenerated()) return;
            var config = event.getWorld().getWorldConfig();
            var provider = config.getWorldGenProvider();
            if (provider == null || provider instanceof FlatWorldGenProvider || provider instanceof VoidWorldGenProvider
                    || provider instanceof CubicTestWorldGenProvider || provider instanceof DummyWorldGenProvider) return;
            var holder = event.getHolder();
            var blocks = holder.getComponent(BlockSection.getComponentType());
            if (blocks == null || blocks.isSolidAir()) return;
            var section = holder.getComponent(ChunkSection.getComponentType());
            if (section != null) {
                plant(config.getSeed(), section, blocks, holder.getComponent(FluidSection.getComponentType()),
                    holder.getComponent(BlockComponentSection.getComponentType()));
            } else if (holder.getComponent(fresh) == null) holder.addComponent(fresh, new NewSection());
        });
    }

    private static void plant(long seed, ChunkSection part, BlockSection blocks, @Nullable FluidSection fluids,
                              @Nullable BlockComponentSection entities) {
        if (generate(seed, part.getX(), part.getY(), part.getZ(), blocks, fluids, entities) != 0) part.markNeedsSaving();
    }

    public static int generate(long seed, int sx, int sy, int sz, BlockSection blocks,
                               @Nullable FluidSection fluids, @Nullable BlockComponentSection entities) {
        if (sy < 0 || sy > 2) return 0;
        var rng = new SplittableRandom(seed ^ 0xC3D40E6F647CD562L ^ (sx * 0x7A6BC1139B27651DL)
            ^ (sy * 0x9A388C7EC8930AB1L) ^ (sz * 0xF2745AB9D1DBB60DL));
        if (rng.nextInt(4) != 0) return 0;
        var assets = BlockType.getAssetMap();
        int crystal = assets.getIndexOrDefault("Circuitry_Uranite_Crystal", -1);
        int ore = assets.getIndexOrDefault("Circuitry_Uranium_Ore", -1);
        if (crystal <= BlockType.EMPTY_ID || ore <= BlockType.EMPTY_ID) return 0;
        int x = rng.nextInt(2, ChunkUtil.SIZE - 2), z = rng.nextInt(2, ChunkUtil.SIZE - 2);
        int y = rng.nextInt(sy == 0 ? 6 : 2, ChunkUtil.SIZE - 2);
        int total = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    int distance = dx * dx + 2 * dy * dy + dz * dz;
                    if (distance > 2 || distance == 2 && rng.nextBoolean()) continue;
                    int key = ChunkUtil.indexBlock(x + dx, y + dy, z + dz);
                    var type = assets.getAsset(blocks.get(key));
                    if (type == null || !ROCKS.contains(type.getId()) || blocks.getRotationIndex(key) != RotationTuple.NONE_INDEX
                            || blocks.getFiller(key) != FillerBlockUtil.NO_FILLER || fluids != null && fluids.getFluidId(key) != Fluid.EMPTY_ID
                            || entities != null && entities.hasBlockComponents(key)) continue;
                    int id = distance == 0 ? crystal : ore;
                    if (blocks.set(key, id, RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER)) total++;
                }
            }
        }
        return total;
    }

    /** Providers may acquire section coordinates after generation. Never save this marker for a later visit. */
    private static final class NewSection implements Component<ChunkStore> {
        @Override public NewSection clone() { return new NewSection(); }
    }

    private static final class DepositSystem extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(fresh, ChunkSection.getComponentType(), BlockSection.getComponentType());
        }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> changes) {
            if (changes.getComponent(ref, fresh) == null) return;
            plant(store.getExternalData().getWorld().getWorldConfig().getSeed(),
                changes.getComponent(ref, ChunkSection.getComponentType()), changes.getComponent(ref, BlockSection.getComponentType()),
                changes.getComponent(ref, FluidSection.getComponentType()), changes.getComponent(ref, BlockComponentSection.getComponentType()));
            changes.removeComponent(ref, fresh);
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> changes) {}
    }
}
