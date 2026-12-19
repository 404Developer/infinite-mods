package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.GroundMaterials;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Set;

/** Every approved anchor has a matching item and a known footprint. */
public final class BlueprintMaterials {
    private BlueprintMaterials() {}

    // Item-backed machines only. Moving heads, transient rope, raised train parts and internal states stay out.
    private static final Set<String> MACHINES = Set.of(
        "Chain_Conveyor", "Chain_Junction", "Chain_Station", "Clockwork_Bearing", "Crushing_Wheel",
        "Delivery_Port", "Detector_Post", "Display_Board", "Display_Link", "Elevator_Contact", "Elevator_Controls",
        "Elevator_Gate", "Elevator_Indicator", "Elevator_Platform", "Elevator_Pulley", "Encased_Large_Cogwheel",
        "Extension_Pole", "Factory_Gauge", "Flywheel", "Gantry_Carriage", "Hose_Pulley", "Industrial_Filter",
        "Large_Cogwheel", "Large_Water_Wheel", "Market_Cloth", "Mechanical_Piston", "Music_Box", "Parcel_Filter",
        "Postbox", "Posted_Clipboard", "Rope_Pulley", "Sale_Table", "Signal_Post", "Station_Post", "Sticky_Mechanical_Piston",
        "Stock_Link", "Stock_Requester", "Surprise_Clock", "Water_Wheel", "Work_Carriage", "Workshop_Sign",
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
        if (id.startsWith("Signals_")) {
            // Piston heads are transient. The optional surface provider accounts for each strip.
            return !id.endsWith("_Piston_Head") && (!PlanWires.SURFACE.equals(id)
                || com.hytaleinfinite.api.signal.WireFaces.provider() != null);
        }
        return id.startsWith("Kinetic_") && (MACHINES.contains(id.substring(8)) || RailRiders.passengerSeat(id)
            || id.startsWith("Kinetic_Toolbox_") || Railways.TRACK.contains(id)
            || Railways.STANDARD_TRACK.contains(id) || Railways.WIDE_TRACK.contains(id));
    }

    private static boolean storage(BlockType block) {
        var entity = block.getBlockEntity();
        if (entity == null || entity.getArchetype().count() != 1
                || !entity.getArchetype().contains(ItemContainerBlock.getComponentType())) return false;
        var box = entity.getComponent(ItemContainerBlock.getComponentType());
        return box != null && (box.getDroplist() == null || box.getDroplist().isBlank());
    }

    /** Only the base item is recorded. A fresh bench, bed or chest receives no upgrades, owner or contents. */
    static boolean furnishing(BlockType type) {
        var base = Blocks.withoutState(type);
        if (base == null) return false;
        String id = base.getId();
        return storage(base) || id.equals("Signals_Soldering_Bench") || id.equals("Signals_Automatic_Door")
            || (id.startsWith("Furniture_") || id.startsWith("Bench_")) && BlockMotion.registered(id);
    }

    private static boolean plant(BlockType type) {
        return type.getId().startsWith("Plant_") && BlockMotion.registered(type.getId()) && BlockMotion.fixture(type);
    }

    private static boolean light(BlockType type) {
        return type.getId().startsWith("Furniture_") && type.getBlockEntity() == null
            && type.getId().contains("Torch") && type.hasSupport();
    }

    static boolean printable(String id) {
        if (id == null || id.length() > 96) return false;
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) return false;
        BlockType block = BlockType.getAssetMap().getAsset(id);
        if (block == null || !id.equals(block.getId()) || block.isUnknown() || block.isState()
                || block.getFallingBlockSettings() != null && !GroundMaterials.granular(id) || block.getExplosionConfig() != null
                || block.getDamageToEntities() > 0 || block.isTrigger() || block.getTickProcedure() != null) return false;
        boolean plant = plant(block) || light(block);
        boolean furnishing = furnishing(block);
        if (!plant && (block.getMaterial() != BlockMaterial.Solid || block.getFarming() != null
                || !BlockMotion.passiveSurface(block) || BlockBreaking.hardness(block) < 0)) return false;
        if (!furnishing && (block.getBench() != null || block.getSeats() != null || block.getBeds() != null)) return false;
        var footprint = Footprint.of(block, RotationTuple.NONE);
        if (footprint == null || !footprint.single() && machine(id) && !furnishing) return false;
        if (storage(block)) return block.hasSupport();
        if (furnishing || plant) return true;
        // Architectural blocks can come from any pack. Keep moving parts and interactive
        // machines opt-in even when their resting variant looks like an ordinary cube.
        return machine(id) || block.getBlockEntity() == null
            && (block.getInteractions() == null || block.getInteractions().isEmpty());
    }

    /** A Creative stroke may lay building materials and decorations, never a functional machine or container. */
    public static boolean landscape(String id) {
        if (!printable(id) || machine(id) || id.startsWith("Signals_") || id.startsWith("Circuitry_")) return false;
        var type = BlockType.getAssetMap().getAsset(id);
        if (type.getBench() != null || type.getBlockEntity() != null && !plant(type)) return false;
        return Footprint.of(type, RotationTuple.NONE) != null;
    }

    /** A decoration has one anchor, but every occupied space must pass the protection check. */
    public static boolean landscapeCells(long pos, BlockType type, RotationTuple rotation, java.util.function.LongPredicate test) {
        var shape = Footprint.of(type, rotation);
        return shape != null && shape.inside(pos, test);
    }

    static boolean readable(World world, long pos, String id) {
        if (machine(id) && !furnishing(BlockType.getAssetMap().getAsset(id))) return BlockMotion.intact(world, pos)
            && Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).length == 1;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var base = BlockType.getAssetMap().getAsset(id);
        var shape = Footprint.of(base, Blocks.rotation(world, x, y, z));
        if (shape == null || !BlockMotion.intact(world, pos) || !shape.complete(world, x, y, z)) return false;
        if (storage(base)) {
            var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
            return box != null && (box.getDroplist() == null || box.getDroplist().isBlank());
        }
        return furnishing(base) || plant(base) || light(base) || type.getBlockEntity() == null
            && (type.getInteractions() == null || type.getInteractions().isEmpty());
    }

    public static boolean supported(World world, long pos, String id, RotationTuple rotation) {
        BlockType type = BlockType.getAssetMap().getAsset(id);
        if (com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(id)) {
            long anchor = BlockPos.offset(pos, com.hytaleinfinite.api.world.Direction.DOWN.toWorld(rotation));
            var wall = Blocks.type(world, BlockPos.x(anchor), BlockPos.y(anchor), BlockPos.z(anchor));
            return wall != null && wall.getMaterial() == BlockMaterial.Solid;
        }
        var shape = Footprint.of(type, rotation);
        return shape != null && shape.clear(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), type, rotation, true)
            && (storage(type) ? BlockMotion.canStand(world, pos, type, rotation)
                : PlacementSupport.valid(world, pos, type, rotation));
    }
}
