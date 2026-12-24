package com.hytaleinfinite.circuitry.journal;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** A suggested route. Names are stable save keys and the order is only for display. */
enum Goal {
    COBALT("Collect Cobalt Ore.", "Ore_Cobalt"),
    GENERATOR("Build a Fuel Generator.", "Circuitry_Fuel_Generator"),
    SURVEY("Make any Resonator."),
    FURNACE("Build a Powered Furnace.", "Circuitry_Powered_Furnace"),
    TURBINE("Build a Steam Turbine.", "Circuitry_Steam_Turbine"),
    PULVERIZER("Build a Pulverizer.", "Circuitry_Pulverizer"),
    FOUNDRY("Build a Foundry.", "Circuitry_Foundry"),

    ASSEMBLER("Build an Assembler.", "Circuitry_Assembler"),
    RUNNERS("Make Airframe Leggings.", Equipment.RUNNERS.id()),
    GREAVES("Make Airframe Greaves.", Equipment.GREAVES.id()),
    PACK("Make a Utility Pack.", Equipment.PACK.id()),
    HELMET("Make an Airframe Helmet.", Equipment.HELMET.id()),
    DRILL("Make an Electric Drill.", Equipment.DRILL.id()),
    NODE("Stand on a Resource Node."),

    CENTRIFUGE("Build a Centrifuge.", "Circuitry_Centrifuge"),
    PLASTIC("Produce Plastic.", "Circuitry_Plastic"),
    LAB("Build an Augmentation Station.", "Circuitry_Augmentation_Station"),
    CRUCIBLE("Build a Soul Crucible.", "Circuitry_Soul_Crucible"),
    OVERCHARGE("Carry an item with an applied rank 10 enchantment or higher."),
    LASER("Build a Mining Laser.", "Circuitry_Mining_Laser"),
    REACTOR("Build a Fission Reactor.", "Circuitry_Fission_Reactor"),

    PRISM("Collect Prism Dust.", "Circuitry_Prism_Dust"),
    FORGE("Build an Atomic Forge.", "Circuitry_Atomic_Forge"),
    STARSTEEL("Forge a Starsteel Ingot.", "Circuitry_Ingot_Starsteel"),
    CORE("Build a Prism Machine Core.", "Circuitry_Core_Prism"),
    GOLD("Produce a Gold Crystal.", "Circuitry_Crystal_Gold"),
    LOGIC("Build a Logic Array.", "Circuitry_Logic_Array"),
    INTELLIGENCE("Obtain Unholy Intelligence.", "Circuitry_Unholy_Intelligence");

    static final List<Goal> ALL = List.of(values());
    private static final Map<String, Goal> ITEMS = new HashMap<>();
    static {
        for (var goal : ALL) if (goal.item != null) ITEMS.put(goal.item, goal);
    }

    final String step;
    @Nullable private final String item;

    Goal(String step) { this(step, null); }

    Goal(String step, @Nullable String item) {
        this.step = step;
        this.item = item;
    }

    @Nullable
    static Goal carried(ItemStack stack) {
        var kind = Equipment.of(stack);
        if (kind != null && kind.resonator()) return SURVEY;
        return ITEMS.get(kind == null ? stack.getItemId() : kind.id());
    }
}
