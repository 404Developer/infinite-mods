package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.assembly.Blueprint;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import org.joml.Vector3i;

/** Fitted core shapes and interactions for machines with open space or no control screen. */
public final class AssemblyVariants {
    private AssemblyVariants() {}

    public static void setup() {
        AssemblyPart.registerBuiltState(MiningMachines.DRILL, AssemblyVariants::drill);
        AssemblyPart.registerBuiltState(Transmission.POLE, (spot, controller, part) -> "BuiltPole");
    }

    private static String drill(Blueprint.Spot spot, RotationTuple controller, RotationTuple part) {
        // The controller sits at the front centre of the bottom layer. Express its front in
        // the core's own axes so the engine's rotation of that core turns the boxes just once.
        if (!Blocks.rotate(controller, 0, 1, 0).equals(Blocks.rotate(part, 0, 1, 0))) {
            return Assembly.BUILT;
        }
        Vector3i front = Blocks.rotate(controller, 0, 0, 1);
        part.undoRotationTo(front);
        int turns = switch (Direction.of(front)) {
            case SOUTH -> 0;
            case EAST -> 1;
            case NORTH -> 2;
            case WEST -> 3;
            case null, default -> -1;
        };
        if (turns < 0) {
            return Assembly.BUILT;
        }
        return "BuiltDrill" + spot.y() + (spot.z() + 2) + (spot.x() + 1) + "R" + turns;
    }
}
