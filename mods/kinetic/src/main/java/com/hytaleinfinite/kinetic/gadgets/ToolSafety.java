package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;

/** Central policy for the preview and the final check after permissions and payment. */
final class ToolSafety {
    private ToolSafety() {}

    static boolean buildable(String id) {
        if (id.isEmpty() || id.length() > 96 || !(id.startsWith("Rock_") || id.startsWith("Wood_")
                || id.startsWith("Soil_") || id.startsWith("Glass_") || id.startsWith("Metal_")
                || id.startsWith("Cloth_Block_") || id.startsWith("Kinetic_Riveted_"))) return false;
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) return false;
        var type = BlockType.getAssetMap().getAsset(id);
        if (type == null || type.isUnknown() || type.isState() || !id.equals(type.getId())
                || type.getMaterial() != BlockMaterial.Solid || type.getBlockEntity() != null
                || type.getBench() != null || type.getFarming() != null || type.getSeats() != null
                || type.getBeds() != null || type.getFallingBlockSettings() != null
                || type.getExplosionConfig() != null || type.getDamageToEntities() > 0 || type.isTrigger()
                || type.getTickProcedure() != null || type.hasSupport() && !type.shouldIgnoreSupportWhenPlaced()
                || type.getRandomTickProcedure() != null && !(type.getRandomTickProcedure() instanceof SpreadToProcedure)
                || type.getInteractions() != null && !type.getInteractions().isEmpty()
                || BlockBreaking.hardness(type) < 0) return false;
        var box = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return box != null && !box.protrudesUnitBox();
    }

    static boolean allowed(World world, ToolPlan.Edit edit) {
        var at = edit.at();
        int x = at.x, y = at.y, z = at.z;
        long pos = edit.pos();
        var rules = world.getGameplayConfig().getWorldConfig();
        var old = edit.before();
        var net = KineticNetworks.of(world);
        if (y <= 0 || !old.equals(ToolPlan.block(world, pos))
                || net.isCarried(x, y, z) || net.carrying(x, y, z) != null || net.isSwept(x, y, z)
                || Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos)
                || GantryDisplays.sceneryMoving(world, pos) || GantryDisplays.mounted(world, pos)
                || !edit.after().empty() && (!rules.isBlockPlacementAllowed() || KineticPlacement.isInWheel(world, at))) {
            return false;
        }
        if (old.empty()) return BlockMotion.clear(world, pos);
        if (!rules.isBlockBreakingAllowed(old.type()) || !rules.isBlockGatheringAllowed()
                || BlockBreaking.hardness(old.type()) < 0 || BlockMotion.occupied(world, pos)
                || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))
                || Bonds.group(world, pos).length != 1 || supportsSomething(world, pos, old.type())) return false;
        if (!ToolPlan.drive(old.id())) return BlockMotion.movable(world, pos);

        // Only the enumerated, stateless drive parts can be rebuilt from one item.
        var drive = KineticBlock.of(old.type());
        var section = Blocks.section(world, x, y, z);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (drive == null || !edit.after().empty() && KineticPlacement.decide(world, old.type(), at,
                edit.after().rotation(), null, null, true).refusal() != null
                || net.speed(x, y, z) != 0 || section == null || ref == null
                || section.getFiller(x, y, z) != FillerBlockUtil.NO_FILLER || Fluids.fluid(world, x, y, z) != null
                || Assemblies.base(world, pos) != pos || Assemblies.parts(world, pos).length != 0) return false;
        var health = world.getChunkStore().getStore().getComponent(ref, BlockHealthModule.get().getBlockHealthSectionComponentType());
        int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        return health == null || !health.isDamaged(index) && !health.isFragile(index);
    }

    private static boolean supportsSomething(World world, long pos, BlockType moving) {
        for (var side : BlockFace.VALUES) {
            var dir = side.getDirection();
            long adjacent = BlockPos.offset(pos, -dir.x(), -dir.y(), -dir.z());
            var other = ToolPlan.block(world, adjacent);
            if (other == null || !other.empty() && BlockMotion.dependsOn(other.type(), other.rotation().index(), side, moving)) {
                return true;
            }
        }
        return false;
    }
}
