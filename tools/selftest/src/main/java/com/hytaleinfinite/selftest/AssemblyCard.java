package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import java.util.LinkedHashMap;
import java.util.Map;
import org.joml.Vector3i;

/** Controller-relative build cards independent of the blueprint parser and asset registration. */
final class AssemblyCard {
    private AssemblyCard() {}

    // Rows run back to front. Slash goes up one deck. A dot is intentionally vacant.
    static String layers(String name) {
        return switch (name) {
            case "Arcane_Research_Station", "Quantum_Research", "Research_Station" -> "*F/FF";
            case "Archive" -> "FFF/F*F";
            case "Assembler" -> "F*/FP";
            case "Atomic_Forge" -> "FFF F*F FFF";
            case "Augmentation_Station" -> "FFF F*F/FFF F.F";
            case "Bio_Generator", "Lava_Generator" -> "*/F";
            case "Block_Breaker", "Transmission_Pole" -> "F*F";
            case "Centrifuge" -> "*/P";
            case "Crystal_Reactor", "Prism_Ring" -> "FFF FRF F*F";
            case "Deep_Drill" -> "FFF FFF F*F/FFF FFF FFF/FFF FFF FFF";
            case "Drone_Station" -> "FFF FFF F*F/... F.. .FF";
            case "Foundry" -> "*F/PH";
            case "Grand_Archive" -> "... .*. .../.Q. QQQ .Q.";
            case "Grinder" -> "FF F*/PP HH";
            case "Industrial_Chiller" -> "*F";
            case "Large_Battery" -> "* F/C C";
            case "Large_Generator" -> "FFF FFF F*F/PKP PFP PFP";
            case "Mining_Laser" -> "* F";
            case "Module_Splicer" -> "F*F F.F";
            case "Powered_Furnace" -> "*/H";
            case "Refinery" -> ".F FF *F/.F FF FF";
            case "Refinery_Chamber" -> "FF FF *F";
            case "Solar_Panel" -> "F.F P*P F.F/SSS SSS SSS";
            case "Steam_Turbine" -> "F*/FF";
            case "Tainted_Refinery" -> "F* FF F./FF FF F.";
            default -> throw new IllegalArgumentException(name);
        };
    }

    private static String item(char key) {
        return switch (key) {
            case 'F' -> Cores.FRAME;
            case 'P' -> "Circuitry_Piston";
            case 'H' -> "Circuitry_Heating_Coil";
            case 'C' -> "Circuitry_Battery_Cell";
            case 'K' -> "Circuitry_Chimney";
            case 'S' -> "Circuitry_Solar_Cell";
            case 'R' -> "Circuitry_Prism_Rod";
            case 'Q' -> "Circuitry_Grand_Archive_Crown";
            default -> throw new IllegalArgumentException("Unexpected part " + key);
        };
    }

    static Map<Long, String> parts(String name, Vector3i root, Direction front) {
        var cells = new LinkedHashMap<Vector3i, Character>();
        Vector3i origin = null;
        var decks = layers(name).split("/");
        for (int y = 0; y < decks.length; y++) {
            var rows = decks[y].split(" ");
            for (int z = 0; z < rows.length; z++) for (int x = 0; x < rows[z].length(); x++) {
                char key = rows[z].charAt(x);
                var at = new Vector3i(x, y, z);
                if (key == '*') origin = at;
                else if (key != '.') cells.put(at, key);
            }
        }
        if (origin == null) throw new IllegalArgumentException("Missing controller " + name);
        var parts = new LinkedHashMap<Long, String>();
        for (var entry : cells.entrySet()) {
            var delta = new Vector3i(entry.getKey()).sub(origin);
            long pos = BlockPos.pack(root.x + delta.x * front.dz + delta.z * front.dx, root.y + delta.y,
                root.z + delta.z * front.dz - delta.x * front.dx);
            parts.put(pos, item(entry.getValue()));
        }
        return parts;
    }

    static boolean matches(Map<Long, String> required, java.util.List<Assemblies.Missing> missing) {
        if (required.size() != missing.size()) return false;
        var left = new LinkedHashMap<>(required);
        for (var spot : missing) if (!spot.part().equals(left.remove(spot.pos()))) return false;
        return left.isEmpty();
    }

    /** Count outside faces on the complete casing. Energy / liquid / item connections. */
    static String expectedPorts(String name) {
        return switch (name) {
            case "Assembler", "Foundry", "Research_Station", "Large_Battery", "Arcane_Research_Station" -> "16/0/16";
            case "Powered_Furnace", "Bio_Generator" -> "10/0/10";
            case "Lava_Generator", "Centrifuge", "Industrial_Chiller" -> "10/10/10";
            case "Grinder" -> "24/0/24";
            case "Large_Generator" -> "42/42/42";
            case "Refinery", "Tainted_Refinery", "Crystal_Reactor" -> "30/30/30";
            case "Refinery_Chamber", "Prism_Ring" -> "0/0/0";
            case "Steam_Turbine" -> "16/16/0";
            case "Block_Breaker" -> "14/0/3";
            case "Mining_Laser" -> "10/0/2";
            case "Solar_Panel" -> "3/0/0";
            case "Drone_Station" -> "40/0/40";
            case "Transmission_Pole" -> "14/0/0";
            case "Deep_Drill" -> "54/0/9";
            case "Augmentation_Station" -> "34/0/34";
            case "Atomic_Forge" -> "30/12/18";
            case "Quantum_Research" -> "16/0/4";
            case "Archive", "Module_Splicer" -> "22/0/22";
            case "Grand_Archive" -> "66/0/66";
            default -> throw new IllegalArgumentException(name);
        };
    }

    static String ports(World world, long owner) {
        var cells = new java.util.HashSet<Long>();
        for (long part : Blocks.spaces(world, BlockPos.x(owner), BlockPos.y(owner), BlockPos.z(owner))) cells.add(part);
        int energy = 0, fluid = 0, item = 0;
        for (long pos : cells) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            for (var side : Direction.ALL) {
                if (cells.contains(BlockPos.offset(pos, side))) continue;
                if (EnergyLookup.find(world, x, y, z, side) != null) energy++;
                if (FluidLookup.find(world, x, y, z, side) != null) fluid++;
                if (ItemLookup.find(world, x, y, z, side) != null) item++;
            }
        }
        return energy + "/" + fluid + "/" + item;
    }
}
