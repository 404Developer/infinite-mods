package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.assembly.Blueprint;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.List;
import org.joml.Vector3i;

/** Fitted core shapes and interactions for machines with open space or no control screen. */
public final class AssemblyVariants {
    private AssemblyVariants() {}

    public static void setup() {
        AssemblyPart.registerBuiltState(MiningMachines.DRILL, AssemblyVariants::drill);
        AssemblyPart.registerBuiltState(Transmission.POLE, (spot, controller, part) -> "BuiltPole");
        // Both research desks use the same fitted casing and frame sockets.
        AssemblyPart.registerBuiltState("Circuitry_Arcane_Research_Station", (spot, controller, part) -> {
            int turns = turns(controller, part);
            return turns < 0 ? Assembly.BUILT : "BuiltResearch_Station_" + (spot.x() + Blueprint.REACH)
                + (spot.y() + Blueprint.REACH) + (spot.z() + Blueprint.REACH) + "R" + turns;
        });
        for (String name : List.of("Assembler", "Centrifuge", "Powered_Furnace", "Foundry", "Grinder",
                "Large_Generator", "Bio_Generator", "Lava_Generator", "Refinery", "Refinery_Chamber",
                "Industrial_Chiller", "Steam_Turbine", "Block_Breaker", "Mining_Laser", "Solar_Panel",
                "Drone_Station", "Large_Battery", "Atomic_Forge", "Research_Station", "Augmentation_Station",
                "Crystal_Reactor", "Prism_Ring", "Quantum_Research", "Archive", "Module_Splicer", "Tainted_Refinery")) {
            AssemblyPart.registerBuiltState("Circuitry_" + name, (spot, controller, part) -> {
                int turns = turns(controller, part);
                if (turns < 0) {
                    return Assembly.BUILT;
                }
                // part_shapes.py uses three digits for offsets -4 to 4 relative to the controller.
                return Assembly.BUILT + name + "_" + (spot.x() + Blueprint.REACH)
                    + (spot.y() + Blueprint.REACH) + (spot.z() + Blueprint.REACH) + "R" + turns;
            });
        }
    }

    private static String drill(Blueprint.Spot spot, RotationTuple controller, RotationTuple part) {
        // Keep the original drill names stable for existing worlds.
        int turns = turns(controller, part);
        return turns < 0 ? Assembly.BUILT : "BuiltDrill" + spot.y() + (spot.z() + 2) + (spot.x() + 1) + "R" + turns;
    }

    /** Express the controller's front in the installed part's local axes. */
    private static int turns(RotationTuple controller, RotationTuple part) {
        if (!Blocks.rotate(controller, 0, 1, 0).equals(Blocks.rotate(part, 0, 1, 0))) {
            return -1;
        }
        Vector3i front = Blocks.rotate(controller, 0, 0, 1);
        part.undoRotationTo(front);
        return switch (Direction.of(front)) {
            case SOUTH -> 0;
            case EAST -> 1;
            case NORTH -> 2;
            case WEST -> 3;
            case null, default -> -1;
        };
    }
}
