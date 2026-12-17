package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.Saws;
import java.util.Set;

/** Physical wrench actions. Only a single-cell part with known removal rules may refund its item. */
final class WrenchParts {
    private static final Set<String> DRIVES = Set.of(
        "Shaft", "Cogwheel", "Gearbox", "Large_Cogwheel", "Encased_Shaft", "Encased_Cogwheel",
        "Encased_Large_Cogwheel", "Clutch", "Gearshift", "Sequenced_Gearshift", "Chain_Drive",
        "Adjustable_Chain_Drive", "Flywheel", "Hand_Crank", "Speed_Gauge", "Stress_Gauge", "Creative_Motor",
        "Rotation_Speed_Controller", "Valve_Handle", "Fan", "Press", "Drill", "Mechanical_Saw", "Harvester",
        "Water_Wheel", "Large_Water_Wheel", "Crushing_Wheel", "Deployer", "Mechanical_Arm", "Weighted_Ejector",
        "Sail", "Sail_Frame");
    private static final Set<String> FINISHES = Set.of("Riveted", "Gilt", "Lacquer", "Porcelain", "Steel", "Verdigris");
    private static final Set<String> TRIM = Set.of("Stairs", "Pillar", "Brace", "Girder", "Pane", "Window",
        "Casing", "Vent", "Grate", "Walkway", "Slab", "Railing", "Corner_Rail", "Floor_Hatch", "Service_Shutter",
        "Strip_Light");

    private WrenchParts() {}

    static boolean drive(String id) {
        return id != null && id.startsWith("Kinetic_") && DRIVES.contains(id.substring(8));
    }

    static boolean matches(String id) {
        if (id == null || !id.startsWith("Kinetic_")) return false;
        if (drive(id)) return true;
        int split = id.indexOf('_', 8);
        return split > 8 && FINISHES.contains(id.substring(8, split)) && TRIM.contains(id.substring(split + 1));
    }

    /** Rotate about the clicked face. Clicking along a shaft would merely spin its model, so in
     * that case tip the axis over. Machines with a level base turn in their mounting plane. */
    static RotationTuple turn(ToolPlan.Block block, Direction face) {
        var type = Blocks.withoutState(block.type());
        var old = block.rotation();
        var rotation = type.getVariantRotation();
        if (rotation == VariantRotation.NESW || rotation == VariantRotation.None) {
            return RotationTuple.of(old.yaw().add(Rotation.Ninety), old.pitch(), old.roll());
        }
        var shaft = Direction.of(Blocks.rotate(old, 0, 1, 0));
        if (shaft.axis() == face.axis()) {
            return RotationTuple.get(Blocks.rotationFacing(shaft.dy != 0 ? Direction.EAST
                : shaft.dx != 0 ? Direction.SOUTH : Direction.UP));
        }
        return AxialRotation.about(face).turn(old, 1);
    }

    /** A turn leaves the exact component attached. A removal also needs empty stores. */
    static boolean allowed(World world, ToolPlan.Edit edit) {
        var at = edit.at();
        int x = at.x, y = at.y, z = at.z;
        var type = edit.before().type();
        var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (bounds == null || bounds.protrudesUnitBox() || !BlockMotion.intact(world, edit.pos())) return false;
        if (edit.rotate() && (KineticPlacement.decide(world, type, at, edit.after().rotation(), null, null, true).refusal() != null
                || !BlockMotion.canStand(world, edit.pos(), type, edit.after().rotation()))) return false;
        return switch (edit.before().id()) {
            case "Kinetic_Deployer" -> {
                var hand = Deployer.at(world, x, y, z);
                yield hand != null && (edit.rotate() || hand.hand() == null && hand.products().isEmpty());
            }
            case "Kinetic_Mechanical_Saw" -> {
                var saw = Saws.at(world, x, y, z);
                yield saw != null && saw.contents().isEmpty();
            }
            case "Kinetic_Crushing_Wheel" -> {
                var wheel = Crushers.at(world, x, y, z);
                yield wheel != null && wheel.contents().isEmpty();
            }
            case "Kinetic_Weighted_Ejector", "Kinetic_Mechanical_Arm" -> {
                var machine = HandlingUnit.at(world, x, y, z);
                yield machine != null && machine.stage() == HandlingUnit.Stage.IDLE && machine.cargo() == null;
            }
            default -> true;
        };
    }
}
