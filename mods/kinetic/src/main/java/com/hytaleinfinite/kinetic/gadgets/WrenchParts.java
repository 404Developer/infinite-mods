package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.building.Cladding;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.GardenVessel;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.ItemDrain;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightFacing;
import com.hytaleinfinite.kinetic.freight.MarketCloth;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.power.Windmills;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import java.util.Set;
import javax.annotation.Nullable;

/** Physical wrench actions. Only parts with known removal rules may refund their items. */
final class WrenchParts {
    private static final Set<String> DRIVES = Set.of(
        "Shaft", "Cogwheel", "Gearbox", "Large_Cogwheel", "Encased_Shaft", "Encased_Cogwheel",
        "Encased_Large_Cogwheel", "Clutch", "Gearshift", "Sequenced_Gearshift", "Chain_Drive",
        "Adjustable_Chain_Drive", "Flywheel", "Hand_Crank", "Speed_Gauge", "Stress_Gauge", "Creative_Motor",
        "Rotation_Speed_Controller", "Valve_Handle", "Fan", "Press", "Drill", "Mechanical_Saw", "Harvester",
        "Water_Wheel", "Large_Water_Wheel", "Crushing_Wheel", "Deployer", "Mechanical_Arm", "Weighted_Ejector",
        "Sail", "Sail_Frame");
    // Dedicated secondary actions (ports, routes, speeds, presets) take precedence on these.
    private static final Set<String> MACHINES = Set.of(
        "Mechanical_Bearing", "Clockwork_Bearing", "Turntable", "Windmill_Bearing", "Dynamo", "Hose_Pulley",
        "Gantry_Shaft", "Extension_Pole", "Mechanical_Piston", "Sticky_Mechanical_Piston", "Rope_Pulley", "Contact", "Sticker",
        "Mechanical_Crafter", "Mechanical_Pump", "Fluid_Valve", "Fluid_Tank", "Creative_Fluid_Tank", "Fluid_Pipe",
        "Glass_Fluid_Pipe", "Encased_Fluid_Pipe", "Filtered_Fluid_Pipe", "Industrial_Filter", "Item_Drain", "Spout", "Apiary", "Cauldron",
        "Millstone", "Mixer", "Basin", "Burner", "Ember_Cage", "Depot", "Chute", "Smart_Chute", "Item_Vault", "Item_Hatch",
        "Belt_Tunnel", "Filtered_Funnel", "Funnel", "Sorting_Tunnel", "Blueprint_Printer", "Symmetry_Mirror",
        "Crafting_Plan", "Drafting_Table", "Item_Placard", "Outfit_Stand", "Workshop_Sign", "Control_Stand", "Fan_Nozzle",
        "Posted_Clipboard", "Mounted_Copper_Backtank", "Mounted_Adamantite_Backtank", "Honey_Block",
        "Elevator_Pulley", "Elevator_Platform", "Elevator_Gate", "Elevator_Controls", "Elevator_Contact", "Elevator_Indicator",
        "Chain_Station", "Chain_Conveyor", "Chain_Junction", "Delivery_Port", "Packager", "Postbox", "Repackager",
        "Stock_Link", "Stock_Requester", "Factory_Gauge", "Parcel_Filter", "Sale_Table", "Market_Cloth", "Creative_Supply_Crate",
        "Steam_Engine", "Steam_Whistle", "Whistle_Extension", "Boiler_Gauge", "Analog_Lever", "Powered_Latch", "Pulse_Extender",
        "Pulse_Repeater", "Timer", "Toggle_Latch", "Display_Link", "Indicator_Lamp", "Number_Tube", "Smart_Observer",
        "Wireless_Link", "Workshop_Bell", "Veil_Bell", "Music_Box", "Clock", "Surprise_Clock", "Display_Board", "Threshold_Switch",
        "Mobile_Chest", "Mobile_Tank",
        "Mobile_Deployer", "Mobile_Drill", "Mobile_Harvester", "Mobile_Plough", "Mobile_Roller", "Mobile_Saw",
        "Portable_Fluid_Interface", "Portable_Item_Interface", "Linear_Chassis", "Radial_Chassis", "Adhesive_Block",
        "Gantry_Carriage", "Work_Carriage", "Motion_Control", "Ember_Screen", "Kiln_Screen", "Mist_Screen",
        "Veil_Brazier", "Melon", "Packing_Bale", "Belt_Side_Table", "Inspection_Arch", "Workshop_Rack", "Elevator_Anchor",
        "Elevator_Girder", "Elevator_Post", "Train_Controls", "Wooden_Bracket", "Metal_Bracket");
    private static final Set<String> FINISHES = Set.of("Riveted", "Gilt", "Lacquer", "Porcelain", "Steel", "Verdigris");
    private static final Set<String> TRIM = Set.of("Stairs", "Pillar", "Brace", "Girder", "Pane", "Window",
        "Casing", "Vent", "Grate", "Walkway", "Slab", "Railing", "Corner_Rail", "Floor_Hatch", "Service_Shutter",
        "Strip_Light", "Ladder", "Scaffold", "Bars");

    private WrenchParts() {}

    static boolean matches(String id) {
        return secondary(id) || Gadgets.DOOR.equals(id) || WrenchInteraction.part(id) != null || RailRiders.passengerSeat(id)
            || id != null && id.startsWith("Kinetic_")
                && (MACHINES.contains(id.substring(8)) || Toolbox.TINTS.containsValue(id) || Cladding.frame(id));
    }

    /** A printer only tears down a single, empty unit with a normal block drop. Keep mounted
     * items, portable stores and network endpoints on the player's manual pickup path. */
    static boolean reclaimable(World world, ToolPlan.Edit edit) {
        String id = edit.before().id();
        if (!id.startsWith("Kinetic_") || edit.rotate()) return false;
        var part = id.substring(8);
        if (DRIVES.contains(part)) return allowed(world, edit, false);
        return switch (part) {
            case "Mechanical_Bearing", "Clockwork_Bearing", "Turntable", "Windmill_Bearing", "Dynamo",
                 "Mechanical_Crafter", "Mechanical_Pump", "Fluid_Valve", "Fluid_Pipe", "Glass_Fluid_Pipe",
                 "Encased_Fluid_Pipe", "Filtered_Fluid_Pipe", "Industrial_Filter", "Item_Drain", "Spout",
                 "Millstone", "Mixer", "Basin", "Burner", "Depot", "Chute", "Smart_Chute", "Item_Vault",
                 "Item_Hatch", "Mobile_Chest" -> allowed(world, edit, false);
            default -> false;
        };
    }

    static boolean mounted(String id) {
        return MarketCloth.ID.equals(id) || Freight.POSTBOX_ITEM.equals(id) || PostedClipboard.ID.equals(id)
            || Backtank.mounted(Backtank.COPPER).equals(id)
            || Backtank.mounted(Backtank.ADAMANTITE).equals(id);
    }

    static boolean secondary(String id) {
        if (id == null || !id.startsWith("Kinetic_")) return false;
        if (DRIVES.contains(id.substring(8))) return true;
        return trim(id);
    }

    static boolean trim(String id) {
        if (id == null || !id.startsWith("Kinetic_")) return false;
        if (Masonry.cut(id)) return true;
        if ((id.startsWith("Kinetic_Clear_") || id.startsWith("Kinetic_Stained_"))
                && (id.endsWith("_Glass") || id.endsWith("_Pane"))) return true;
        int split = id.indexOf('_', 8);
        return split > 8 && FINISHES.contains(id.substring(8, split)) && TRIM.contains(id.substring(split + 1));
    }

    private static boolean level(ToolPlan.Block block) {
        if ("Kinetic_Mechanical_Bearing".equals(block.id()) || "Kinetic_Clockwork_Bearing".equals(block.id())) return false;
        var variant = Blocks.withoutState(block.type()).getVariantRotation();
        return variant == VariantRotation.NESW || variant == VariantRotation.Wall || variant == VariantRotation.None;
    }

    /** Local +Y is the working end of axial parts. Level machines keep their base down. */
    @Nullable
    static RotationTuple orient(ToolPlan.Block block, Direction chosen) {
        if (!matches(block.id()) || Gadgets.DOOR.equals(block.id()) || WrenchInteraction.part(block.id()) != null) return null;
        if (FreightFacing.press(block.id()) || "Kinetic_Factory_Gauge".equals(block.id())) return FreightFacing.outward(chosen);
        if (!level(block)) return RotationTuple.get(Blocks.rotationFacing(chosen));
        if (chosen.dy != 0) return null;
        for (var rotation : RotationTuple.VALUES) {
            if (rotation.pitch() == Rotation.None && rotation.roll() == Rotation.None
                    && Direction.of(Blocks.rotate(rotation, 0, 0, -1)) == chosen) return rotation;
        }
        return null;
    }

    /** Rotate about the clicked face. Clicking along a shaft would merely spin its model, so in
     * that case tip the axis over. Machines with a level base turn in their mounting plane. */
    @Nullable
    static RotationTuple turn(ToolPlan.Block block, Direction face) {
        if (Gadgets.DOOR.equals(block.id())) return null;
        var part = WrenchInteraction.part(block.id());
        if (part != null) return part.turn(block.type(), block.rotation());
        var old = block.rotation();
        if (FreightFacing.press(block.id()) || "Kinetic_Factory_Gauge".equals(block.id())) return FreightFacing.turn(old, face);
        if (level(block)) {
            return RotationTuple.of(old.yaw().add(Rotation.Ninety), old.pitch(), old.roll());
        }
        var shaft = Direction.of(Blocks.rotate(old, 0, 1, 0));
        if (shaft.axis() == face.axis()) {
            return RotationTuple.get(Blocks.rotationFacing(shaft.dy != 0 ? Direction.EAST
                : shaft.dx != 0 ? Direction.SOUTH : Direction.UP));
        }
        return AxialRotation.about(face).turn(old, 1);
    }

    static boolean allowed(World world, ToolPlan.Edit edit) {
        return allowed(world, edit, false);
    }

    /** Only an explicit wrench pickup routes stored items through the removal observer. */
    static boolean allowed(World world, ToolPlan.Edit edit, boolean pickup) {
        var at = edit.at();
        int x = at.x, y = at.y, z = at.z;
        var type = edit.before().type();
        var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (bounds == null || !BlockMotion.intact(world, edit.pos())) return false;
        if (edit.door()) return pickup && edit.after().empty() && ToolSafety.door(world, edit);
        if (bounds.protrudesUnitBox()) return false;
        var registered = WrenchInteraction.part(edit.before().id());
        if (registered != null) return edit.rotate() || registered.canRemove(world, edit.pos(), pickup);
        if (edit.rotate() && (KineticPlacement.decide(world, type, at, edit.after().rotation(), null, null, true).refusal() != null
                || !BlockMotion.canStand(world, edit.pos(), type, edit.after().rotation()))) return false;
        if (Toolbox.TINTS.containsValue(edit.before().id())) return Toolbox.at(world, x, y, z) != null;
        if (Cladding.frame(edit.before().id())) {
            var frame = Cladding.at(world, edit.pos());
            return frame != null && !frame.busy() && (edit.rotate() || pickup || frame.material().isEmpty());
        }
        return switch (edit.before().id()) {
            case "Kinetic_Music_Box" -> {
                // Reorient keeps the live player attached. Its native container handles its own drops.
                var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
                yield box != null && box.getWindows().isEmpty()
                    && (box.getDroplist() == null || box.getDroplist().isBlank())
                    && box.getItemContainer() != null && box.getItemContainer().getCapacity() == 1
                    && (edit.rotate() || ItemStack.isEmpty(box.getItemContainer().getItemStack((short) 0)));
            }
            case LinearMotion.POLE -> LinearMotion.loosePole(world, edit.pos());
            case Elevators.PULLEY, Elevators.PLATFORM, Elevators.CONTROLS, Elevators.GATE,
                 Elevators.CONTACT, Elevators.INDICATOR -> Elevators.loose(world, edit.pos());
            case "Kinetic_Mounted_Copper_Backtank", "Kinetic_Mounted_Adamantite_Backtank" -> {
                var stand = Backtank.at(world, x, y, z);
                yield pickup && stand != null && Backtank.valid(stand.item());
            }
            case PostedClipboard.ID -> {
                var board = PostedClipboard.at(world, x, y, z);
                yield pickup && board != null && board.item() != null;
            }
            case "Kinetic_Deployer" -> {
                var hand = Deployer.at(world, x, y, z);
                yield hand != null && (edit.rotate() || pickup || hand.hand() == null && hand.products().isEmpty());
            }
            case "Kinetic_Mechanical_Saw" -> {
                var saw = Saws.at(world, x, y, z);
                yield saw != null && (pickup || saw.contents().isEmpty());
            }
            case "Kinetic_Crushing_Wheel" -> {
                var wheel = Crushers.at(world, x, y, z);
                yield wheel != null && (pickup || wheel.contents().isEmpty());
            }
            case "Kinetic_Weighted_Ejector", "Kinetic_Mechanical_Arm", "Kinetic_Item_Hatch" -> {
                var machine = HandlingUnit.at(world, x, y, z);
                yield machine != null && machine.stage() == HandlingUnit.Stage.IDLE && machine.cargo() == null;
            }
            case "Kinetic_Mechanical_Bearing", "Kinetic_Clockwork_Bearing", "Kinetic_Turntable" -> {
                var part = Bearing.at(world, x, y, z);
                yield part != null && !part.attached() && part.size() == 0;
            }
            case "Kinetic_Windmill_Bearing" -> {
                var mill = Windmills.at(world, x, y, z);
                yield mill != null && !mill.isTurning() && mill.rotorSize() == 0;
            }
            case "Kinetic_Mechanical_Piston", "Kinetic_Sticky_Mechanical_Piston", "Kinetic_Gantry_Shaft",
                 "Kinetic_Rope_Pulley", "Kinetic_Contact", "Kinetic_Sticker" -> {
                var drive = LinearDrive.at(world, x, y, z);
                yield drive != null && !drive.loaded() && !drive.gripping() && drive.position() == 0 && drive.stock() == 0;
            }
            case "Kinetic_Dynamo" -> {
                var cell = EnergyLookup.find(world, x, y, z, null);
                yield cell != null && (edit.rotate() || cell.getAmount() == 0);
            }
            case "Kinetic_Hose_Pulley" -> {
                var hose = HosePulley.at(world, x, y, z);
                yield hose != null && hose.depth() == 0 && hose.buffered() == 0;
            }
            case "Kinetic_Fluid_Tank" -> {
                var tank = KineticTank.at(world, x, y, z);
                var volume = tank == null ? null : tank.fluidPort(null);
                yield volume != null && volume.amount() == 0 && tank.storedAmount() == 0;
            }
            case MechanicalPump.BLOCK -> {
                var pump = MechanicalPump.at(world, x, y, z);
                yield pump != null && pump.buffered() == 0;
            }
            case FluidPipe.BLOCK, FluidPipe.FILTERED, FluidPipe.ENCASED, FluidPipe.GLASS, FluidPipe.INDUSTRIAL -> {
                var pipe = FluidPipe.at(world, x, y, z);
                yield pipe != null && pipe.buffered() == 0;
            }
            case GardenVessel.HIVE, GardenVessel.POT -> {
                var vessel = GardenVessel.at(world, x, y, z);
                yield vessel != null && vessel.fluidPort(null).amount() == 0;
            }
            case "Kinetic_Item_Drain" -> {
                var drain = ItemDrain.at(world, x, y, z);
                yield drain != null && (pickup || drain.item() == null) && drain.fluidPort(null).amount() == 0;
            }
            case "Kinetic_Spout" -> {
                var spout = Spout.at(world, x, y, z);
                yield spout != null && spout.amount() == 0;
            }
            case "Kinetic_Mechanical_Crafter" -> {
                var crafter = MechanicalCrafter.at(world, x, y, z);
                yield crafter != null && (pickup ? crafter.canPack() : crafter.idle());
            }
            case "Kinetic_Millstone" -> {
                var mill = Millstones.at(world, x, y, z);
                yield mill != null && (pickup || mill.contents().isEmpty());
            }
            case "Kinetic_Mixer" -> {
                var mixer = Mixers.at(world, x, y, z);
                yield mixer != null && mixer.progress() == 0;
            }
            case "Kinetic_Basin" -> {
                var basin = Basins.at(world, x, y, z);
                boolean dry = basin != null && (pickup || basin.contents().isEmpty());
                for (var side : Direction.ALL) if (dry && basin.fluidPort(side).amount() != 0) dry = false;
                yield dry;
            }
            case "Kinetic_Burner" -> {
                var burner = Burners.at(world, x, y, z);
                yield burner != null && burner.left() == 0;
            }
            case "Kinetic_Depot" -> {
                var depot = Depots.at(world, x, y, z);
                yield depot != null && (pickup || depot.contents().isEmpty());
            }
            case "Kinetic_Chute", "Kinetic_Smart_Chute" -> {
                var chute = Chutes.at(world, x, y, z);
                yield chute != null && (pickup || chute.isEmpty());
            }
            case "Kinetic_Item_Vault" -> {
                var vault = ItemVault.at(world, x, y, z);
                yield vault != null && vault.width() == 1 && vault.length() == 1 && (pickup || vault.contents().isEmpty());
            }
            case "Kinetic_Blueprint_Printer", "Kinetic_Symmetry_Mirror" -> {
                var station = BlueprintStation.at(world, x, y, z);
                yield station != null && !station.running() && !station.paused() && !station.working()
                    && (pickup || station.contents().isEmpty());
            }
            case "Kinetic_Chain_Station", "Kinetic_Chain_Conveyor", "Kinetic_Chain_Junction" -> {
                var wheel = ChainNode.at(world, x, y, z);
                yield wheel != null && !wheel.anchored() && wheel.connections() == 0 && wheel.cargo() == null;
            }
            case "Kinetic_Delivery_Port", "Kinetic_Packager", "Kinetic_Postbox", "Kinetic_Repackager",
                 "Kinetic_Stock_Link", "Kinetic_Stock_Requester" -> {
                var freight = Freight.at(world, x, y, z);
                yield freight != null && freight.canDismantle();
            }
            case "Kinetic_Factory_Gauge", "Kinetic_Parcel_Filter", "Kinetic_Sale_Table", "Kinetic_Market_Cloth" -> {
                var market = StockMarket.at(world, x, y, z);
                yield market != null && (market.canDismantle() || pickup && !market.cloth().isEmpty());
            }
            case "Kinetic_Steam_Engine", "Kinetic_Steam_Whistle", "Kinetic_Boiler_Gauge" -> {
                var fitting = SteamPower.at(world, x, y, z);
                yield fitting != null && fitting.detached();
            }
            case "Kinetic_Mobile_Chest", "Kinetic_Mobile_Tank" -> {
                var hold = MobileHold.at(world, x, y, z);
                yield hold != null && (pickup ? hold.canPack() : hold.canDismantle());
            }
            default -> true;
        };
    }
}
