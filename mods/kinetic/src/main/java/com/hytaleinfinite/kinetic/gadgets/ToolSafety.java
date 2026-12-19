package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.World;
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
        return allowed(world, edit, pickup, false, null, false);
    }

    static boolean print(World world, ToolPlan.Edit edit, BlockMotion.Surface cover, boolean dismantle) {
        return allowed(world, edit, false, true, cover, dismantle);
    }

    private static boolean allowed(World world, ToolPlan.Edit edit, boolean pickup, boolean printer,
                                   BlockMotion.Surface cover, boolean dismantle) {
        var at = edit.at();
        int x = at.x, y = at.y, z = at.z;
        long pos = edit.pos();
        var rules = world.getGameplayConfig().getWorldConfig();
        var old = edit.before();
        if (y <= 0 || !old.equals(ToolPlan.block(world, pos)) || moving(world, pos)
                || !edit.after().empty() && (!rules.isBlockPlacementAllowed() || !edit.rotate() && KineticPlacement.isInWheel(world, at))) {
            return false;
        }
        // A terrain stroke changes at most one cell per column. Its floor must already
        // be present and still support the final orientation when the stroke is paid.
        var next = edit.after();
        if (!next.empty() && loose(next.id()) && !BlockMotion.canStand(world, pos, next.type(), next.rotation())) return false;
        if (cover != null) return cover.equals(BlockMotion.printSurface(world, pos)) && Bonds.group(world, pos).length == 1;
        if (old.empty()) return BlockMotion.clear(world, pos);
        if (!rules.isBlockBreakingAllowed(old.type()) || !rules.isBlockGatheringAllowed()
                || BlockBreaking.hardness(old.type()) < 0 || BlockMotion.occupied(world, pos)
                || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))
                || Bonds.group(world, pos).length != 1 || supportsSomething(world, pos, old.type())) return false;
        if (printer) {
            var type = Blocks.withoutState(old.type());
            if (type.getBlockEntity() != null || old.type().getBlockEntity() != null) {
                if (!dismantle || edit.rotate() || !BlockMotion.intact(world, pos)
                        || Blocks.spaces(world, x, y, z).length != 1 || Fluids.fluid(world, x, y, z) != null
                        || type.getExplosionConfig() != null || type.getBench() != null || type.isTrigger()) return false;
                // Borrow only closed, ordinary containers. Never remove a populated box or an unopened loot chest.
                if (BlockMotion.storageTemplate(type) != null) {
                    var slots = BlockMotion.storage(world, pos);
                    return slots != null && slots.isEmpty();
                }
                return KineticNetworks.of(world).speed(x, y, z) == 0 && WrenchParts.reclaimable(world, edit);
            }
            return type.getBench() == null && type.getFarming() == null && type.getExplosionConfig() == null
                && !type.isTrigger() && type.getDamageToEntities() <= 0 && BlockMotion.intact(world, pos)
                && Blocks.spaces(world, x, y, z).length == 1 && (BlockMotion.movable(world, pos)
                    || BlockMotion.fixture(type) || type.getId().startsWith("Furniture_") && type.getGathering() != null
                        && type.getGathering().getBreaking() != null);
        }
        if (Gadgets.wrenchable(old.id()) && (edit.rotate() || edit.after().empty())) {
            return WrenchParts.allowed(world, edit, pickup);
        }
        return BlockMotion.movable(world, pos);
    }

    private static boolean moving(World world, long pos) {
        var net = KineticNetworks.of(world);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return net.isCarried(x, y, z) || net.carrying(x, y, z) != null || net.isSwept(x, y, z)
            || Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos)
            || GantryDisplays.sceneryMoving(world, pos) || GantryDisplays.mounted(world, pos);
    }

    /** The top of a door is a filler, so a normal single-cell intact check would reject it. */
    static boolean door(World world, ToolPlan.Edit edit) {
        long root = edit.pos(), above = BlockPos.offset(root, Direction.UP);
        var at = edit.at();
        var spaces = Blocks.spaces(world, at.x, at.y, at.z);
        if (spaces.length != 2 || spaces[0] != root || spaces[1] != above) return false;
        var top = ToolPlan.block(world, above);
        int x = at.x, y = at.y + 1, z = at.z;
        if (top == null || !Gadgets.DOOR.equals(top.id()) || Blocks.origin(world, x, y, z) != root
                || moving(world, above) || Fluids.fluid(world, x, y, z) != null || Bonds.group(world, above).length != 1
                || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(top.type())
                || BlockBreaking.hardness(top.type()) < 0 || supportsSomething(world, above, top.type())
                || BlockMotion.occupied(world, BlockPos.offset(above, Direction.UP))) return false;
        return intact(world, x, y, z) && WorkshopDoor.canCollect(world, root);
    }

    private static boolean intact(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) return false;
        var health = world.getChunkStore().getStore().getComponent(section, BlockHealthModule.get().getBlockHealthSectionComponentType());
        int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        return health == null || !health.isDamaged(index) && !health.isFragile(index);
    }

    /** Only remove a complete decorative fixture. No partial edit through a filler or attached block. */
    static boolean decoration(World world, ToolPlan.Edit edit) {
        long root = edit.pos();
        var at = edit.at();
        var old = edit.before();
        var type = Blocks.withoutState(old.type());
        var rules = world.getGameplayConfig().getWorldConfig();
        if (type == null || type.getBlockEntity() != null || old.type().getBlockEntity() != null
                || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(old.type())
                || !old.equals(ToolPlan.block(world, root)) || BlockBreaking.hardness(old.type()) < 0
                || !edit.after().empty() && (!rules.isBlockPlacementAllowed() || KineticPlacement.isInWheel(world, at))) return false;
        var spaces = Blocks.spaces(world, at.x, at.y, at.z);
        if (spaces.length <= 1 || spaces.length > 64) return false;
        for (long pos : spaces) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var cell = ToolPlan.block(world, pos);
            if (cell == null || cell.type() != old.type() || Blocks.origin(world, x, y, z) != root
                    || y <= 0 || !intact(world, x, y, z) || moving(world, pos) || Fluids.fluid(world, x, y, z) != null
                    || Bonds.group(world, pos).length != 1 || BlockMotion.occupied(world, pos)
                    || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))
                    || supportsSomething(world, pos, cell.type(), root)) return false;
        }
        return true;
    }

    private static boolean supportsSomething(World world, long pos, BlockType moving) {
        return supportsSomething(world, pos, moving, pos);
    }

    private static boolean supportsSomething(World world, long pos, BlockType moving, long root) {
        for (var side : BlockFace.VALUES) {
            var dir = side.getDirection();
            long adjacent = BlockPos.offset(pos, -dir.x(), -dir.y(), -dir.z());
            var other = ToolPlan.block(world, adjacent);
            if (other != null && !other.empty() && Blocks.origin(world, BlockPos.x(adjacent), BlockPos.y(adjacent),
                    BlockPos.z(adjacent)) == root) continue;
            if (other == null || !other.empty() && BlockMotion.dependsOn(other.type(), other.rotation().index(), side, moving)) {
                return true;
            }
        }
        return false;
    }
}
