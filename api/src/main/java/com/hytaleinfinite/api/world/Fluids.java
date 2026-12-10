package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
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

    private Fluids() {}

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
        return id == Fluid.EMPTY_ID ? null : Fluid.getAssetMap().getAsset(id);
    }

    /** How full the block is of its fluid: 0 when it has none. */
    public static int level(@Nonnull World world, int x, int y, int z) {
        FluidSection section = section(world, x, y, z);
        return section == null || section.getFluidId(x, y, z) == Fluid.EMPTY_ID ? 0 : section.getFluidLevel(x, y, z);
    }

    /** Whether the fluid is water, still or flowing. */
    public static boolean isWater(@Nullable Fluid fluid) {
        return fluid != null && fluid.getId() != null && fluid.getId().startsWith("Water");
    }

    /** Whether the fluid is a source, which stays where it is and never flows. */
    public static boolean isSource(@Nullable Fluid fluid) {
        return fluid != null && fluid.getId() != null && fluid.getId().endsWith("_Source");
    }

    /**
     * Fills the block with a fluid (by its id, like {@code "Water"}) at a level, or empties it if
     * the id is null or the level is 0. The fluid stays as it is until something changes beside it.
     * Returns whether the chunk took it.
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
        section.setFluid(x, y, z, id, (byte) (id == Fluid.EMPTY_ID ? 0 : level));
        ChunkSection chunk = world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
        if (chunk != null) {
            chunk.markNeedsSaving();
        }
        return true;
    }

    /**
     * Which way the fluid in the block flows, as a vector of whole numbers: straight down where it
     * falls (where more of it stands above), otherwise along the ground from where it's higher to
     * where it's lower, by how much. Sources and still pools give zero, as does an empty block.
     */
    @Nonnull
    public static Vector3i flow(@Nonnull World world, int x, int y, int z) {
        Vector3i flow = new Vector3i();
        Fluid fluid = fluid(world, x, y, z);
        if (fluid == null || isSource(fluid)) {
            return flow;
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
        String id = fluid.getId();
        int cut = id.indexOf('_');
        return cut < 0 ? id : id.substring(0, cut);
    }

    private static boolean isSolid(@Nonnull World world, int x, int y, int z) {
        BlockType type = Blocks.type(world, x, y, z);
        return type != null && type.getMaterial() == BlockMaterial.Solid;
    }
}
