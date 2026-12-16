package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.TreeFelling;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** One visit by a working assembly. Plans exist only for this tick and reserve no inventory. */
record WorkshopJobs(World world, Direction way, LongSet frame, LongSet claimed, ContainerPort freight, List<Long> holds) {
    static final Set<String> STONE = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Marble", "Rock_Slate",
        "Rock_Sandstone", "Rock_Granite", "Rock_Quartzite", "Rock_Shale", "Rock_Volcanic", "Rock_Limestone",
        "Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand");

    record Stroke(String key, double seconds, BooleanSupplier action) {}

    @Nullable
    BlockType block(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    boolean available(long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y <= 0 || frame.contains(pos) || claimed.contains(pos) || Blocks.sectionRef(world, x, y, z) == null
            || GantryDisplays.hidden(world, pos) || GantryDisplays.sceneryMoving(world, pos)
            || GantryDisplays.mounted(world, pos) || Bearings.swinging(world, pos)
            || KineticNetworks.of(world).isSwept(x, y, z) || Blocks.base(world, x, y, z) != pos
            || Fluids.fluid(world, x, y, z) != null || BlockMotion.occupied(world, pos)) return false;
        var type = block(pos);
        return type != null && !type.isUnknown() && (type == BlockType.EMPTY || Bonds.group(world, pos).length == 1);
    }

    boolean clear(long pos) {
        return available(pos) && BlockMotion.clear(world, pos);
    }

    /** A blade cannot take an attached support out from under another build or player. */
    boolean safeCut(long pos, @Nullable LongSet tree, boolean vegetation) {
        if (!available(pos)) return false;
        var material = block(pos);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(material)
            || material == BlockType.EMPTY || material.getBlockEntity() != null || material.getBench() != null
            || BlockModule.getBlockEntity(world, x, y, z) != null || BlockBreaking.hardness(material) < 0
            || !vegetation && !BlockMotion.movable(world, pos)
            || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return false;
        for (BlockFace side : BlockFace.VALUES) {
            var d = side.getDirection();
            long near = BlockPos.offset(pos, -d.x(), -d.y(), -d.z());
            var other = block(near);
            if (other == null || other.isUnknown()) return false;
            if (tree != null && (tree.contains(near) || id(world, near).startsWith("Plant_Leaves_"))) continue;
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, BlockPos.x(near), BlockPos.y(near), BlockPos.z(near)).index(),
                side, material)) return false;
        }
        return true;
    }

    /** Only a leading tool capable of removing this exact obstruction can admit a pending step. */
    boolean canClear(long head, long next) {
        String name = id(world, head);
        var tool = MobileTool.at(world, head);
        if (tool == null || tool.done || !available(next)) return false;
        Direction forward = face(world, head);
        if (PLOUGH.equals(name) || ROLLER.equals(name)) {
            return new SurfaceWork(this).canClear(name, forward, next, tool.settings.mode(name));
        }
        return forward == way && switch (name) {
            case DRILL -> drillable(next);
            case SAW -> tool.settings.mode(name) == ToolSettings.Mode.PRUNE
                ? leaves(next) : TreeFelling.trunk(block(next));
            default -> false;
        };
    }

    private boolean drillable(long pos) {
        var target = block(pos);
        if (target == null || target.isState()) return false;
        String name = target.getId();
        return (STONE.contains(name) || name.startsWith("Ore_")) && safeCut(pos, null, false);
    }

    private boolean leaves(long pos) {
        return id(world, pos).startsWith("Plant_Leaves_") && safeCut(pos, null, true);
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
            if (cell != pos && (cell != BlockPos.offset(pos, Direction.UP) || frame.contains(cell) || claimed.contains(cell)
                || BlockMotion.occupied(world, cell) || Fluids.fluid(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != null
                || block(cell) != BlockType.EMPTY && Blocks.origin(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != pos)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    Stroke gather(long pos, MobileTool tool, boolean harvest) {
        BlockType target = block(pos);
        double duration = harvest ? .15 : Math.clamp(BlockBreaking.hardness(target) / 8, .15, .8);
        return new Stroke(pos + "/" + target.getId(), duration, () -> {
            if (!WorkshopDrops.fits(freight, target, harvest, 1)) {
                tool.status = "Fit or empty a Mobile Chest";
                return false;
            }
            return WorkshopDrops.gather(world, pos, target, freight, harvest);
        });
    }

    @Nullable
    private Stroke saw(long pos, MobileTool tool) {
        var mode = tool.settings.mode(SAW);
        if (mode == ToolSettings.Mode.PRUNE) return leaves(pos) ? gather(pos, tool, false) : null;
        long[] logs = TreeFelling.logs(world, pos);
        if (logs.length == 0 || logs[logs.length - 1] != pos) return null;
        var timber = new LongOpenHashSet(logs);
        BlockType[] targets = new BlockType[logs.length];
        for (int i = 0; i < logs.length; i++) {
            if (!safeCut(logs[i], timber, true)) return null;
            targets[i] = block(logs[i]);
        }
        String trunk = id(world, pos);
        double seconds = Math.clamp(BlockBreaking.hardness(block(pos)) / 8 + (logs.length - 1) * .025, .15, 1.5);
        return new Stroke(trunk + "/" + Arrays.hashCode(logs), seconds, () -> {
            if (!WorkshopDrops.fitsTree(freight, targets)) {
                tool.status = "Make room for the whole tree";
                return false;
            }
            boolean cut = false;
            for (int i = 0; i < logs.length; i++) {
                if (!WorkshopDrops.gather(world, logs[i], targets[i], freight, false)) return cut;
                cut = true;
            }
            if (mode == ToolSettings.Mode.REPLANT
                && !frame.contains(BlockPos.offset(pos, way.opposite()))) {
                WorkshopSupply.replant(this, pos, trunk);
            }
            return cut;
        });
    }

    @Nullable
    private Stroke plan(long head, String name, MobileTool tool, boolean end) {
        Direction forward = face(world, head);
        if (PLOUGH.equals(name) || ROLLER.equals(name)) {
            return new SurfaceWork(this).plan(head, name, forward, tool, end);
        }
        long pos = BlockPos.offset(head, forward);
        if (DEPLOYER.equals(name)) {
            if (forward == way) return null;
            if (tool.settings.extended()) {
                if (!clear(pos)) return null;
                pos = BlockPos.offset(pos, forward);
            }
            if (frame.contains(BlockPos.offset(pos, way.opposite())) || !available(pos)) return null;
            return WorkshopSupply.plan(this, pos, forward, tool);
        }
        if (end && forward.axis() == way.axis() || forward == way.opposite() || !available(pos)) return null;
        return switch (name) {
            case DRILL -> drillable(pos) ? gather(pos, tool, false) : null;
            case SAW -> saw(pos, tool);
            case HARVESTER -> ripe(pos, block(pos)) ? gather(pos, tool, true) : null;
            default -> null;
        };
    }

    /** At impact the target, clearance, matching supply and available cargo space are all checked again. */
    boolean waiting(long head, String name, MobileTool tool, boolean end) {
        if (tool.done) return false;
        Stroke stroke = plan(head, name, tool, end);
        if (stroke == null) {
            tool.target = "";
            return false;
        }
        long tick = world.getTick();
        if (!stroke.key.equals(tool.target) || tool.travel != way) {
            tool.travel = way;
            tool.target = stroke.key;
            tool.next = tick + Math.max(2, Math.round(world.getTps() * stroke.seconds));
            tool.status = "Working";
            tool.show("Working", tool.next + 4);
            return true;
        }
        if (tick < tool.next) return true;
        if (stroke.action.getAsBoolean()) {
            tool.done = true;
            tool.status = "Stroke complete";
            changed(world, head);
            tool.show("Working", tick + Math.max(3, world.getTps() / 4));
            play(world, head, switch (name) {
                case PLOUGH -> "SFX_Kinetic_Mobile_Plough";
                case ROLLER -> "SFX_Kinetic_Mobile_Roller";
                default -> "SFX_Kinetic_Mobile_Work";
            });
        }
        return false;
    }
}
