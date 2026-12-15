package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Bounded, live target checks. A work head cannot edit its own frame, the rail or another machine. */
record WorkshopJobs(World world, Direction way, LongSet frame, LongSet claimed, ContainerPort freight) {
    private static final Set<String> STONE = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Marble", "Rock_Slate",
        "Rock_Sandstone", "Rock_Granite", "Rock_Quartzite", "Rock_Shale", "Rock_Volcanic", "Rock_Limestone",
        "Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand");
    private static final Set<String> PAVING = Set.of("Rock_Stone_Cobble", "Rock_Stone_Brick", "Wood_Hardwood_Planks",
        "Wood_Softwood_Planks", "Wood_Lightwood_Planks", "Wood_Darkwood_Planks", "Wood_Redwood_Planks");
    private static final int TREE = 16;

    private BlockType block(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private boolean available(long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return y > 0 && !frame.contains(pos) && !claimed.contains(pos) && Blocks.sectionRef(world, x, y, z) != null
            && !KineticNetworks.of(world).isSwept(x, y, z) && Blocks.base(world, x, y, z) == pos
            && Fluids.fluid(world, x, y, z) == null && !BlockMotion.occupied(world, pos);
    }

    private boolean safeCut(long pos, boolean wood) {
        var material = block(pos);
        if (!available(pos) || !BlockMotion.movable(world, pos)
            || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(material)
            || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) {
            return false;
        }
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            long near = BlockPos.offset(pos, -d.x(), -d.y(), -d.z());
            var other = block(near);
            if (other == null || other.isUnknown()) {
                return false;
            }
            if (wood && (d.y() != 0 && other == material || other.getId().startsWith("Plant_Leaves_"))) {
                continue;
            }
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, BlockPos.x(near), BlockPos.y(near), BlockPos.z(near)).index(),
                face, material)) {
                return false;
            }
        }
        return true;
    }

    boolean canDig(String head, long pos) {
        var target = block(pos);
        if (target == null || target.isState() || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) {
            return false;
        }
        String name = target.getId();
        if (DRILL.equals(head)) {
            return (STONE.contains(name) || name.startsWith("Ore_")) && safeCut(pos, false);
        }
        return SAW.equals(head) && name.startsWith("Wood_") && name.endsWith("_Trunk")
            && id(world, BlockPos.offset(pos, Direction.DOWN)).startsWith("Soil_") && safeCut(pos, true);
    }

    private int trunk(long pos, BlockType target) {
        int height = 0;
        for (; block(pos) == target; pos = BlockPos.offset(pos, Direction.UP)) {
            if (++height > TREE || !safeCut(pos, true) || face(world, pos).dy == 0) {
                return 0;
            }
            for (Direction d : Direction.ALL) {
                if (d.dy == 0 && block(BlockPos.offset(pos, d)) == target) {
                    return 0;
                }
            }
        }
        // Do not fell a post holding a roof, a build or a second trunk.
        return block(pos) == BlockType.EMPTY || id(world, pos).startsWith("Plant_Leaves_") ? height : 0;
    }

    private boolean ripe(long pos, BlockType crop) {
        var base = Blocks.withoutState(crop);
        if (!crop.isState() || !base.getId().startsWith("Plant_Crop_") || base.getFarming() == null
            || crop.getGathering() == null || !crop.getGathering().isHarvestable()
            || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
            || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(crop)
            || BlockEntities.get(ItemContainerBlock.getComponentType(), world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null) {
            return false;
        }
        for (long cell : Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) {
            if (cell != pos && (cell != BlockPos.offset(pos, Direction.UP) || BlockMotion.occupied(world, cell)
                || Fluids.fluid(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != null
                || block(cell) != BlockType.EMPTY && Blocks.origin(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != pos)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private String material(long pos, ItemStack stack) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        String name = stack.getItemId();
        boolean seeds = name.startsWith("Plant_Seeds_");
        if (seeds) {
            if (BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) == null) {
                return null;
            }
            String seed = name.substring("Plant_Seeds_".length());
            name = "Plant_Crop_" + (seed.endsWith("_Eternal")
                ? seed.substring(0, seed.length() - "_Eternal".length()) + "_Block_Eternal" : seed + "_Block");
        } else {
            if (!STONE.contains(name) && !PAVING.contains(name)) {
                return null;
            }
            var floor = Blocks.type(world, x, y - 1, z);
            if (floor == null || !floor.isCubeDrawType() || BlockModule.getBlockEntity(world, x, y - 1, z) != null
                || !floor.isFullySupportive() && !STONE.contains(floor.getId()) && !PAVING.contains(floor.getId())) {
                return null;
            }
        }
        var type = BlockType.getAssetMap().getAsset(name);
        if (type == null || type.isUnknown() || type.isState() || (seeds ? type.getFarming() == null
            : !type.isCubeDrawType() || type.getBlockEntity() != null || BlockBreaking.hardness(type) < 0)) {
            return null;
        }
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return boxes == null || boxes.protrudesUnitBox() ? null : name;
    }

    private boolean place(long pos, String id) {
        var item = freight.extract(1, s -> id.equals(material(pos, s)), false);
        if (ItemStack.isEmpty(item)) {
            return false;
        }
        if (BlockMotion.clear(world, pos)
            && Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, Direction.UP)) {
            return true;
        }
        freight.insert(item, false);
        return false;
    }

    /** The moving tool winds up before a stroke. The target and capacity are checked again at impact. */
    boolean waiting(long head, String name, MobileTool tool, boolean end) {
        Direction forward = face(world, head);
        long pos = BlockPos.offset(head, forward);
        boolean placing = DEPLOYER.equals(name);
        boolean farming = HARVESTER.equals(name);
        if (tool.done || end && forward.axis() == way.axis() || !placing && forward == way.opposite()
            || placing && (forward == way || frame.contains(BlockPos.offset(pos, way.opposite())))
            || !available(pos)) {
            return false;
        }
        var target = block(pos);
        int cells = 1;
        String key = target.getId();
        if (placing) {
            if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !BlockMotion.clear(world, pos)) {
                return false;
            }
            var offer = freight.extract(1, s -> material(pos, s) != null, true);
            if (ItemStack.isEmpty(offer)) {
                tool.status = "Supply paving on solid ground or seeds over tilled soil";
                return false;
            }
            key = material(pos, offer);
        } else if (farming) {
            if (!ripe(pos, target)) {
                return false;
            }
        } else if (!canDig(name, pos) || SAW.equals(name) && (cells = trunk(pos, target)) == 0) {
            return false;
        }
        long tick = world.getTick();
        if (!key.equals(tool.target) || tool.travel != way) {
            tool.travel = way;
            tool.target = key;
            tool.next = tick + Math.max(2, Math.round(world.getTps() * (placing || farming ? .15
                : Math.clamp(BlockBreaking.hardness(target) / 8, .15, .8))));
            tool.status = "Working";
            tool.until = tool.next + 4;
            state(world, head, "Working");
            return true;
        }
        if (tick < tool.next) {
            return true;
        }
        if (!placing && !WorkshopDrops.fits(freight, target, farming, cells)) {
            tool.status = "Fit or empty a Mobile Chest";
            return false;
        }
        boolean worked = false;
        for (int i = cells - 1; i >= 0; i--) {
            long cut = BlockPos.offset(pos, 0, i, 0);
            if (placing ? !place(cut, key) : !WorkshopDrops.gather(world, cut, target, freight, farming)) {
                break;
            }
            worked = true;
        }
        if (worked) {
            tool.done = true;
            tool.until = tick + Math.max(3, world.getTps() / 4);
            tool.status = "Stroke complete";
            state(world, head, "Working");
            play(world, head, "SFX_Kinetic_Mobile_Work");
        }
        return false;
    }
}
