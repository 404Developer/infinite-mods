package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A Weed Killer contact is one whole plant, even when the wave first touches its tip. */
record WildPlant(BlockType type, long root, LongSet spaces, List<Cell> cells) {
    private static boolean tagged(BlockType type, String tag) {
        int index = AssetRegistry.getTagIndex(tag);
        return index != AssetRegistry.TAG_NOT_FOUND && type.hasTag(index);
    }

    private static boolean eligible(BlockType type) {
        if (type == BlockType.EMPTY || type.isUnknown() || type.getFarming() != null || type.getBlockEntity() != null
                || type.getTickProcedure() != null || type.getBench() != null || type.getExplosionConfig() != null
                || type.getGathering() == null || !type.getGathering().isSoft() || BlockBreaking.hardness(type) < 0) return false;
        // The native blue orchid has one transient light state. Never generalize this to farming stages.
        if (type.isState()) return "Light".equals(type.getCurrentInteractionState())
            && "Plant_Flower_Orchid_Blue".equals(Blocks.withoutState(type).getId());
        String id = type.getId();
        // Some furniture shares a plant family. Mature crops can also lose their farming component.
        if (!id.startsWith("Plant_") || id.startsWith("Plant_Crop_")) return false;
        if (id.equals("Plant_Cactus_Flower") || tagged(type, "Family=Flower") || tagged(type, "Family=Petals")
                || tagged(type, "Family=Grass")) return true;
        // Soft ground cover and hanging growth only. Leave fruit, tree canopies, trunks and solid building stock.
        if (!Blocks.isClear(type)) return false;
        // The base vine and dark green cave moss lack their siblings' family tags.
        return id.equals("Plant_Vine") || id.equals("Plant_Moss_Cave_Green_Dark")
            || tagged(type, "Family=Bush") || tagged(type, "Family=Bramble")
            || tagged(type, "Family=Reeds") || tagged(type, "Family=Vine") || tagged(type, "Family=Seaweed")
            || tagged(type, "Family=Moss") || tagged(type, "SubType=Roots")
            || id.startsWith("Plant_Leaves_") && id.endsWith("_Floor")
            || id.startsWith("Plant_Weed_") || id.startsWith("Plant_Thorn_");
    }

    @Nullable
    static WildPlant find(World world, long contact) {
        int x = BlockPos.x(contact), y = BlockPos.y(contact), z = BlockPos.z(contact);
        var type = Blocks.type(world, x, y, z);
        if (type == null || !eligible(type)) return null;
        long root = Blocks.origin(world, x, y, z);
        int rx = BlockPos.x(root), ry = BlockPos.y(root), rz = BlockPos.z(root);
        if (Blocks.type(world, rx, ry, rz) != type || Assemblies.parts(world, root).length != 0) return null;
        var shape = new LongLinkedOpenHashSet(Blocks.spaces(world, rx, ry, rz));
        if (!shape.contains(contact)) return null;
        var rotation = Blocks.rotation(world, rx, ry, rz);
        var cells = new ArrayList<Cell>(shape.size());
        for (long pos : shape) {
            int px = BlockPos.x(pos), py = BlockPos.y(pos), pz = BlockPos.z(pos);
            var ref = Blocks.sectionRef(world, px, py, pz);
            var section = Blocks.section(world, px, py, pz);
            if (ref == null || section == null || Blocks.type(world, px, py, pz) != type
                    || Blocks.origin(world, px, py, pz) != root || !rotation.equals(Blocks.rotation(world, px, py, pz))) return null;
            cells.add(new Cell(pos, ref, section, section.getLocalChangeCounter()));
        }
        return new WildPlant(type, root, shape, cells);
    }

    private record Cell(long pos, Ref<ChunkStore> ref, BlockSection section, short revision) {
        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }
    }

    private boolean valid(World world) {
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || Assemblies.parts(world, root).length != 0) return false;
        for (var cell : cells) {
            int x = cell.x(), y = cell.y(), z = cell.z();
            if (!cell.ref.isValid() || cell.ref != Blocks.sectionRef(world, x, y, z)
                    || cell.section != Blocks.section(world, x, y, z) || cell.revision != cell.section.getLocalChangeCounter()
                    || Blocks.type(world, x, y, z) != type || Blocks.base(world, x, y, z) != root
                    || !DrillFixture.dry(world, cell.pos) || !FieldFixtures.independentPlant(world, cell.pos, type, spaces)) return false;
        }
        return true;
    }

    private boolean permitted(World world, Ref<EntityStore> actor, ItemStack tool) {
        for (var cell : cells) {
            if (!EquipmentWork.permitted(world, actor, tool, cell.x(), cell.y(), cell.z(), type)) return false;
        }
        return true;
    }

    boolean clear(World world, Ref<EntityStore> actor, ItemStack tool) {
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !valid(world) || !permitted(world, actor, tool)) return false;
        var grid = world.getChunkStore();
        for (var cell : cells) {
            if (!actor.equals(ChargeStations.live(world, player)) || !valid(world)) return false;
            var at = new Vector3i(cell.x(), cell.y(), cell.z());
            var event = new BreakBlockEvent(grid, tool, new Vector3i(at), type);
            BlockBreaks.consult(actor, event);
            if (event.isCancelled() || grid != event.getChunkGrid() || type != event.getBlockType()
                    || !at.equals(event.getTargetBlock()) || !tool.equals(event.getItemInHand())) return false;
        }
        if (!permitted(world, actor, tool) || !actor.equals(ChargeStations.live(world, player)) || !valid(world)) return false;
        // One native root edit retires the verified fillers together, without rolling plant loot.
        var base = cells.getFirst();
        if (!BlockOperations.setBlock(grid, base.ref, base.x(), base.y(), base.z(), BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK)) return false;
        for (var cell : cells) {
            if (Blocks.type(world, cell.x(), cell.y(), cell.z()) != BlockType.EMPTY
                    || Blocks.origin(world, cell.x(), cell.y(), cell.z()) != cell.pos) return false;
            QuarryGround.protect(world, cell.pos);
        }
        return true;
    }
}
