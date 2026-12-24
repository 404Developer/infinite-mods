package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One owner-authorized cell. Deliver the reserved drops and charge only for committed removals. */
final class LaserBreaks {
    private static final int FIXTURE_FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
    private static final int FLAGS = FIXTURE_FLAGS | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

    // Keep the mining list separate from the generator's host rules. Never match a building material by prefix.
    private static final Set<String> ROCK = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Slate", "Rock_Shale",
        "Rock_Sandstone", "Rock_Marble", "Rock_Calcite", "Rock_Chalk", "Rock_Lime", "Rock_Volcanic",
        "Rock_Quartzite", "Rock_Sandstone_Red", "Rock_Sandstone_White", "Rock_Aqua", "Rock_Magma_Cooled");
    private static final Set<String> COBBLE_ONLY = Set.of("Rock_Ledge_Cobble", "Rock_Peach_Cobble",
        "Rock_Dawnstone_Cobble", "Rock_Runic_Cobble");
    private static final Set<String> SOIL = Set.of("Soil_Dirt", "Soil_Dirt_Cold", "Soil_Dirt_Dry", "Soil_Dirt_Wet",
        "Soil_Dirt_Burnt", "Soil_Dirt_Lush", "Soil_Clay", "Soil_Mud", "Soil_Gravel",
        "Soil_Sand", "Soil_Sand_Red", "Soil_Sand_White", "Soil_Sand_Ashen", "Soil_Gravel_Sand_White",
        "Soil_Quartzite_Gravel", "Soil_Ash");
    private static final Set<String> GRASS = Set.of("Soil_Grass", "Soil_Grass_Burnt", "Soil_Grass_Cold",
        "Soil_Grass_Deep", "Soil_Grass_Dry", "Soil_Grass_Full", "Soil_Grass_Sunny", "Soil_Grass_Wet");
    private static final String COBBLE = "_Cobble";

    private LaserBreaks() {}

    /** Single-item recipes. A seam or node yields the ore itself, never another placeable source. */
    @Nullable
    static String product(@Nullable String block) {
        if (block == null || block.isEmpty()) return null;
        var metal = Deposits.candidate(block);
        if (metal != null) return Deposits.product(metal);
        String refined = BeamMaterials.refine(block);
        if (refined != null) return refined;
        if (COBBLE_ONLY.contains(block)) return block;
        if (ROCK.contains(block)) return block + COBBLE;
        if (block.endsWith(COBBLE) && ROCK.contains(block.substring(0, block.length() - COBBLE.length()))) return block;
        if (GRASS.contains(block)) return "Soil_Dirt";
        return SOIL.contains(block) ? block : null;
    }

    @Nullable
    static MiningTargets.Preview preview(World world, long pos, MiningMachine machine) {
        return preview(world, pos, machine, machine.plan.owner);
    }

    @Nullable
    static MiningTargets.Preview preview(World world, long pos, MiningMachine machine, @Nullable UUID operator) {
        var target = inspect(world, pos, machine, operator);
        if (target != null) return new MiningTargets.Preview(target.product(), target.fits(machine), target.fixture());
        if (LaserCrops.young(world, pos, machine)) return MiningTargets.Preview.GROWING;
        return LaserCrops.preview(world, pos, machine);
    }

    private record Target(Ref<ChunkStore> ref, BlockSection section, short revision, BlockType type,
                          int rotation, int fluid, int level, HarvestLoot loot, @Nullable FieldFixtures.Fixture fixture) {
        String product() { return loot.maximum().isEmpty() ? "" : loot.maximum().getFirst().getItemId(); }

        boolean fits(MiningMachine machine) {
            // A table wider than all three trays can still run from empty. Deliver any excess at the controller.
            if (machine.output().isEmpty()) return true;
            var copy = new SimpleItemContainer(machine.output().getCapacity());
            Containers.copy(machine.output(), copy);
            return loot.reserve(ContainerPort.of(copy), machine::voids);
        }
    }

    /** A hit on any model cell must identify a single, complete fixture in loaded sections. */
    @Nullable
    private static Target inspect(World world, long pos, MiningMachine machine, @Nullable UUID operator) {
        if (!world.isInThread() || BlockPos.y(pos) < 1) return null;
        long origin = Blocks.origin(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        int x = BlockPos.x(origin), y = BlockPos.y(origin), z = BlockPos.z(origin);
        if (y < 1) return null;
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return null;
        var store = ref.getStore();
        var section = store.getComponent(ref, BlockSection.getComponentType());
        int index = ChunkUtil.indexBlock(x, y, z);
        if (section == null || section.get(index) == BlockType.EMPTY_ID
                || section.getFiller(index) != FillerBlockUtil.NO_FILLER) return null;
        var type = BlockType.getAssetMap().getAsset(section.get(index));
        if (type == null || type.isUnknown() || type.getFarming() != null) return null;
        var base = Blocks.withoutState(type);
        if (base == null || base.isUnknown() || base.getFarming() != null || BeamMaterials.TARGET.equals(base.getId())) return null;
        // A flower loses its farming component at maturity. A Harvest lens must pick it
        // through the crop path instead of cutting the newly placed flower for petals.
        if (machine.spareYoung() && HarvestCrops.matches(HarvestCrops.ALL, type)) return null;
        FieldFixtures.Fixture fixture = null;
        HarvestLoot loot;
        if (base.getBlockEntity() != null || base.getBench() != null || type.isState()
                || type.getMaterial() != BlockMaterial.Solid || !WorkBlocks.ordinary(type) && product(type.getId()) == null
                || type.hasSupport() && BlockMotion.mount(type, Blocks.rotation(world, x, y, z)) != null) {
            fixture = FieldFixtures.optical(world, origin, type, operator);
            if (fixture == null || !fixture.spaces().contains(pos) || !inside(world, machine, pos, fixture)) return null;
            // Retain the live model and revision for validation. Passive shapes drop the base item.
            loot = fixture.installed() ? HarvestLoot.inspect(base, false, 0)
                : machine.specimen() ? HarvestLoot.single(base.getId(), 0) : HarvestLoot.digging(base, 0);
        } else {
            if (origin != pos) return null;
            loot = loot(type, machine);
        }
        if (loot == null || loot.maximum().isEmpty() && (fixture == null || fixture.installed())) return null;
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || BlockBreaking.hardness(type) < 0 || Blocks.base(world, x, y, z) != origin
                || Assemblies.parts(world, origin).length != 0) return null;
        if (fixture == null) {
            var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
            var data = store.getComponent(ref, BlockComponentSection.getComponentType());
            if (bounds == null || bounds.protrudesUnitBox() || data != null && data.hasBlockComponents(index)
                    || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
            if (!independent(world, x, y, z, type) || BlockMotion.occupied(world, pos)
                    || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;
        }
        var fluid = store.getComponent(ref, FluidSection.getComponentType());
        return new Target(ref, section, section.getLocalChangeCounter(), type, section.getRotationIndex(index),
            fluid == null ? Fluid.EMPTY_ID : fluid.getFluidId(index), fluid == null ? 0 : fluid.getFluidLevel(index), loot, fixture);
    }

    private static boolean inside(World world, MiningMachine machine, long contact, FieldFixtures.Fixture fixture) {
        var run = machine.plan.run;
        if (run == null) return true; // A Link Tool preview cannot authorize a cut.
        var area = machine.locked() ? WorkArea.find(world, run.pos(), run.front(), 2, MiningTargets.BORDER) : null;
        for (long cell : fixture.spaces()) {
            long dx = BlockPos.x(cell) - BlockPos.x(run.pos()), dy = BlockPos.y(cell) - BlockPos.y(run.pos());
            long dz = BlockPos.z(cell) - BlockPos.z(run.pos());
            if (cell == run.pos() || BlockPos.y(cell) < 1) return false;
            if (area != null) {
                int below = BlockPos.y(area.first()) - BlockPos.y(cell);
                if (!area.containsColumn(cell) || below < 0 || below > machine.plan.depth) return false;
            } else if (dx * dx + dy * dy + dz * dz > MiningTargets.RANGE * MiningTargets.RANGE
                    || machine.radius() > 0 && !LaserTools.inCube(run.pos(), run.front(), machine, contact, cell)) return false;
        }
        return true;
    }

    private static boolean permitted(World world, MiningMachine machine, MiningTargets.Site site, Target target) {
        if (target.fixture == null) return true;
        if (!LaserOperator.supports(world, machine, site)) return false;
        for (long pos : target.fixture.spaces()) {
            if (pos != site.pos() && !LaserOperator.allowed(world, machine, pos, MachinePermissions.Kind.BREAK, site.product()))
                return false;
        }
        return true;
    }

    @Nullable
    private static HarvestLoot loot(BlockType type, MiningMachine machine) {
        String id = type.getId();
        if (!WorkBlocks.ordinary(type) && product(id) == null) return null;
        if (machine.specimen() && HarvestLoot.specimen(type)) return HarvestLoot.single(id, 0);
        String refined = BeamMaterials.refine(id);
        if (refined != null) return new HarvestLoot(
            java.util.List.of(new ItemStack(refined, 1 + machine.yieldLevel())), null, 0, false);
        if (id.startsWith("Circuitry_") && product(id) != null) {
            return HarvestLoot.mined(id, product(id), machine.yieldLevel());
        }
        return HarvestLoot.inspect(type, false, machine.yieldLevel());
    }

    /** A neighbour's support rules are in its own rotated frame, including diagonal attachments. */
    private static boolean independent(World world, int x, int y, int z, BlockType target) {
        for (var face : BlockFace.VALUES) {
            var d = face.getDirection();
            int nx = x - d.x(), ny = y - d.y(), nz = z - d.z();
            var ref = Blocks.sectionRef(world, nx, ny, nz);
            if (ref == null) return false;
            var section = ref.getStore().getComponent(ref, BlockSection.getComponentType());
            int index = ChunkUtil.indexBlock(nx, ny, nz);
            if (section == null) return false;
            int id = section.get(index);
            if (id == BlockType.EMPTY_ID) continue;
            var next = BlockType.getAssetMap().getAsset(id);
            if (next == null || next.isUnknown()
                    || BlockMotion.dependsOn(world, nx, ny, nz, next, section.getRotationIndex(index), face, target)) {
                return false;
            }
            if (face == BlockFace.DOWN) {
                // A hanging crystal is supported by its seed, never the other way round.
                if (BeamMaterials.LARGE.equals(target.getId()) && BeamMaterials.seed(next)) continue;
                // Even a fixture without a support rule must keep the floor under it.
                var data = ref.getStore().getComponent(ref, BlockComponentSection.getComponentType());
                if (product(next.getId()) == null && !WorkBlocks.ordinary(next) || next.getFallingBlockSettings() != null
                        || next.getBlockEntity() != null || data != null && data.hasBlockComponents(index)
                        || BlockModule.getBlockEntity(world, nx, ny, nz) != null) return false;
            }
        }
        return true;
    }

    /** The owner's event can veto, redirect, replace the target or change the machine. Trust no old survey afterwards. */
    static boolean cut(World world, long controller, MiningMachine machine, MiningTargets.Site site,
                       PlayerRef owner, List<ItemStack> collected, BooleanSupplier stillValid) {
        if (!world.isInThread() || !machine.running() || machine.plan.run.pos() != controller
                || !owner.getUuid().equals(machine.plan.owner) || controller == site.pos()) return false;
        var actor = owner.getReference();
        var entities = world.getEntityStore().getStore();
        if (actor == null || !actor.isValid() || actor.getStore() != entities) return false;
        long pos = site.pos();
        var before = inspect(world, pos, machine, machine.plan.owner);
        if (site.fixture() != null && (before == null || !site.fixture().same(before.fixture))) return false;
        if (before == null) return LaserCrops.cut(world, controller, machine, site, owner, collected, stillValid);
        if (!before.type.getId().equals(site.metal()) || !before.product().equals(site.product())
                || !before.fits(machine) || !permitted(world, machine, site, before) || !stillValid.getAsBoolean()) return false;

        long origin = before.fixture == null ? pos : before.fixture.spaces().getFirst();
        int x = BlockPos.x(origin), y = BlockPos.y(origin), z = BlockPos.z(origin);
        var tool = new ItemStack(MiningMachines.LASER);
        var grid = world.getChunkStore();
        boolean allowed = before.fixture != null ? before.fixture.consult(world, owner, tool) : QuarryGround.checkBreak(world, pos, () -> {
            var event = new BreakBlockEvent(grid, tool, new Vector3i(x, y, z), before.type);
            entities.invoke(actor, event);
            return !event.isCancelled() && event.getChunkGrid() == grid && new Vector3i(x, y, z).equals(event.getTargetBlock())
                && event.getBlockType() == before.type && tool.equals(event.getItemInHand());
        });
        if (!allowed || !actor.isValid() || actor != owner.getReference() || actor.getStore() != entities
                || !owner.getUuid().equals(machine.plan.owner) || !permitted(world, machine, site, before) || !stillValid.getAsBoolean()
                || before.fixture != null && !before.fixture.source().isValid()
                || !before.fits(machine) || !before.equals(inspect(world, pos, machine, machine.plan.owner))) return false;

        var drops = before.loot.roll();
        // Permission already fired. Keep ordinary neighbour updates, suppress a second break or loose drop.
        if (!BlockOperations.setBlock(grid, before.ref, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, before.fixture == null ? FLAGS : FIXTURE_FLAGS)) return false;
        if (before.fixture == null) QuarryGround.protect(world, pos);
        else for (long part : before.fixture.spaces()) QuarryGround.protect(world, part);
        for (var stack : drops) if (!machine.voids(stack.getItemId())) collected.add(stack);
        return true;
    }
}
