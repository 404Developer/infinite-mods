package com.hytaleinfinite.api.world;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil.SupportBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;

/** Ask the same support rules as block physics about a proposed orientation, without writing a trial block. */
public final class PlacementSupport {
    private PlacementSupport() {}

    public static boolean valid(World world, long pos, BlockType type, RotationTuple rotation) {
        if (!world.isInThread()) return false;
        if (!type.hasSupport() || type.shouldIgnoreSupportWhenPlaced()) return true;
        if (BlockMotion.needsFullFloor(type, rotation)) return BlockMotion.canStand(world, pos, type, rotation);
        int support = BlockPhysicsUtil.testBlockPhysics(new Loaded(world), BlockPos.x(pos), BlockPos.y(pos),
            BlockPos.z(pos), type, rotation.index(), FillerBlockUtil.NO_FILLER);
        return support == BlockPhysicsUtil.SATISFIES_SUPPORT || support > 0;
    }

    private record Loaded(World world) implements BlockPhysicsUtil.SupportReader {
        @Override public boolean isPositionAvailable(int x, int y, int z) {
            return y >= 0 && Blocks.section(world, x, y, z) != null;
        }

        @Override public SupportBlock getBlock(int x, int y, int z) {
            var section = Blocks.sectionRef(world, x, y, z);
            if (section == null) return null;
            var store = world.getChunkStore().getStore();
            var blocks = store.getComponent(section, BlockSection.getComponentType());
            if (blocks == null) return null;
            var liquids = store.getComponent(section, FluidSection.getComponentType());
            int id = liquids == null ? Fluid.EMPTY_ID : liquids.getFluidId(x, y, z);
            return new SupportBlock(blocks.get(x, y, z), blocks.getRotationIndex(x, y, z), blocks.getFiller(x, y, z),
                id, id == Fluid.EMPTY_ID ? Fluid.EMPTY : Fluid.getAssetMap().getAsset(id));
        }

        @Override public int getSupportValue(int x, int y, int z) {
            var section = Blocks.sectionRef(world, x, y, z);
            var physics = section == null ? null
                : world.getChunkStore().getStore().getComponent(section, BlockPhysics.getComponentType());
            return physics == null ? BlockPhysics.NULL_SUPPORT : physics.get(x, y, z);
        }
    }
}
