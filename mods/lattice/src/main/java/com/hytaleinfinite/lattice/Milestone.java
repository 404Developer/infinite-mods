package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Stable save keys and five routes through the Field Guide. Ingredients can
 * be collected before their chapter is opened, in any order. */
public enum Milestone {
    COPPER(1,"Ingredient_Bar_Copper"), CHARGER(1,"Charger"), COMPASS(1,"Meteorite_Compass"),
    CHARGED(1,"Charged_Prism"), PHASE(1,"Phase_Crystal"), GROWTH(1,"Growth_Accelerator"),
    GLASS(2,"Glass_Cable"), FACADE(2,"Facade"), TOOL(2,"Network_Tool"),
    BUS(2,"Storage_Bus"), RECURSIVE(2,"Interface"),
    PRESSES(3,"Logic_Press","Calculation_Press","Engineering_Press","Silicon_Press"),
    CONTROLLER(3,"Controller"), CELL(3,"Item_Cell_1K"), IO(3,"IO_Port"), PORTABLE(3,"Portable_Item_Cell_1K"),
    CRAFTING(4,"Crafting_Terminal"), PATTERN(4,"Pattern_Terminal"), UNIT(4,"Crafting_Unit"),
    TUNNEL(4,"Network_Tunnel"), QUANTUM(4,"Quantum_Link"),
    SMALL(5,"Smart_Cable"), MEDIUM(5,"Smart_Dense_Cable"), LARGE(5,"Controller"),
    SPATIAL(5,"Spatial_IO_Port"), EXPLORER(5,"Spatial_Pylon");

    static final List<Milestone> ALL=List.of(values());
    static final int GROUPS=5;
    final int group;
    final List<String> links;

    Milestone(int group,String... ids) {
        this.group=group;
        links=Arrays.stream(ids).map(id->id.startsWith("Ingredient_") ? id : "Lattice_"+id).toList();
    }

    String key() { return "lattice.progress."+name().toLowerCase(Locale.ROOT); }

    boolean announce() {
        return switch (this) {
            case COPPER, CELL, PORTABLE, UNIT, EXPLORER -> false;
            default -> true;
        };
    }
    ItemStack icon() { return new ItemStack(links.getFirst()); }

    static List<Milestone> page(int n) {
        return ALL.stream().filter(s->s.group==n).toList();
    }

    static Milestone forChannels(int used) {
        return used>=2048 ? LARGE : used>=128 ? MEDIUM : used>=8 ? SMALL : null;
    }
}
