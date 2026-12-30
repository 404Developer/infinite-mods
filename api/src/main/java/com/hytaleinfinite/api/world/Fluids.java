package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.system.StoreSystem;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.component.ChunkSavingSystems;
import com.hypixel.hytale.server.core.universe.world.storage.component.SectionSavingSystem;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Fluids, which a chunk keeps beside its blocks: a fluid and a level for each block. Water comes as
 * two fluids: still {@code Water_Source}, which never flows, and flowing {@code Water}, from level
 * 8 where it falls down to 1 at its thinnest. Call these on the world's thread; they return null,
 * 0 or false where the chunk isn't loaded.
 */
public final class Fluids {
    /** How high a source stands next to flowing water: above any level water spreads at. */
    private static final int SOURCE_HEIGHT = 9;

    private static ResourceType<ChunkStore, Leaving> leaving;

    private Fluids() {}

    public static void setup(@Nonnull JavaPlugin plugin) {
        leaving = plugin.getChunkStoreRegistry().registerResource(Leaving.class, Leaving::new);
        plugin.getChunkStoreRegistry().registerSystem(new Leave());
        plugin.getChunkStoreRegistry().registerSystem(new LeaveLast());
    }

    /** Cells that have been drained, but whose section still holds the fluid until the game has saved it. */
    private static final class Leaving implements Resource<ChunkStore> {
        private final LongOpenHashSet cells = new LongOpenHashSet();
        @Override public Leaving clone() { return new Leaving(); }
    }

    /** One save can follow another at once. This gets in between them. */
    private static final class Leave extends TickingSystem<ChunkStore> {
        @Override public Set<Dependency<ChunkStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.BEFORE, SectionSavingSystem.class));
        }

        @Override public void tick(float dt, int index, @Nonnull Store<ChunkStore> store) {
            var cells = store.getResource(leaving).cells;
            if (cells.isEmpty()) return;
            World world = store.getExternalData().getWorld();
            // One that is saving or unloaded still has its turn to come.
            for (long cell : cells.toLongArray()) set(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell), null, 0);
        }
    }

    /** A world that stops has no next step, so whatever still waits leaves just before the game saves for the last time. */
    private static final class LeaveLast extends StoreSystem<ChunkStore> {
        /** Systems go in reverse when a world stops. */
        @Override public Set<Dependency<ChunkStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, ChunkSavingSystems.WorldRemoved.class));
        }

        @Override public void onSystemAddedToStore(@Nonnull Store<ChunkStore> store) {}

        @Override public void onSystemRemovedFromStore(@Nonnull Store<ChunkStore> store) {
            var cells = store.getResource(leaving).cells;
            if (cells.isEmpty()) return;
            store.getResource(ChunkStore.SAVE_RESOURCE).waitForSavingChunks().handle((saved, failure) -> null).join();
            World world = store.getExternalData().getWorld();
            for (long cell : cells.toLongArray()) {
                int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
                var ref = Blocks.sectionRef(world, x, y, z);
                if (ref == null) continue;
                // Its save is over, but the world only hears of that after the last one, which would pass this section over.
                store.getComponent(ref, ChunkSection.getComponentType()).setSaving(false);
                set(world, x, y, z, null, 0);
            }
        }
    }

    private static LongOpenHashSet leaving(World world) {
        return world.getChunkStore().getStore().getResource(leaving).cells;
    }

    /** Whether a cell has been drained while its section still holds the fluid. */
    static boolean drained(@Nonnull World world, long pos) {
        return leaving(world).contains(pos);
    }

    @Nullable
    private static FluidSection section(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> ref = Blocks.sectionRef(world, x, y, z);
        return ref == null ? null : world.getChunkStore().getStore().getComponent(ref, FluidSection.getComponentType());
    }

    /** The fluid in the block, or null if there's none. */
    @Nullable
    public static Fluid fluid(@Nonnull World world, int x, int y, int z) {
        FluidSection section = section(world, x, y, z);
        if (section == null) {
            return null;
        }
        int id = section.getFluidId(x, y, z);
        return id == Fluid.EMPTY_ID || drained(world, BlockPos.pack(x, y, z)) ? null : Fluid.getAssetMap().getAsset(id);
    }

    /** How full the block is of its fluid: 0 when it has none. */
    public static int level(@Nonnull World world, int x, int y, int z) {
        FluidSection section = section(world, x, y, z);
        return section == null || section.getFluidId(x, y, z) == Fluid.EMPTY_ID || drained(world, BlockPos.pack(x, y, z))
            ? 0 : section.getFluidLevel(x, y, z);
    }

    /** Whether the fluid is water, still or flowing. */
    public static boolean isWater(@Nullable Fluid fluid) {
        return fluid != null && fluid.getId() != null && fluid.getId().startsWith("Water");
    }

    /** Whether the fluid is a source, which stays where it is and never flows. */
    public static boolean isSource(@Nullable Fluid fluid) {
        return WorldLiquids.source(fluid);
    }

    /** Preview the same palette guard as set before taking a bucket from a remote tank.
     * Callers still check the target, permissions and the return value of set on commit. */
    public static boolean writeReady(@Nonnull World world, int x, int y, int z, @Nullable String fluidId) {
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return false;
        var store = world.getChunkStore().getStore();
        var section = store.getComponent(ref, FluidSection.getComponentType());
        int id = fluidId == null ? Fluid.EMPTY_ID : Fluid.getAssetMap().getIndex(fluidId);
        if (section == null || id == Integer.MIN_VALUE) return false;
        if (!spreading(id) && !spreading(section.getFluidId(x, y, z))) return true;
        var chunk = store.getComponent(ref, ChunkSection.getComponentType());
        return chunk != null && !chunk.isSaving();
    }

    /**
     * Fills the block with a fluid (by its id, like {@code "Water"}) at a level, or empties it if
     * the id is null or the level is 0. A spreading fluid wakes its neighbours. Returns false when
     * a section cannot accept the change, including while a spreading fluid's palette is saving.
     * What {@link #drain} took can always go back.
     */
    public static boolean set(@Nonnull World world, int x, int y, int z, @Nullable String fluidId, int level) {
        Ref<ChunkStore> ref = Blocks.sectionRef(world, x, y, z);
        FluidSection section = ref == null ? null : world.getChunkStore().getStore().getComponent(ref, FluidSection.getComponentType());
        if (section == null) {
            return false;
        }
        int id = Fluid.EMPTY_ID;
        if (fluidId != null && level > 0) {
            id = Fluid.getAssetMap().getIndex(fluidId);
            if (id == Integer.MIN_VALUE || Fluid.getAssetMap().getAsset(id) == null) {
                return false;
            }
        }
        int before = section.getFluidId(x, y, z);
        ChunkSection chunk = world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
        boolean active = spreading(before) || spreading(id);
        var drained = leaving(world);
        long pos = BlockPos.pack(x, y, z);
        boolean same = id == before && (id == Fluid.EMPTY_ID || level == section.getFluidLevel(x, y, z));
        // The asynchronous saver sizes the live fluid palette before acquiring its read lock.
        // Changing the set of IDs during that window can corrupt the snapshot. Let the bucket
        // stay with its owner or the current retry after the section is available again.
        if (active && (chunk == null || chunk.isSaving()) && !(same && drained.contains(pos))) return false;
        boolean changed = !same && section.setFluid(x, y, z, id, (byte) (id == Fluid.EMPTY_ID ? 0 : level));
        // Poured back, it's the same fluid to the section, but news to everything beside it.
        boolean back = drained.remove(pos) && id != Fluid.EMPTY_ID;
        if (active && (changed || back)) stir(world, x, y, z);
        if (chunk != null) {
            chunk.markNeedsSaving();
        }
        return true;
    }

    /**
     * Empties the block now, for an owner whose timing may not depend on when the game saves. While
     * the section is being saved the fluid already counts as gone, and leaves it right after.
     */
    public static boolean drain(@Nonnull World world, int x, int y, int z) {
        if (set(world, x, y, z, null, 0)) return true;
        if (section(world, x, y, z) == null) return false;
        if (leaving(world).add(BlockPos.pack(x, y, z))) stir(world, x, y, z);
        return true;
    }

    private static void stir(World world, int x, int y, int z) {
        wake(world, x, y, z);
        for (Direction d : Direction.ALL) wake(world, x + d.dx, y + d.dy, z + d.dz);
    }

    /** Only supported ordinary water between two renewable horizontal neighbours is inexhaustible. */
    public static boolean renewableWater(@Nonnull World world, int x, int y, int z) {
        var fluid = fluid(world, x, y, z);
        if (fluid == null || !"Water_Source".equals(fluid.getId())) return false;
        int below = y - 1;
        var base = fluid(world, x, below, z);
        if (base == null) {
            var floor = Blocks.type(world, x, below, z);
            if (floor == null || floor.getMaterial() != BlockMaterial.Solid) return false;
        } else if (!"Water_Source".equals(base.getId())) return false;
        int neighbours = 0;
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) continue;
            var side = fluid(world, x + d.dx, y, z + d.dz);
            if (side != null && "Water_Source".equals(side.getId()) && ++neighbours == 2) return true;
        }
        return false;
    }

    private static boolean spreading(int id) {
        Fluid f = id == Fluid.EMPTY_ID ? null : Fluid.getAssetMap().getAsset(id);
        return f != null && f.getTicker() instanceof WorldLiquids.Spreading;
    }

    private static void wake(World world, int x, int y, int z) {
        Fluid f = fluid(world, x, y, z);
        if (f == null || !(f.getTicker() instanceof WorldLiquids.Spreading)) return;
        var blocks = Blocks.section(world, x, y, z);
        if (blocks != null) blocks.setTicking(x, y, z, true);
    }

    /**
     * Direction of flow in whole units. Steam currents rise. Falling liquids point down where more
     * of the same liquid stands above them. A surface current points from higher to lower pressure.
     * Sources, still pools and empty blocks give zero.
     */
    @Nonnull
    public static Vector3i flow(@Nonnull World world, int x, int y, int z) {
        Vector3i flow = new Vector3i();
        Fluid fluid = fluid(world, x, y, z);
        if (fluid == null || isSource(fluid)) {
            return flow;
        }
        if (fluid.getTicker() instanceof WorldLiquids.Spreading motion && motion.rises(fluid)) {
            return flow.set(0, 1, 0);
        }
        if (sameKind(fluid, fluid(world, x, y + 1, z))) {
            return flow.set(0, -1, 0);
        }
        int here = level(world, x, y, z);
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) {
                continue;
            }
            int nx = x + d.dx;
            int nz = z + d.dz;
            Fluid next = fluid(world, nx, y, nz);
            int there;
            if (sameKind(fluid, next)) {
                there = isSource(next) ? SOURCE_HEIGHT : level(world, nx, y, nz);
            } else if (next == null && !isSolid(world, nx, y, nz)) {
                there = 0;
            } else {
                continue; // a wall, or another fluid
            }
            flow.add(d.dx * (here - there), 0, d.dz * (here - there));
        }
        return flow;
    }

    private static boolean sameKind(@Nonnull Fluid fluid, @Nullable Fluid other) {
        if (other == null) {
            return false;
        }
        return base(fluid).equals(base(other));
    }

    /** The fluid's name without its kind: "Water" for Water, Water_Source and Water_Finite. */
    private static String base(Fluid fluid) {
        String kind = WorldLiquids.liquid(fluid);
        return kind.isEmpty() ? fluid.getId() : kind;
    }

    private static boolean isSolid(@Nonnull World world, int x, int y, int z) {
        BlockType type = Blocks.type(world, x, y, z);
        return type != null && type.getMaterial() == BlockMaterial.Solid;
    }
}
