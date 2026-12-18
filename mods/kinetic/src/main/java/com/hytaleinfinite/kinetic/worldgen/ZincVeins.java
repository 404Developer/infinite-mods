package com.hytaleinfinite.kinetic.worldgen;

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
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.SplittableRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Replace small connected patches of plain rock while a new terrain section is still being prepared. */
public final class ZincVeins {
    private ZincVeins() {}

    private static final int SIZE = ChunkUtil.SIZE;
    private static final String[] HOSTS = {"Stone", "Basalt", "Slate", "Shale", "Calcite", "Lime", "Sandstone", "Volcanic"};
    private static ComponentType<ChunkStore, Pending> pending;

    public static void setup(JavaPlugin plugin) {
        pending = plugin.getChunkStoreRegistry().registerComponent(Pending.class, Pending::new);
        plugin.getEventRegistry().registerGlobal(com.hypixel.hytale.event.EventPriority.EARLY,
            ChunkSectionPreLoadProcessEvent.class, ZincVeins::fresh);
        plugin.getChunkStoreRegistry().registerSystem(new FirstLoad());
    }

    public static void fresh(ChunkSectionPreLoadProcessEvent event) {
        if (!event.isNewlyGenerated() || KineticSettings.current().zincVeins() == 0) return;
        var config = event.getWorld().getWorldConfig();
        var provider = config.getWorldGenProvider();
        if (provider == null || provider instanceof FlatWorldGenProvider || provider instanceof VoidWorldGenProvider
                || provider instanceof DummyWorldGenProvider || provider instanceof CubicTestWorldGenProvider) return;
        var holder = event.getHolder();
        var blocks = holder.getComponent(BlockSection.getComponentType());
        if (blocks == null || blocks.isSolidAir()) return;
        var section = holder.getComponent(ChunkSection.getComponentType());
        if (section != null) {
            populate(config.getSeed(), section, blocks, holder.getComponent(FluidSection.getComponentType()),
                holder.getComponent(BlockComponentSection.getComponentType()));
        } else if (holder.getComponent(pending) == null) {
            // Some providers assign coordinates only when inserting a section into the store.
            holder.addComponent(pending, new Pending());
        }
    }

    private static void populate(long seed, ChunkSection section, BlockSection blocks,
                                 @Nullable FluidSection fluids, @Nullable BlockComponentSection components) {
        if (generate(seed, section.getX(), section.getY(), section.getZ(), blocks, fluids, components,
                KineticSettings.current()) > 0) {
            section.markNeedsSaving();
        }
    }

    /** Section coordinates, inclusive world heights. Independent of the order in which neighbours generate. */
    public static int generate(long seed, int sx, int sy, int sz, BlockSection blocks,
                               @Nullable FluidSection fluids, @Nullable BlockComponentSection components,
                               KineticSettings settings) {
        if (sy < 0 || sy > settings.zincMaxHeight() / SIZE) return 0;
        int low = Math.max(0, settings.zincMinHeight() - sy * SIZE);
        int high = Math.min(SIZE - 1, settings.zincMaxHeight() - sy * SIZE);
        if (low > high || settings.zincVeins() == 0) return 0;

        var assets = BlockType.getAssetMap();
        int[] hosts = new int[HOSTS.length], ores = new int[HOSTS.length];
        for (int i = 0; i < HOSTS.length; i++) {
            hosts[i] = assets.getIndexOrDefault("Rock_" + HOSTS[i], -1);
            ores[i] = assets.getIndexOrDefault("Kinetic_Zinc_Ore_" + HOSTS[i], -1);
        }
        var random = new SplittableRandom(seed ^ 0xC0F1AB77EB8853B1L ^ sx * 0x8CB92BA72F3D8DD7L
            ^ sy * 0xDB4F0B9175AE2165L ^ sz * 0xBBE0563303A4615FL);
        int[] cells = new int[settings.zincClusterSize()];
        int total = 0;
        for (int vein = 0; vein < settings.zincVeins(); vein++) {
            int count = 0;
            int size = random.nextInt(1 + cells.length / 2, cells.length + 1);
            for (int attempt = 0; attempt < 12 && count == 0; attempt++) {
                int index = ChunkUtil.indexBlock(random.nextInt(SIZE), random.nextInt(low, high + 1), random.nextInt(SIZE));
                if (place(blocks, fluids, components, hosts, ores, index)) cells[count++] = index;
            }
            for (int attempt = 0; count > 0 && count < size && attempt < size * 5; attempt++) {
                int from = cells[random.nextInt(count)];
                int x = ChunkUtil.xFromIndex(from), y = ChunkUtil.yFromIndex(from), z = ChunkUtil.zFromIndex(from);
                switch (random.nextInt(6)) {
                    case 0 -> x++;
                    case 1 -> x--;
                    case 2 -> y++;
                    case 3 -> y--;
                    case 4 -> z++;
                    default -> z--;
                }
                if (x < 0 || x >= SIZE || z < 0 || z >= SIZE || y < low || y > high) continue;
                int index = ChunkUtil.indexBlock(x, y, z);
                if (place(blocks, fluids, components, hosts, ores, index)) cells[count++] = index;
            }
            total += count;
        }
        return total;
    }

    private static boolean place(BlockSection blocks, @Nullable FluidSection fluids,
                                 @Nullable BlockComponentSection components, int[] hosts, int[] ores, int index) {
        int rock = blocks.get(index);
        if (rock <= BlockType.EMPTY_ID || blocks.getRotationIndex(index) != RotationTuple.NONE_INDEX
                || blocks.getFiller(index) != FillerBlockUtil.NO_FILLER
                || fluids != null && fluids.getFluidId(index) != Fluid.EMPTY_ID
                || components != null && components.hasBlockComponents(index)) return false;
        for (int i = 0; i < hosts.length; i++) {
            if (rock == hosts[i] && ores[i] > BlockType.EMPTY_ID) {
                return blocks.set(index, ores[i], RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER);
            }
        }
        return false;
    }

    /** Ephemeral tag. Never serialize a request to edit terrain on a later load. */
    private static final class Pending implements Component<ChunkStore> {
        @Override public Pending clone() { return new Pending(); }
    }

    private static final class FirstLoad extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(pending, ChunkSection.getComponentType(), BlockSection.getComponentType());
        }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            if (buffer.getComponent(ref, pending) == null) return;
            populate(store.getExternalData().getWorld().getWorldConfig().getSeed(),
                buffer.getComponent(ref, ChunkSection.getComponentType()), buffer.getComponent(ref, BlockSection.getComponentType()),
                buffer.getComponent(ref, FluidSection.getComponentType()), buffer.getComponent(ref, BlockComponentSection.getComponentType()));
            buffer.removeComponent(ref, pending);
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }
}
