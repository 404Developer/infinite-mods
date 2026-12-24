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
import com.hytaleinfinite.api.world.TreePlants;
import com.hytaleinfinite.kinetic.GroundMaterials;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.CutSupports;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.SawPlants;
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
record WorkshopJobs(World world, Direction way, LongSet frame, LongSet claimed, ContainerPort freight,
                    List<MobileHold> tanks, boolean waitForSpace, double blocksPerSecond,
                    @Nullable BooleanSupplier aboard) {
    WorkshopJobs(World world, Direction way, LongSet frame, LongSet claimed, ContainerPort freight,
                 List<MobileHold> tanks, boolean waitForSpace, double blocksPerSecond) {
        this(world, way, frame, claimed, freight, tanks, waitForSpace, blocksPerSecond, null);
    }

    boolean current(long head, MobileTool tool, Direction forward) {
        return aboard == null ? MobileTool.at(world, head) == tool && face(world, head) == forward : aboard.getAsBoolean();
    }

    private static final ContainerPort GROUND = new ContainerPort(List.of(), List.of());

    // Always validate the drop table. Only a chest set to wait reserves the maximum
    // possible yield. Actual drops still try every chest before falling to the ground.
    ContainerPort capacity() { return waitForSpace ? freight : GROUND; }

    static final Set<String> STONE = GroundMaterials.NATURAL;

    record Stroke(String key, double seconds, BooleanSupplier action) {}

    @Nullable
    BlockType block(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    boolean available(long pos) {
        return available(pos, false);
    }

    private boolean available(long pos, boolean saw) {
        return reachable(pos) && (Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == null
            || saw && (SawPlants.underwater(world, pos) || Fluids.isWater(Fluids.fluid(world,
                BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))))) && !BlockMotion.occupied(world, pos);
    }

    /** A hand may deliberately touch a creature or liquid, but never its own structure. */
    boolean reachable(long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y <= 0 || frame.contains(pos) || claimed.contains(pos) || Blocks.sectionRef(world, x, y, z) == null
            || GantryDisplays.hidden(world, pos) || GantryDisplays.sceneryMoving(world, pos)
            || GantryDisplays.mounted(world, pos) || Bearings.swinging(world, pos)
            || KineticNetworks.of(world).isSwept(x, y, z) || Blocks.base(world, x, y, z) != pos) return false;
        var type = block(pos);
        return type != null && !type.isUnknown() && (type == BlockType.EMPTY || Bonds.group(world, pos).length == 1);
    }

    boolean clear(long pos) {
        return available(pos) && BlockMotion.clear(world, pos);
    }

    /** A blade cannot take an attached support out from under another build or player. */
    boolean safeCut(long pos, @Nullable LongSet tree, boolean shapeChecked) {
        if (!available(pos, tree != null)) return false;
        var material = block(pos);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var rules = world.getGameplayConfig().getWorldConfig();
        boolean plant = tree != null && (TreePlants.grown(world, pos, material)
            || tree.contains(BlockPos.offset(pos, Direction.DOWN)) && TreePlants.fruit(world, pos, material));
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(material)
            || material == BlockType.EMPTY || material.getBench() != null
            || !plant && (material.getBlockEntity() != null || BlockModule.getBlockEntity(world, x, y, z) != null)
            || BlockBreaking.hardness(material) < 0
            || !shapeChecked && !BlockMotion.movable(world, pos)
            || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return false;
        for (BlockFace side : BlockFace.VALUES) {
            var d = side.getDirection();
            long near = BlockPos.offset(pos, -d.x(), -d.y(), -d.z());
            var other = block(near);
            if (other == null || other.isUnknown()) return false;
            if (tree != null && (tree.contains(near) || id(world, near).startsWith("Plant_Leaves_")
                || Blocks.origin(world, BlockPos.x(near), BlockPos.y(near), BlockPos.z(near)) == pos)) continue;
            if (BlockMotion.dependsOn(other, Blocks.rotation(world, BlockPos.x(near), BlockPos.y(near), BlockPos.z(near)).index(),
                side, material) && (tree == null || !TreeFelling.rootedElsewhere(world, near, other, tree::contains))) return false;
        }
        return true;
    }

    /** Only a leading tool capable of removing this exact obstruction can admit a pending step. */
    boolean canClear(long head, long next) {
        var tool = MobileTool.at(world, head);
        String name = id(world, head);
        return tool != null && canClear(MountedMachines.operation(name), face(world, head), tool, next);
    }

    boolean canClear(String name, Direction forward, MobileTool tool, long next) {
        if (tool.done || !available(next, SAW.equals(name))) return false;
        if (PLOUGH.equals(name) || ROLLER.equals(name)) {
            return new SurfaceWork(this).canClear(name, forward, next, tool.settings.mode(name));
        }
        return forward == way && switch (name) {
            case DEPLOYER -> !tool.settings.extended() && tool.settings.mode(name) == ToolSettings.Mode.STRIKE
                && WorkshopSupply.plan(this, next, forward, tool) != null;
            case DRILL -> tool.accepts(block(next)) && drill(next, tool) != null;
            case HARVESTER -> ripe(next, block(next)) || wild(next);
            case SAW -> tool.settings.mode(name) == ToolSettings.Mode.PRUNE
                ? leaves(next) : TreeFelling.trunk(block(next)) || TreeFelling.roots(block(next)) || SawPlants.accepts(block(next));
            default -> false;
        };
    }

    boolean drillable(long pos) {
        return material(pos) && safeCut(pos, null, true);
    }

    private boolean material(long pos) {
        var target = block(pos);
        if (target == null || target == BlockType.EMPTY || target.isUnknown()) return false;
        boolean loose = CutSupports.falling(target);
        if (!KineticSettings.current().naturalDrillingOnly()) {
            // Use the block's capabilities. Casing, stone and ore can share a namespace with a machine.
            return target.getFarming() == null && !BlockMotion.registered(Blocks.withoutState(target).getId())
                && (loose || BlockMotion.cuttable(world, pos) || BlockMotion.path(world, pos));
        }
        if (target.isState()) return false;
        String name = target.getId();
        boolean natural = STONE.contains(name) || name.startsWith("Ore_") || name.startsWith("Kinetic_Zinc_Ore_")
            || name.startsWith("Rock_") && name.endsWith("_Cobble")
            || switch (name) {
                case "Rock_Aqua", "Rock_Chalk", "Rock_Dawnstone", "Rock_Ice",
                    "Rock_Kenolite", "Rock_Salt", "Rock_Sandstone_Red", "Rock_Sandstone_White",
                    "Soil_Mud", "Soil_Snow", "Soil_Snow_Block", "Soil_Sand_Red", "Soil_Sand_White" -> true;
                default -> false;
            };
        return natural && (loose || BlockMotion.cuttable(world, pos));
    }

    @Nullable
    private Stroke drill(long pos, MobileTool tool) {
        if (!material(pos)) return null;
        long[] sites = CutSupports.include(world, new long[]{pos}, true, BlockMotion.MAX_BLOCKS);
        if (sites.length == 0) return null;
        var removing = new LongOpenHashSet(sites);
        var targets = new BlockType[sites.length];
        for (int i = 0; i < sites.length; i++) {
            if (!safeCut(sites[i], removing, true)) return null;
            targets[i] = block(sites[i]);
        }
        // Five blocks per second corresponds to a 128 RPM linear drive.
        double rate = blocksPerSecond > 0 ? Math.clamp(blocksPerSecond / 5, .4, 3) : 1;
        Stroke cut = gather(pos, tool, false);
        if (sites.length == 1) return new Stroke(cut.key(), cut.seconds() / rate, cut.action());
        double seconds = cut.seconds() + (sites.length - 1) * .025;
        return new Stroke(cut.key() + "/" + Arrays.hashCode(sites) + "/" + Arrays.hashCode(targets), seconds / rate, () -> {
            if (!WorkshopDrops.fits(capacity(), tool, false, "Make room for the full column", targets)) return false;
            for (int i = 0; i < sites.length; i++) {
                if (!WorkshopDrops.gather(world, sites[i], targets[i], freight, false)) return i > 0;
            }
            return true;
        });
    }

    private boolean leaves(long pos) {
        return id(world, pos).startsWith("Plant_Leaves_") && safeCut(pos, null, true);
    }

    private boolean wild(long pos) {
        if (!KineticSettings.current().harvestWildPlants()) return false;
        String name = id(world, pos);
        if (!(name.startsWith("Plant_Flower_") || name.startsWith("Plant_Leaves_") || name.startsWith("Plant_Reeds_")
                || name.equals("Plant_Bush") || name.startsWith("Plant_Bush_")
                || name.equals("Plant_Vine") || name.startsWith("Plant_Vine_"))) return false;
        var target = block(pos);
        // Any plant with a growth cycle is left to the ripe crop path.
        return target != null && Blocks.withoutState(target).getFarming() == null
            && target.getGathering() != null && target.getGathering().isSoft()
            // Natural foliage checks for nearby branches in every direction.
            // Soft undergrowth cannot support a branch. Keep all other attachment checks.
            && roomForPlant(pos) && safeCut(pos, LongSet.of(pos), true);
    }

    private boolean ripe(long pos, BlockType crop) {
        var base = Blocks.withoutState(crop);
        if (base == null || !crop.isState() || !base.getId().startsWith("Plant_") || base.getFarming() == null
            || crop.getGathering() == null || !crop.getGathering().isHarvestable()
            || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
            || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(crop)
            || BlockEntities.get(ItemContainerBlock.getComponentType(), world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null) {
            return false;
        }
        return roomForPlant(pos);
    }

    private boolean roomForPlant(long pos) {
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
            if (!WorkshopDrops.fits(capacity(), tool, harvest, "Fit or empty a Mobile Chest", target)) return false;
            return WorkshopDrops.gather(world, pos, target, freight, harvest);
        });
    }

    @Nullable
    private Stroke saw(long pos, MobileTool tool) {
        var mode = tool.settings.mode(SAW);
        if (mode == ToolSettings.Mode.PRUNE) return leaves(pos) ? gather(pos, tool, false) : null;
        if (SawPlants.pumpkin(block(pos))) return ripe(pos, block(pos)) ? gather(pos, tool, true) : null;
        long[] logs = TreeFelling.plan(world, pos);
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
            if (!WorkshopDrops.fits(capacity(), tool, false, "Make room for the whole tree", targets)) return false;
            boolean cut = false;
            for (int i = 0; i < logs.length; i++) {
                if (!WorkshopDrops.gather(world, logs[i], targets[i], freight, false)) return cut;
                cut = true;
            }
            if (mode == ToolSettings.Mode.REPLANT && TreeFelling.trunk(targets[targets.length - 1])
                && !frame.contains(BlockPos.offset(pos, way.opposite()))) {
                WorkshopSupply.replant(this, pos, trunk);
            }
            return cut;
        });
    }

    @Nullable
    Stroke plan(long head, String name, Direction forward, MobileTool tool, boolean end) {
        if (PLOUGH.equals(name) || ROLLER.equals(name)) {
            return new SurfaceWork(this).plan(head, name, forward, tool, end);
        }
        long pos = BlockPos.offset(head, forward);
        if (DEPLOYER.equals(name)) {
            boolean contact = tool.settings.mode(name) == ToolSettings.Mode.USE
                || tool.settings.mode(name) == ToolSettings.Mode.STRIKE;
            if (forward == way && !contact && !tool.settings.extended() && !end) return null;
            if (tool.settings.extended()) {
                if (!clear(pos)) return null;
                pos = BlockPos.offset(pos, forward);
            }
            if (forward != way && frame.contains(BlockPos.offset(pos, way.opposite()))) return null;
            if (contact || tool.settings.mode(name) == ToolSettings.Mode.PRINT ? !reachable(pos) : !available(pos)) return null;
            return WorkshopSupply.plan(this, pos, forward, tool);
        }
        if (end && forward.axis() == way.axis() || forward == way.opposite() || !available(pos, SAW.equals(name))) return null;
        return switch (name) {
            case DRILL -> tool.accepts(block(pos)) ? drill(pos, tool) : null;
            case SAW -> saw(pos, tool);
            case HARVESTER -> ripe(pos, block(pos)) ? gather(pos, tool, true)
                : wild(pos) ? gather(pos, tool, false) : null;
            default -> null;
        };
    }

    /** At impact the target, clearance, matching supply and available cargo space are all checked again. */
    boolean waiting(long head, String name, Direction forward, MobileTool tool, boolean end) {
        return waiting(head, name, forward, tool, end, null);
    }

    boolean waiting(long head, String name, Direction forward, MobileTool tool, boolean end, @Nullable RollerBed.Track track) {
        if (tool.done) return false;
        Stroke stroke = track == null ? plan(head, name, forward, tool, end) : new RollerBed(this).track(track, tool);
        if (tool.work(stroke, way, world.getTick(), world.getTps())) return true;
        if (tool.done) {
            play(world, head, switch (name) {
                case PLOUGH -> "SFX_Kinetic_Mobile_Plough";
                case ROLLER -> "SFX_Kinetic_Mobile_Roller";
                default -> "SFX_Kinetic_Mobile_Work";
            });
            if (DEPLOYER.equals(name) && !end && forward == way && !tool.settings.extended()
                    && tool.settings.mode(name) == ToolSettings.Mode.STRIKE && !Blocks.isClear(block(BlockPos.offset(head, forward)))) {
                // Pay for each blow and wait to move until a fresh stroke actually clears the lane.
                tool.done = false;
                tool.target = "";
                return true;
            }
        }
        return false;
    }
}
