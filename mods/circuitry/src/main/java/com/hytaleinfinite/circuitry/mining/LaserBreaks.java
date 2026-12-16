package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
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
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One owner-authorized cell. The caller delivers its reserved product and pays only after removal. */
final class LaserBreaks {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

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
        if (metal != null) return "Ore_" + metal;
        if (COBBLE_ONLY.contains(block)) return block;
        if (ROCK.contains(block)) return block + COBBLE;
        if (block.endsWith(COBBLE) && ROCK.contains(block.substring(0, block.length() - COBBLE.length()))) return block;
        if (GRASS.contains(block)) return "Soil_Dirt";
        return SOIL.contains(block) ? block : null;
    }

    @Nullable
    static String product(World world, long pos) {
        var target = inspect(world, pos);
        return target == null ? null : target.product;
    }

    private record Target(Ref<ChunkStore> ref, BlockSection section, short revision, BlockType type,
                          int rotation, String product) {}

    /** Read through loaded sections only. An empty section, a filler and a sleeping inventory are all ineligible. */
    @Nullable
    private static Target inspect(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!world.isInThread() || y < 1) return null;
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return null;
        var store = ref.getStore();
        var section = store.getComponent(ref, BlockSection.getComponentType());
        int index = ChunkUtil.indexBlock(x, y, z);
        if (section == null || section.get(index) == BlockType.EMPTY_ID
                || section.getFiller(index) != FillerBlockUtil.NO_FILLER) return null;
        var type = BlockType.getAssetMap().getAsset(section.get(index));
        if (type == null || type.isUnknown() || type.isState() || type.getMaterial() != BlockMaterial.Solid
                || type.getBlockEntity() != null || type.getBench() != null || type.getFarming() != null) return null;
        String drop = product(type.getId());
        if (drop == null) return null;
        boolean ore = Deposits.candidate(type.getId()) != null;
        if (!ore && !type.isCubeDrawType()) return null;
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || BlockBreaking.hardness(type) < 0 || Blocks.base(world, x, y, z) != pos
                || Assemblies.parts(world, pos).length != 0) return null;
        var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        var data = store.getComponent(ref, BlockComponentSection.getComponentType());
        if (bounds == null || bounds.protrudesUnitBox() || data != null && data.hasBlockComponents(index)
                || BlockModule.getBlockEntity(world, x, y, z) != null || wet(ref, index)) return null;
        // Respect ordinary direct drops, including soil variants. Never roll an extra loot table.
        var breaking = type.getGathering().getBreaking();
        if (!ore && breaking != null && breaking.getItemId() != null && !breaking.getItemId().isBlank()) {
            if (breaking.getQuantity() > 1) return null;
            drop = breaking.getItemId();
        }
        var item = Item.getAssetMap().getAsset(drop);
        if (item == null || !drop.equals(item.getId()) || !independent(world, x, y, z, type)
                || BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) {
            return null;
        }
        return new Target(ref, section, section.getLocalChangeCounter(), type, section.getRotationIndex(index), drop);
    }

    private static boolean wet(Ref<ChunkStore> ref, int index) {
        var fluids = ref.getStore().getComponent(ref, FluidSection.getComponentType());
        return fluids != null && fluids.getFluidId(index) != Fluid.EMPTY_ID;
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
            if (section == null || d.lengthSquared() == 1 && wet(ref, index)) return false;
            int id = section.get(index);
            if (id == BlockType.EMPTY_ID) continue;
            var next = BlockType.getAssetMap().getAsset(id);
            if (next == null || next.isUnknown() || BlockMotion.dependsOn(next, section.getRotationIndex(index), face, target)) {
                return false;
            }
            if (face == BlockFace.DOWN) {
                // Even a fixture without a support rule must keep the floor under it.
                var data = ref.getStore().getComponent(ref, BlockComponentSection.getComponentType());
                if (product(next.getId()) == null || next.getFallingBlockSettings() != null
                        || next.getBlockEntity() != null || data != null && data.hasBlockComponents(index)
                        || BlockModule.getBlockEntity(world, nx, ny, nz) != null) return false;
            }
        }
        return true;
    }

    /** The owner's event can veto, redirect, replace the target or change the machine. Trust no old survey afterwards. */
    static boolean cut(World world, long controller, MiningMachine machine, MiningTargets.Site site,
                       PlayerRef owner, BooleanSupplier stillValid) {
        if (!world.isInThread() || !machine.running() || machine.plan.run.pos() != controller
                || !owner.getUuid().equals(machine.plan.owner) || controller == site.pos()) return false;
        var actor = owner.getReference();
        var entities = world.getEntityStore().getStore();
        if (actor == null || !actor.isValid() || actor.getStore() != entities) return false;
        long pos = site.pos();
        var before = inspect(world, pos);
        if (before == null || !before.type.getId().equals(site.metal()) || !before.product.equals(site.product())
                || !machine.canCollect(before.product) || !stillValid.getAsBoolean()) return false;

        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var tool = new ItemStack(MiningMachines.LASER);
        var grid = world.getChunkStore();
        var event = new BreakBlockEvent(grid, tool, new Vector3i(x, y, z), before.type);
        boolean allowed = QuarryGround.checkBreak(world, pos, () -> {
            entities.invoke(actor, event);
            return !event.isCancelled() && event.getChunkGrid() == grid && new Vector3i(x, y, z).equals(event.getTargetBlock())
                && event.getBlockType() == before.type && tool.equals(event.getItemInHand());
        });
        if (!allowed || !actor.isValid() || actor != owner.getReference() || actor.getStore() != entities
                || !owner.getUuid().equals(machine.plan.owner) || !stillValid.getAsBoolean()
                || !machine.canCollect(before.product) || !before.equals(inspect(world, pos))) return false;

        // Permission already fired. Keep ordinary neighbour updates, suppress a second break or loose drop.
        if (!BlockOperations.setBlock(grid, before.ref, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, FLAGS)) return false;
        QuarryGround.protect(world, pos);
        return before.ref.isValid() && before.section.get(x, y, z) == BlockType.EMPTY_ID;
    }
}
