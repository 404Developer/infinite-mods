package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import java.util.Set;

/** Every approved anchor has a matching item and a known footprint. */
final class BlueprintMaterials {
    private BlueprintMaterials() {}

    // Explicit opt-in. In particular, never capture piston extensions, hidden parts, moving trains or
    // a machine whose item requires a separate placement interaction to build its entire assembly.
    private static final Set<String> MACHINES = Set.of(
        "Adjustable_Chain_Drive", "Analog_Lever", "Apiary", "Cauldron", "Basin", "Belt_Side_Table",
        "Belt_Tunnel", "Blueprint_Printer", "Boiler_Gauge", "Burner",
        "Chain_Drive", "Chute", "Clock", "Clutch",
        "Cogwheel", "Contact", "Creative_Fluid_Tank", "Creative_Motor",
        "Creative_Supply_Crate", "Deployer", "Depot", "Drill",
        "Dynamo", "Encased_Cogwheel", "Encased_Fluid_Pipe", "Encased_Shaft",
        "Fan", "Fan_Nozzle", "Filtered_Fluid_Pipe", "Filtered_Funnel",
        "Fluid_Pipe", "Fluid_Tank", "Fluid_Valve", "Funnel",
        "Gantry_Shaft", "Gearbox", "Gearshift", "Glass_Fluid_Pipe",
        "Hand_Crank", "Harvester", "Indicator_Lamp", "Item_Drain",
        "Item_Hatch", "Item_Vault", "Linear_Chassis", "Mechanical_Arm",
        "Mechanical_Bearing", "Mechanical_Crafter", "Mechanical_Pump", "Mechanical_Saw",
        "Millstone", "Mixer", "Mobile_Chest", "Mobile_Deployer",
        "Mobile_Drill", "Mobile_Harvester", "Mobile_Plough", "Mobile_Roller",
        "Mobile_Saw", "Mobile_Tank", "Motion_Control", "Number_Tube",
        "Packager", "Portable_Fluid_Interface", "Portable_Item_Interface", "Powered_Latch",
        "Press", "Pulse_Extender", "Pulse_Repeater", "Radial_Chassis",
        "Repackager", "Rotation_Speed_Controller", "Sail", "Sail_Frame",
        "Sequenced_Gearshift", "Shaft", "Smart_Chute", "Smart_Observer",
        "Sorting_Tunnel", "Speed_Gauge", "Spout", "Steam_Engine",
        "Steam_Whistle", "Whistle_Extension", "Sticker", "Stress_Gauge", "Symmetry_Mirror",
        "Threshold_Switch", "Timer", "Toggle_Latch", "Turntable",
        "Valve_Handle", "Weighted_Ejector", "Windmill_Bearing", "Wireless_Link",
        "Rail", "Standard_Rail", "Wide_Rail", "Control_Stand",
        "Workshop_Bell", "Crafting_Plan", "Item_Placard", "Outfit_Stand", "Cladding_Block", "Cladding_Bars", "Cladding_Panel", "Cladding_Step");

    static boolean machine(String id) {
        return RailRiders.passengerSeat(id) || id.startsWith("Kinetic_") && MACHINES.contains(id.substring(8));
    }

    private static boolean storage(BlockType block) {
        var entity = block.getBlockEntity();
        if (entity == null || entity.getArchetype().count() != 1
                || !entity.getArchetype().contains(ItemContainerBlock.getComponentType())) return false;
        var box = entity.getComponent(ItemContainerBlock.getComponentType());
        return box != null && (box.getDroplist() == null || box.getDroplist().isBlank());
    }

    static boolean printable(String id) {
        if (id == null || id.length() > 96) return false;
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) return false;
        BlockType block = BlockType.getAssetMap().getAsset(id);
        if (block == null || !id.equals(block.getId()) || block.isUnknown() || block.isState()
                || block.getMaterial() != BlockMaterial.Solid || block.getBench() != null
                || block.getFarming() != null || block.getSeats() != null || block.getBeds() != null
                || block.getFallingBlockSettings() != null || block.getExplosionConfig() != null
                || block.getDamageToEntities() > 0 || block.isTrigger() || block.getTickProcedure() != null
                || block.getRandomTickProcedure() != null && !(block.getRandomTickProcedure() instanceof SpreadToProcedure)
                || BlockBreaking.hardness(block) < 0) return false;
        var footprint = Footprint.of(block, RotationTuple.NONE);
        if (footprint == null || !footprint.single() && machine(id)) return false;
        if (storage(block)) return block.hasSupport();
        if (block.hasSupport() && !block.shouldIgnoreSupportWhenPlaced()
                && !BlockMotion.needsFullFloor(block, RotationTuple.NONE)) return false;
        // Architectural blocks can come from any pack. Keep moving parts and interactive
        // machines opt-in even when their resting variant looks like an ordinary cube.
        return machine(id) || block.getBlockEntity() == null
            && (block.getInteractions() == null || block.getInteractions().isEmpty());
    }

    static boolean readable(World world, long pos, String id) {
        if (machine(id)) return BlockMotion.intact(world, pos)
            && Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).length == 1;
        if (storage(BlockType.getAssetMap().getAsset(id))) return BlockMotion.carryable(world, pos);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var shape = Footprint.of(type, Blocks.rotation(world, x, y, z));
        return shape != null && type.getBlockEntity() == null && BlockMotion.intact(world, pos)
            && shape.complete(world, x, y, z) && (type.getInteractions() == null || type.getInteractions().isEmpty());
    }

    static boolean supported(World world, long pos, String id, RotationTuple rotation) {
        BlockType type = BlockType.getAssetMap().getAsset(id);
        var shape = Footprint.of(type, rotation);
        return shape != null && shape.clear(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), type, rotation, true)
            && (!type.hasSupport() || !storage(type) && type.shouldIgnoreSupportWhenPlaced()
            || BlockMotion.canStand(world, pos, type, rotation));
    }
}
