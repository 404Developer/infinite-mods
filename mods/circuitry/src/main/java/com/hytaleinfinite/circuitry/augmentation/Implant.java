package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.Locale;

import static com.hytaleinfinite.circuitry.augmentation.Implant.Discipline.*;

/** Permanent station discoveries. Fitting an already researched design uses only its fitting materials. */
public enum Implant {
    HEART("Pulse", "+6 maximum health.", MECHANICAL, 5, false,
        "Enamel_Casing 4,Ingot_Carbide 2", "Enamel_Casing 8"),
    STRIDE("Stride", "+25% walking speed.", MECHANICAL, 5, false,
        "Induction_Motor 2,Ingot_Carbide 4", "Induction_Motor 1"),
    SHELL("Shell", "Four armour points against direct hits.", MECHANICAL, 20, false,
        "Ingot_Steel 16,Ingot_Carbide 8", "Ingot_Carbide 4,Dust_Iron 32"),
    REACH("Reach", "+30% block reach. Press J to use or build.", MECHANICAL, 15, false,
        "Induction_Motor 2,Ingot_Steel 8", "Induction_Motor 1"),
    FORCE("Force", "+4 damage on direct strikes.", MECHANICAL, 50, false,
        "Ingot_Steel 32,Crystal_Prisma 8", "Ingot_Steel 4"),
    GILLS("Gills", "Keep breathing underwater.", MECHANICAL, 15, false,
        "Crystal_Prisma 8,Ingot_Carbide 8", "Ingot_Carbide 4"),

    STEP("Step", "Climb low obstacles while walking.", MECHANICAL, 10, true,
        "Induction_Motor 2,Ingot_Steel 8", "Induction_Motor 4", STRIDE),
    VITAL("Vitality", "+4 maximum health.", MECHANICAL, 30, false,
        "Carbon_Fibre 16,Ingot_Carbide 8", "Carbon_Fibre 8", SHELL),
    FEED("Feeder", "Eat a safe ration when wounded.", MECHANICAL, 30, true,
        "Processor 16,Biomass 64,Bio_Briquette 64", "Biomass 4", SHELL, VITAL),
    PLATE("Plating", "Six more armour points.", MECHANICAL, 180, false,
        "Ingot_Arc_Alloy 64,Field_Winding 32,Crystal_Prisma 8", "Field_Winding 4", FEED),
    HASTE("Haste", "Double mining speed.", MECHANICAL, 20, false,
        "Field_Winding 8,Power_Pack 4", "Field_Winding 4", FORCE, STRIDE),
    PULL("Attractor", "Draw drops within eight blocks. Crouch to pause.", MECHANICAL, 15, true,
        "Field_Winding 4,Ingot_Electrum 8", "Field_Winding 4", HASTE),

    SMALL("Compact", "Half size. Turn off in open space.", MECHANICAL, 20, true,
        "Dust_Copper 64,Processor 8,Dust_Gold 32", "Silicon 4", HEART),
    LARGE("Colossus", "Double size. Needs open space.", MECHANICAL, 40, true,
        "Plastic 32,Dust_Uranium 4", "Plastic 8", SMALL, SHELL),
    TINY("Micro", "One eighth size. Turn off in open space.", QUANTUM, 100, true,
        "Processor 16,Quantum_Core 4", "Quantum_Core 1", SMALL),
    SURGE("Surge", "Add a burst of running speed.", QUANTUM, 150, true,
        "Ingot_Arc_Alloy 32,Lift_Impeller 16,Logic_Array 16", "Ingot_Arc_Alloy 4", STRIDE, SHELL),
    BOOST("Rapid", "Double mining speed again.", QUANTUM, 250, true,
        "Ingot_Arc_Alloy 64,Logic_Array 48,Ingot_Starsteel 8", "Ingot_Arc_Alloy 4", HASTE, SURGE),
    PRECISE("Precision", "Pause 0.2 seconds between broken blocks.", QUANTUM, 75, true,
        "Processor 8,Ingot_Starsteel 4", "Processor 2", BOOST),

    AEGIS("Aegis", "Eight more armour points.", QUANTUM, 500, false,
        "Prism_Wafer 64,Quantum_Core 32,Plutonium_Pellet 64,Phase_Crystal 4", "Quantum_Core 1", PLATE),
    ENDURE("Endurance", "+10 maximum health.", QUANTUM, 200, false,
        "Ingot_Arc_Alloy 64,Carbon_Sheet 32,Phase_Crystal 1", "Ingot_Arc_Alloy 4", AEGIS),
    LUNGE("Lunge", "+30% melee and entity reach. J to interact.", QUANTUM, 150, false,
        "Field_Winding 32,Ingot_Electrum 48,Echo_Shard 4", "Field_Winding 4", REACH),
    DISTANT("Remote", "Double block reach for tools, use and building.", QUANTUM, 200, true,
        "Optic_Lens 64,Echo_Shard 16", "Optic_Lens 4", REACH),
    NIGHT("Night", "Illuminate dark surroundings.", QUANTUM, 50, true,
        "Dust_Gold 64,Optic_Lens 48,Prism_Dust 64", "Prism_Dust 8"),

    FORTUNE("Fortune", "5% chance of bonus loot or a stronger strike.", ARCANE, 200, false,
        "Ingot_Electrum 64,Crystal_Prisma 32,Crystal_Gold 24", "Crystal_Prisma 16"),
    SIGHT("Ore sight", "Outline ore within sixteen blocks.", ARCANE, 200, true,
        "Optic_Lens 32,Prospector 1,Ingot_Starsteel 1,Logic_Array 1", "Optic_Lens 4", NIGHT, PULL),
    VEIL("Veil", "Hide from players and Hunters. Blocks beam charging.", ARCANE, 100, true,
        "Rune_Crystal 8,Optic_Lens 16,Crystal_Prisma 8", "Optic_Lens 4", SIGHT),
    GATE("Gateway", "Open a portal back to the fitting site.", ARCANE, 250, true,
        "Echo_Shard 16,Carbon_Lattice 64,Unholy_Intelligence 1,Ingot_Silvered_Adamantite 32", "Echo_Shard 4"),
    FLIGHT("Flight", "Double jump to fly without a harness.", ARCANE, 500, true,
        "Lift_Impeller 64,Drone_Rotor 16,Ingot_Starsteel 16,Plutonium_Pellet 32", "Lift_Impeller 4", PLATE, GATE),

    GRAVITY("Lightstep", "Fall at half gravity.", ARCANE, 300, true,
        "Field_Winding 64,Prism_Wafer 48,Carbon_Fibre 8", "Field_Winding 4", FLIGHT),
    IMPACT("Impact", "+6 further damage on direct strikes.", ARCANE, 500, false,
        "Phase_Crystal 64,Prism_Wafer 64", "Phase_Crystal 4", ENDURE, AEGIS),
    IMMORTAL("Vital core", "+10 maximum health.", QUANTUM, 500, false,
        "Ingot_Silvered_Adamantite 32,Phase_Crystal 4,Uranium_Pellet 64,Prism_Wafer 64",
        "Ingot_Silvered_Adamantite 4", ENDURE, GRAVITY);

    public enum Discipline {
        MECHANICAL(Augmentations.RESEARCH, "Research Station"),
        QUANTUM("Circuitry_Quantum_Research", "Quantum Research"),
        ARCANE(Augmentations.ARCANE, "Arcane Research");

        public final String block, label;

        Discipline(String block, String label) {
            this.block = block;
            this.label = label;
        }
    }

    public final String title, effect;
    public final Discipline discipline;
    public final long energy;
    public final boolean switchable;
    public final List<Part> research, fitting;
    public final List<Implant> requires;

    public record Part(String item, int quantity) {
        public ItemStack stack() { return new ItemStack(item, quantity); }
    }

    Implant(String title, String effect, Discipline discipline, int millions, boolean switchable,
            String research, String fitting, Implant... requires) {
        this.title = title;
        this.effect = effect;
        this.discipline = discipline;
        this.energy = 1_000_000L * millions;
        this.switchable = switchable;
        this.research = parts(research);
        this.fitting = parts(fitting);
        this.requires = List.of(requires);
    }

    public String key() { return name().toLowerCase(Locale.ROOT); }

    private static List<Part> parts(String text) {
        return java.util.Arrays.stream(text.split(",")).map(part -> {
            var fields = part.split(" ");
            return new Part("Circuitry_" + fields[0], Integer.parseInt(fields[1]));
        }).toList();
    }

    public static Implant named(String key) {
        for (var design : values()) if (design.name().equalsIgnoreCase(key)) return design;
        return null;
    }
}
