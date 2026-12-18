package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;

/** Central policy for the preview and the final check after permissions and payment. */
final class ToolSafety {
    private ToolSafety() {}

    private static boolean loose(String id) {
        return "Soil_Sand".equals(id) || "Soil_Gravel".equals(id);
    }

    static boolean buildable(String id) { return buildable(id, false); }

    static boolean buildable(String id, boolean terrain) {
        if (id.isEmpty() || id.length() > 96 || !(id.startsWith("Rock_") || id.startsWith("Wood_")
                || id.startsWith("Soil_") || id.startsWith("Glass_") || id.startsWith("Metal_")
                || id.startsWith("Cloth_Block_") || WrenchParts.trim(id))) return false;
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) return false;
        var type = BlockType.getAssetMap().getAsset(id);
        if (type == null || type.isUnknown() || type.isState() || !id.equals(type.getId())
                || type.getMaterial() != BlockMaterial.Solid || type.getBlockEntity() != null
                || type.getBench() != null || type.getFarming() != null || type.getSeats() != null
                || type.getBeds() != null || type.getFallingBlockSettings() != null
                || type.getExplosionConfig() != null || type.getDamageToEntities() > 0 || type.isTrigger()
                || type.getTickProcedure() != null
                || type.hasSupport() && !type.shouldIgnoreSupportWhenPlaced()
                    && !(terrain && loose(id) && BlockMotion.needsFullFloor(type, RotationTuple.NONE))
                || !BlockMotion.passiveSurface(type)
                || type.getInteractions() != null && !type.getInteractions().isEmpty()
                || BlockBreaking.hardness(type) < 0) return false;
        var box = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return box != null && !box.protrudesUnitBox();
    }

    static boolean allowed(World world, ToolPlan.Edit edit) {
        return allowed(world, edit, false);
    }

    static boolean allowed(World world, ToolPlan.Edit edit, boolean pickup) {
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
                || !edit.after().empty() && (!rules.isBlockPlacementAllowed() || !edit.rotate() && KineticPlacement.isInWheel(world, at))) {
            return false;
        }
        // A terrain stroke changes at most one cell per column. Its floor must already
        // be present and still support the final orientation when the stroke is paid.
        var next = edit.after();
        if (!next.empty() && loose(next.id()) && !BlockMotion.canStand(world, pos, next.type(), next.rotation())) return false;
        if (old.empty()) return BlockMotion.clear(world, pos);
        if (!rules.isBlockBreakingAllowed(old.type()) || !rules.isBlockGatheringAllowed()
                || BlockBreaking.hardness(old.type()) < 0 || BlockMotion.occupied(world, pos)
                || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))
                || Bonds.group(world, pos).length != 1 || supportsSomething(world, pos, old.type())) return false;
        if (ToolPlan.wrenchable(old.id()) && (edit.rotate() || edit.after().empty())) {
            return WrenchParts.allowed(world, edit, pickup);
        }
        return BlockMotion.movable(world, pos);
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
