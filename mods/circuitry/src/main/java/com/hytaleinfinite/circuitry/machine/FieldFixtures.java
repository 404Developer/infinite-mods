package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.builtin.companionblockspawner.CompanionBlockSpawnerBlock;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RequiredBlockFaceSupport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.meta.state.RespawnBlock;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.api.world.TreeGrowth;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Complete model footprints and live inventories for field heads and laser cuts. */
public final class FieldFixtures {
    private FieldFixtures() {}

    private enum Removal { DIG, TOOL, WRENCH, OPTICAL }

    static boolean nearby(World world, Cell at, @Nullable UUID builder) {
        if (builder == null) return false;
        for (var player : world.getPlayerRefs()) {
            if (!builder.equals(player.getUuid())) continue;
            var actor = ChargeStations.live(world, player);
            if (actor == null) return false;
            var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            return body != null && body.getPosition().distance(at.x() + .5, at.y() + .5, at.z() + .5)
                <= EquipmentWork.reach(null);
        }
        return false;
    }

    private static boolean decoration(BlockType block) {
        // The stock webs slow movement, the orchid lights up and the seaweed grants oxygen.
        // These and the harvestable food models have no damage, inventory or controller.
        return switch (block.getId()) {
            case "Deco_SpiderWeb", "Deco_SpiderWeb_Flat", "Deco_SpiderWeb_Full",
                "Plant_Flower_Orchid_Blue", "Plant_Seaweed_Winter_Blue" -> true;
            default -> !block.isTrigger() && block.getGathering().getHarvest() != null
                && (block.getId().startsWith("Food_") || block.getId().equals("Plant_Seeds_Pine"));
        };
    }

    private static boolean attachedStorage(World world, long pos, BlockType neighbour) {
        var storage = BlockMotion.stockStorage(neighbour);
        return storage != null && !storage.detached(world, pos);
    }

    static boolean supported(BlockType raw) {
        var block = Blocks.withoutState(raw);
        if (block == null || block.isUnknown() || block.isState() || block.getExplosionConfig() != null
                || block.getDamageToEntities() > 0 || BlockBreaking.hardness(block) < 0) return false;
        var fitting = StockFitting.of(block.getId());
        if (fitting != null) {
            var loot = HarvestLoot.digging(block, 0);
            if (loot == null || (fitting.suppliesDrop() ? !loot.maximum().isEmpty()
                    : !loot.maximum().equals(List.of(new ItemStack(block.getId()))))) return false;
            return block.getMaterial() == BlockMaterial.Solid && block.getBench() == null
                && fitting.matches(raw, block) && (FieldMount.WORKSHOP_DOOR.equals(block.getId()) || FieldWork.single(block))
                && HarvestLoot.specimen(block);
        }
        // A disabled audio plugin can leave the music player looking like ordinary one-slot storage.
        if ("Kinetic_Music_Box".equals(block.getId()) || FieldMount.workshop(block.getId())) return false;
        if (DriveFixtures.candidate(block.getId())) return DriveFixtures.supported(raw, block);
        if (BlockMotion.stockStorage(block) != null) {
            return raw == block && block.getMaterial() == BlockMaterial.Solid && block.getBench() == null
                && block.getBlockEntity() != null && block.getBlockEntity().getArchetype().count() == 1
                && FieldWork.single(block) && HarvestLoot.specimen(block);
        }
        if (FieldThorns.candidate(block.getId())) return !raw.isState() && FieldThorns.supported(block);
        if (FieldPlants.stock(block.getId())) return !raw.isState() && FieldPlants.supported(block);
        if (SurvivalFixtures.ITEMS.contains(block.getId())) return !raw.isState() && SurvivalFixtures.supported(block);
        var data = block.getBlockEntity();
        // Signal fittings and single surface parts require their live provider.
        // Ordinary materials such as resin and bonding blocks keep the standard building rules.
        if (SimpleSignals.candidate(block.getId())) {
            return SimpleSignals.supported(block) && (raw == block || SignalStock.resting(block, raw)
                || SimpleSignals.control(block.getId()) && "Off".equals(raw.getCurrentInteractionState()));
        }
        if (data != null && data.getArchetype().count() == 1
                && data.getArchetype().contains(TilledSoilBlock.getComponentType())) return !raw.isState();
        if (block.getFarming() != null) {
            return FieldSeeds.cap(raw) || !raw.isState() && block.getId().startsWith("Plant_Sapling_") && FieldWork.single(block)
                && data != null && data.getArchetype().count() == 1 && data.getArchetype().contains(FarmingBlock.getComponentType());
        }
        if (block.getMaterial() != BlockMaterial.Solid && !SoulMachine.BLOOM.equals(block.getId())) {
            if (data != null || block.getGathering() == null || block.getTickProcedure() != null || !HarvestLoot.specimen(block)
                    || !decoration(block) && (block.isTrigger() || !block.hasSupport() && block.getGathering().getBreaking() == null)) return false;
        }
        if (data != null && MachineFixtures.supported(block)) {
            return !raw.isState() || AssemblyPart.of(block) == null && raw.getMaterial() == BlockMaterial.Solid
                && MachineFixtures.passive(raw);
        }
        if (Assembly.of(block) != null || AssemblyPart.of(block) != null
                || raw.isState() && !BlockMotion.buildingShape(raw)) return false;
        if (block.getBeds() != null && data != null && data.getArchetype().contains(RespawnBlock.getComponentType())) {
            var schema = data.getArchetype();
            return schema.count() == 1 || schema.count() == 2 && schema.contains(CompanionBlockSpawnerBlock.getComponentType());
        }
        if (block.getBench() != null) {
            if (data == null) return false;
            var schema = data.getArchetype();
            return schema.contains(BenchBlock.getComponentType()) && schema.count()
                == (schema.contains(ProcessingBenchBlock.getComponentType()) ? 2 : 1);
        }
        return data == null || BlockMotion.storageTemplate(block) != null;
    }

    /** A native tree replaces its bed with a log while keeping the old soil component.
     * Only Dig may take that log, once the stem above has been removed. The soil itself
     * is never recovered. An active or modified bed still stops the machine. */
    private static boolean buriedRoot(World world, Cell at) {
        var ref = at.source();
        if (ref == null || !ref.isValid() || !TreeSurvey.trunk(at.block().getId()) || at.block().isState()
                || at.fluid() != null || Blocks.type(world, at.x(), at.y() + 1, at.z()) != BlockType.EMPTY
                || BlockModule.getBlockEntity(world, at.x(), at.y() + 1, at.z()) != null) return false;
        var live = ref.getStore().getArchetype(ref);
        if (live.count() != 2 || !live.contains(BlockModule.BlockStateInfo.getComponentType())
                || !live.contains(TilledSoilBlock.getComponentType())) return false;
        var soil = ref.getStore().getComponent(ref, TilledSoilBlock.getComponentType());
        return soil != null && !soil.isPlanted() && !soil.isFertilized() && !soil.hasExternalWater() && soil.getWateredUntil() == null;
    }

    /** Attaching a second endpoint can change the first one. Only accept a single, pristine
     * owner-stamped fixture with no pending users, attachments, special state or occupancy. */
    static boolean anchor(World world, Cell cell, UUID builder) {
        if (cell.placement() == null || cell.fluid() != null || !cell.ownerAllows(builder)
                || !PlacedBlockTracker.awake(world, cell.x(), cell.y(), cell.z())) return false;
        var space = inspect(world, cell, cell.y(), builder, Removal.DIG);
        return space != null && space.size() == 1;
    }

    /** A template may acquire live contents, windows, or a pending loot table after planning. */
    private static boolean removable(World world, Cell at, @Nullable UUID builder, Removal removal) {
        if (!supported(at.block()) || !at.unchanged(world)) return false;
        int x = at.x(), y = at.y(), z = at.z();
        var block = Blocks.withoutState(at.block());
        if (!Blocks.finish(world, x, y, z).isEmpty() || FieldPlants.plantingOnly(block.getId())) return false;
        if (FieldThorns.candidate(block.getId())) {
            if (removal != Removal.DIG || builder == null || at.fluid() != null) return false;
            // The native grower removes the entity at maturity. An active farm still needs an original
            // installation stamp and unspent clock below, just like a recently placed fishing trap.
            if (at.source() == null) return noData(world, x, y, z) && MachineFixtures.separate(world, at.pos(), block, at.rotation());
        }
        if (MachineFixtures.section(block.getId()) && removal != Removal.DIG
                && !MachineFixtures.creativeOnly(block.getId())) return false;
        if (SimpleSignals.candidate(block.getId()) && (removal != Removal.DIG || !SimpleSignals.idle(world, at))) return false;
        if (block.getBlockEntity() == null) return (noData(world, x, y, z) || removal == Removal.DIG && buriedRoot(world, at))
            && MachineFixtures.separate(world, at.pos(), block, at.rotation());
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        if (ref == null || !ref.isValid()) return false;
        // A native fixture may also have acquired components from another mod since placement.
        var template = block.getBlockEntity().getArchetype();
        var live = ref.getStore().getArchetype(ref);
        boolean machine = block.getBench() == null && BlockMotion.storageTemplate(block) == null;
        // A laser's installation marker is discarded with its host. It carries no owner or contents.
        boolean marked = live.contains(LaserEndpoint.getComponentType());
        var storage = BlockMotion.stockStorage(block);
        if (storage != null) {
            if (removal != Removal.DIG || builder == null || at.placement() == null || marked
                    || !storage.available(world, x, y, z)) return false;
            var slots = BlockMotion.storage(world, at.pos());
            if (slots == null || !slots.isEmpty() || slots.getCapacity() != BlockMotion.storageCapacity(block)) return false;
        }
        if (StockFitting.of(block.getId()) != null
                && (removal != Removal.DIG || builder == null || at.placement() == null || marked)) return false;
        if (DriveFixtures.candidate(block.getId()) && (removal != Removal.DIG || builder == null || marked)) return false;
        if (SimpleSignals.secured(block.getId()) && (builder == null || at.placement() == null || marked)) return false;
        if (!live.contains(template) || !live.contains(BlockModule.BlockStateInfo.getComponentType())) return false;
        // A hand-placed device, chest or bench may carry the native builder UUID.
        // Only that builder may recover it. All other unrecognized components still veto the cut.
        if (!at.ownerAllows(builder)) return false;
        int expected = template.count() + 1 + (at.placement() == null ? 0 : 1);
        if (SurvivalFixtures.ITEMS.contains(block.getId())) {
            return removal == Removal.DIG && live.count() == expected + 1
                && SurvivalFixtures.removable(world, at, ref, builder);
        }
        if (live.count() != expected + (marked ? 1 : 0)) return false;
        if (template.contains(FarmingBlock.getComponentType())) {
            return FieldSeeds.cap(block) || TreeGrowth.ready(world, x, y, z);
        }
        if (template.contains(TilledSoilBlock.getComponentType())) {
            var soil = ref.getStore().getComponent(ref, TilledSoilBlock.getComponentType());
            return soil != null && !soil.isPlanted() && !soil.isFertilized() && !soil.hasExternalWater()
                && soil.getWateredUntil() == null;
        }
        if (template.contains(RespawnBlock.getComponentType())) {
            if (template.count() == 2) {
                var companion = ref.getStore().getComponent(ref, CompanionBlockSpawnerBlock.getComponentType());
                if (companion == null || companion.hasMarker() || companion.getClaimedByBlock() != null) return false;
            }
            var bed = ref.getStore().getComponent(ref, RespawnBlock.getComponentType());
            return bed != null && bed.getOwnerUUID() == null;
        }
        if (machine) return MachineFixtures.empty(world, at, ref, builder,
            removal == Removal.DIG && FieldPower.portable(block), removal == Removal.WRENCH);
        if (at.block().getBench() != null) {
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, x, y, z);
            if (bench == null || !bench.getWindows().isEmpty() || bench.getTierLevel() > 1) return false;
            if (bench.getUpgradeItems() != null) {
                for (var upgrade : bench.getUpgradeItems()) if (!ItemStack.isEmpty(upgrade)) return false;
            }
            var work = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x, y, z);
            if (work == null) return Blocks.template(at.block(), ProcessingBenchBlock.getComponentType()) == null;
            // Fuel-free processing benches (Tannery and Salvage) auto-enable even before the
            // first deposit. Their empty idle state has no switch, fuel, recipe or work to lose.
            var settings = work.getProcessingBench();
            boolean automatic = settings != null && !settings.shouldAllowNoInputProcessing()
                && (settings.getFuel() == null || settings.getFuel().length == 0);
            return (!work.isActive() || automatic) && work.getFuelTime() == 0 && work.getInputProgress() == 0
                && work.getRecipe() == null && work.getItemContainer() != null && work.getItemContainer().isEmpty();
        }
        var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
        return box != null && (box.getDroplist() == null || box.getDroplist().isBlank())
            && box.getWindows().isEmpty() && box.getItemContainer() != null && box.getItemContainer().isEmpty();
    }

    static boolean noData(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null || BlockModule.getBlockEntity(world, x, y, z) != null) return false;
        var data = section.getStore().getComponent(section, BlockComponentSection.getComponentType());
        return data == null || !data.hasBlockComponents(ChunkUtil.indexBlock(x, y, z));
    }

    /** A soft plant can have a second cell, a dormant owner or a fixture mounted on it.
     * Only the plant's own footprint is exempt from the neighbouring support checks. */
    public static boolean independentPlant(World world, long pos, BlockType plant, LongSet shape) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!noData(world, x, y, z) || BlockMotion.partOfLoad(world, pos) || plant.getMaterial() == BlockMaterial.Solid
                && (BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP)))) return false;
        for (var face : BlockFace.VALUES) {
            var d = face.getDirection();
            int nx = x - d.x(), ny = y - d.y(), nz = z - d.z();
            if (shape.contains(BlockPos.pack(nx, ny, nz))) continue;
            var other = Blocks.type(world, nx, ny, nz);
            if (other == null || other.isUnknown()) return false;
            if (other == BlockType.EMPTY) continue;
            // Mature sunflowers and lavender lose their farm component. Keep cultivated beds intact.
            if (face == BlockFace.UP && Blocks.template(other, TilledSoilBlock.getComponentType()) != null) return false;
            if (face == BlockFace.DOWN && (other.getBlockEntity() != null || !noData(world, nx, ny, nz))
                    || mounted(world, nx, ny, nz, other, pos)
                    || dependsOnPlant(world, nx, ny, nz, other, face, pos, plant)) return false;
        }
        return true;
    }

    /** Some wild flowers accept a solid wall as an alternative to soil. Test the actual face of
     * the proposed support so side-by-side flowers cannot hold each other up across empty space. */
    private static boolean dependsOnPlant(World world, int x, int y, int z, BlockType other, BlockFace face,
                                          long pos, BlockType plant) {
        int rotation = Blocks.rotation(world, x, y, z).index();
        if (!BlockMotion.dependsOn(world, x, y, z, other, rotation, face, plant)) return false;
        if (!other.getId().startsWith("Plant_") || other.getBlockEntity() != null || other.getFarming() != null
                || !other.hasSupport()) return true;
        var support = other.getSupport(rotation);
        var rules = support == null ? null : support.get(face);
        if (rules == null || rules.length == 0) return true;
        int px = BlockPos.x(pos), py = BlockPos.y(pos), pz = BlockPos.z(pos);
        long root = Blocks.origin(world, px, py, pz);
        var offset = new Vector3i(px - BlockPos.x(root), py - BlockPos.y(root), pz - BlockPos.z(root));
        var surfaces = plant.getSupporting(Blocks.rotation(world, px, py, pz).index());
        for (var rule : rules) {
            if (rule.getSupport() != RequiredBlockFaceSupport.Match.REQUIRED || rule.getFaceType() == null || surfaces != null
                    && BlockPhysicsUtil.doesMatchFaceType(offset, rule.getFaceType(), BlockFace.flip(face), surfaces)) return true;
        }
        return false;
    }

    /** Circuitry attachments follow their mounting face even when the host is powered off or unbuilt. */
    private static boolean mounted(World world, int x, int y, int z, BlockType block, long support) {
        var id = Blocks.withoutState(block).getId();
        if (!FieldMount.fitting(id) && !FieldMount.connector(id)) return false;
        var out = MachineModule.outward(world, x, y, z);
        var side = FieldMount.connector(id) ? out : out.opposite();
        return BlockPos.offset(BlockPos.pack(x, y, z), side) == support;
    }

    /** Empty liquid cells may still be reserved, occupied or part of a larger structure. */
    static boolean freeLiquid(World world, Cell at) {
        return at.fluid() != null && at.block() == BlockType.EMPTY && at.unchanged(world)
            && Blocks.base(world, at.x(), at.y(), at.z()) == at.pos() && noData(world, at.x(), at.y(), at.z())
            && !BlockMotion.occupied(world, at.pos());
    }

    /** Discard only liquid that was part of the approved job. A pure fluid stroke has no drops. */
    static boolean clearLiquids(World world, List<Cell> footprint) {
        boolean changed = false;
        for (var cell : footprint) {
            if (cell.fluid() == null) continue;
            var now = new Cell(cell.pos(), BlockType.EMPTY, cell.fluid(), cell.level());
            if (freeLiquid(world, now) && Fluids.set(world, cell.x(), cell.y(), cell.z(), null, 0)) changed = true;
        }
        return changed;
    }

    private static boolean inside(FieldMachine field, long pos) {
        return !field.framed() || field.area.containsColumn(pos);
    }

    /** Direct installation and an automated arm share the complete Archive body and integral crown. */
    @Nullable
    public static long[] archiveSite(World world, long origin, RotationTuple turn) {
        var archive = BlockType.getAssetMap().getAsset(ArcaneMachines.GRAND);
        if (archive == null || turn == null || Blocks.rotate(turn, 0, 1, 0).y != 1) return null;
        var cells = place(world, null, new Cell(origin, BlockType.EMPTY), archive, turn);
        if (cells == null || cells.size() != 32) return null;
        return cells.stream().mapToLong(Cell::pos).toArray();
    }

    @Nullable
    static List<Cell> place(World world, @Nullable FieldMachine machine, Cell at, BlockType type, RotationTuple turn) {
        if (BlockMotion.stockStorage(type) != null && (machine == null || machine.builder == null)) return null;
        if (StockFitting.of(type.getId()) != null && (machine == null || machine.builder == null)) return null;
        if (DriveFixtures.candidate(type.getId()) && (machine == null || machine.builder == null)) return null;
        if (SimpleSignals.secured(type.getId()) && (machine == null || machine.builder == null)) return null;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null || !MachineFixtures.separate(world, at.pos(), type, turn)
                || type.getFarming() == null && !FieldMount.valid(world, at.pos(), type, turn)) return null;
        var shape = new LongLinkedOpenHashSet();
        shape.add(at.pos());
        if (ArcaneMachines.GRAND.equals(type.getId())) {
            var assembly = Assembly.of(type);
            if (assembly == null) return null;
            for (var spot : assembly.blueprint().spots()) shape.add(spot.at(at.pos(), turn));
        }
        if (boxes.protrudesUnitBox()) {
            FillerBlockUtil.forEachFillerBlock(boxes.get(turn.index()),
                (dx, dy, dz) -> shape.add(BlockPos.offset(at.pos(), dx, dy, dz)));
        }
        if (FieldMount.singleDoor(type.getId()) && !singleLeaf(shape, at.pos())) return null;
        var cells = new ArrayList<Cell>();
        for (long pos : shape) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (y < 1 || machine != null && !inside(machine, pos) || Blocks.type(world, x, y, z) != BlockType.EMPTY
                    || Blocks.base(world, x, y, z) != pos || !noData(world, x, y, z)
                    || Fluids.fluid(world, x, y, z) != null || BlockMotion.occupied(world, pos)) return null;
            cells.add(new Cell(pos, BlockType.EMPTY));
        }
        if (CoopFixtures.ID.equals(type.getId())
                && (machine == null || !CoopFixtures.clear(world, at, type, machine.builder))) return null;
        return List.copyOf(cells);
    }

    /** One upright leaf, including its own upper filler. Never accept a partial or enlarged model. */
    private static boolean singleLeaf(LongLinkedOpenHashSet cells, long base) {
        return cells.size() == 2 && cells.contains(base) && cells.contains(BlockPos.offset(base, Direction.UP));
    }

    @Nullable
    static List<Cell> dig(World world, FieldMachine machine, Cell at, int top) {
        var cells = inspect(world, at, top, machine.builder, Removal.DIG);
        if (cells == null) return null;
        for (var cell : cells) if (!inside(machine, cell.pos())) return null;
        return cells;
    }

    static boolean stillClear(World world, FieldMachine machine, FieldWork.Job job) {
        var spaces = job.footprint();
        var current = dig(world, machine, job.at(), spaces.getFirst().y());
        // A clear-liquid job may also contain cells above the fixture.
        return current != null && current.size() <= spaces.size()
            && current.equals(spaces.subList(spaces.size() - current.size(), spaces.size()));
    }

    /** A hand-fired burst only checks native containers and benches through this path. */
    @Nullable
    public static Fixture laser(World world, long pos, BlockType type) {
        return laser(world, pos, type, null);
    }

    @Nullable
    public static Fixture laser(World world, long pos, BlockType type, @Nullable UUID operator) {
        if (type.getBench() == null && BlockMotion.storageTemplate(type) == null) return null;
        return player(world, pos, type, operator);
    }

    /** Installed lasers may also cut bare, disconnected devices. An incomplete power receiver can
     * lose its public port, so check the template as well as the currently exposed capability. */
    @Nullable
    public static Fixture optical(World world, long pos, BlockType type, @Nullable UUID operator) {
        var block = Blocks.withoutState(type);
        if (block == null || MachineFixtures.creativeOnly(block.getId()) || WorkArea.MARKER.equals(block.getId())
                || EnergyLookup.connects(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), null)) return null;
        if (block.getBlockEntity() == null) {
            if (operator == null || block.getBench() != null || !HarvestLoot.specimen(block)) return null;
            return player(world, pos, type, operator, Removal.OPTICAL);
        }
        if (!MachineFixtures.supported(block) && block.getBeds() == null) return laser(world, pos, type, operator);
        if (operator == null) return null;
        var schema = block.getBlockEntity().getArchetype();
        for (int i = schema.getMinIndex(); i < schema.length(); i++) {
            var entry = schema.get(i);
            if (entry == null) continue;
            var kind = entry.getTypeClass();
            if (kind == EnergyCable.class || EnergyStorage.class.isAssignableFrom(kind)) return null;
        }
        return player(world, pos, type, operator);
    }

    /** Only origins that can be recovered by a single native break. The tool must also check
     * power, reach, liquids and claims across the returned footprint and its mounting contacts. */
    @Nullable
    public static Fixture player(World world, long pos, BlockType type, @Nullable UUID builder) {
        return player(world, pos, type, builder, Removal.TOOL);
    }

    /** A deliberate hand disconnection can split an empty line. Automatic tools never get this path. */
    @Nullable
    public static Fixture wrench(World world, long pos, BlockType type, UUID builder) {
        var block = Blocks.withoutState(type);
        if (block == null || builder == null) return null;
        return switch (block.getId()) {
            case "Circuitry_Cable", "Circuitry_Advanced_Cable", "Circuitry_Ultimate_Cable",
                 "Circuitry_Framed_Cable", "Circuitry_Framed_Advanced_Cable", "Circuitry_Framed_Ultimate_Cable",
                 "Circuitry_Cable_Duct", "Circuitry_Advanced_Cable_Duct", "Circuitry_Ultimate_Cable_Duct",
                 "Circuitry_Item_Pipe", "Circuitry_Framed_Item_Pipe", "Circuitry_Glass_Item_Pipe", "Circuitry_Item_Pipe_Duct",
                 "Circuitry_Fluid_Pipe", "Circuitry_Framed_Fluid_Pipe", "Circuitry_Fluid_Pipe_Duct",
                 "Circuitry_Machine_Frame" -> player(world, pos, type, builder, Removal.WRENCH);
            default -> null;
        };
    }

    @Nullable
    private static Fixture player(World world, long pos, BlockType type, @Nullable UUID builder, Removal removal) {
        var block = Blocks.withoutState(type);
        if (block == null) return null;
        boolean installed = block.getBlockEntity() != null;
        if (!installed && removal != Removal.OPTICAL) return null;
        var at = Cell.read(world, pos, type);
        // Stateless decorations have no entity to carry an installation marker. Bind their
        // stroke to the loaded section and live cells, never to a replacement after reload.
        var source = installed ? at.source() : Blocks.sectionRef(world, at.x(), at.y(), at.z());
        if (source == null) return null;
        var cells = inspect(world, at, at.y(), builder, removal);
        if (cells == null) return null;
        FieldMount fitting = null;
        if (FieldMount.attached(world, at)) {
            fitting = FieldMount.removal(world, at, Direction.NORTH);
            if (fitting == null) return null;
        }
        return new Fixture(source, at.rotation(), cells.stream().map(Cell::pos).toList(), fitting, installed, at.placement());
    }

    public record Fixture(Ref<ChunkStore> source, RotationTuple rotation, List<Long> spaces, @Nullable FieldMount mount,
                          boolean installed, @Nullable PlacedByInteractionComponent placement) {
        public List<Long> supports() {
            return mount == null ? List.of() : mount.supports().stream().map(Cell::pos).toList();
        }

        public boolean same(@Nullable Fixture next) {
            return next != null && source.isValid() && source == next.source && equals(next);
        }

        public boolean consult(World world, PlayerRef owner, ItemStack tool) {
            var actor = owner.getReference();
            if (actor == null || !source.isValid()) return false;
            if (mount != null) for (var pad : mount.supports()) {
                if (!pad.unchanged(world) || !MachineActor.use(world, actor, pad.pos(), InteractionType.Use, tool)) return false;
            }
            for (long pos : spaces) {
                var block = FieldWork.block(world, pos);
                if (owner.getReference() != actor || !source.isValid() || block == null) return false;
                var cell = Cell.read(world, pos, block);
                boolean crown = cell.source() != null && cell.source() != source
                    && MachineFixtures.crown(world, Blocks.base(world, cell.x(), cell.y(), cell.z()), pos);
                if (!FieldContacts.breakAllowed(world, actor, tool, cell, crown)) return false;
            }
            return true;
        }
    }

    @Nullable
    private static List<Cell> inspect(World world, Cell at, int top, @Nullable UUID builder, Removal removal) {
        if (!removable(world, at, builder, removal) || FieldWork.occupied(world, at, Math.max(2, top - at.y() + 1))) return null;
        var shape = new LongLinkedOpenHashSet(Blocks.spaces(world, at.x(), at.y(), at.z()));
        if (FieldMount.singleDoor(Blocks.withoutState(at.block()).getId()) && !singleLeaf(shape, at.pos())) return null;
        var cells = new ArrayList<Cell>();
        for (long pos : shape) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var current = Blocks.type(world, x, y, z);
            if (current == null || current.isUnknown() || Blocks.base(world, x, y, z) != at.pos()
                    || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(current)
                    || pos != at.pos() && !noData(world, x, y, z) && !MachineFixtures.crown(world, at.pos(), pos)
                    || BlockMotion.occupied(world, pos)
                    || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;
            for (var face : BlockFace.VALUES) {
                var d = face.getDirection();
                int nx = x - d.x(), ny = y - d.y(), nz = z - d.z();
                if (shape.contains(BlockPos.pack(nx, ny, nz))) continue;
                var neighbour = Blocks.type(world, nx, ny, nz);
                if (neighbour == null || neighbour.isUnknown() || neighbour != BlockType.EMPTY && (
                        face == BlockFace.DOWN && !(pos == at.pos()
                            && FieldMount.support(world, at, at.block(), at.rotation()) == Direction.UP)
                        || DriveFixtures.attached(world, pos, neighbour)
                        || attachedStorage(world, pos, neighbour)
                        || mounted(world, nx, ny, nz, neighbour, pos)
                        || BlockMotion.dependsOn(world, nx, ny, nz, neighbour, Blocks.rotation(world, nx, ny, nz).index(),
                            face, at.block())
                            && !(removal == Removal.DIG && ny == y && (neighbour == at.block()
                                || (at.block().getId() + "_Full").equals(neighbour.getId())) && buriedRoot(world, at)
                                && groundedRoot(world, nx, ny, nz, neighbour)))) {
                    return null;
                }
            }
            cells.add(Cell.read(world, pos, current));
        }
        return List.copyOf(cells);
    }

    /** Some planted trees grow side roots. A trunk on its own full floor has independent
     * support even if it can also hang from the trunk being dug. Never unlink a hanging root. */
    private static boolean groundedRoot(World world, int x, int y, int z, BlockType trunk) {
        if (y <= 0 || !noData(world, x, y, z) || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z)) return false;
        var rules = trunk.getSupport(Blocks.rotation(world, x, y, z).index());
        var down = rules == null ? null : rules.get(BlockFace.DOWN);
        if (down == null || down.length != 1 || !"Full".equals(down[0].getFaceType())
                || down[0].getTagId() != null || down[0].getBlockTypeId() != null || down[0].getBlockSetId() != null) return false;
        var floor = Blocks.type(world, x, y - 1, z);
        if (floor == null || floor == BlockType.EMPTY || floor.isUnknown()) return false;
        var faces = floor.getSupporting(Blocks.rotation(world, x, y - 1, z).index());
        return faces != null && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.UP, faces);
    }
}
