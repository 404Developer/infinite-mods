package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nullable;

/** The three research trays take a board, a substrate and a functional part, in that order. */
public enum Augment {
    PROSPECTOR("Prospector", "Crouch to locate ore within five blocks.", null, 8192,
        "Logic_Board", "Silicon", 2, "Optic_Lens"),
    MAGNET("Magnet", "Collect nearby drops. Crouch to pause.", null, 10240,
        "Logic_Board", "Dust_Iron", 4, "Induction_Motor"),
    RECYCLER("Recycler", "Power Bank repairs a held gathering tool.", MAGNET, 16384,
        "Logic_Array", "Ingot_Carbide", 2, "Servo_Motor"),
    RESERVE("Reserve", "Power Bank tops up low oxygen.", PROSPECTOR, 12288,
        "Logic_Board", "Plastic", 4, "Insulated_Sleeve"),
    CONDUIT("Conduit", "Sunlight charges a hotbar Power Bank.", MAGNET, 20480,
        "Logic_Array", "Ingot_Electrum", 2, "Solar_Cell"),
    SURVEYOR("Surveyor", "Crouch and aim to inspect machinery.", PROSPECTOR, 15360,
        "Logic_Array", "Carbon_Sheet", 2, "Optic_Lens");

    private final String title;
    private final String effect;
    private final Augment prerequisite;
    private final long cost;
    private final String[] ids;
    private final int amount;

    Augment(String title, String effect, @Nullable Augment prerequisite, long cost,
            String board, String substrate, int amount, String part) {
        this.title = title;
        this.effect = effect;
        this.prerequisite = prerequisite;
        this.cost = cost;
        this.ids = new String[]{"Circuitry_" + board, "Circuitry_" + substrate, "Circuitry_" + part};
        this.amount = amount;
    }

    public String item() { return "Circuitry_Chip_" + title; }
    public String title() { return title; }
    public String effect() { return effect; }
    public long cost() { return cost; }
    @Nullable public Augment prerequisite() { return prerequisite; }

    public ItemStack[] ingredients() {
        return new ItemStack[]{new ItemStack(ids[0]), new ItemStack(ids[1], amount), new ItemStack(ids[2])};
    }

    boolean takes(boolean research, int slot, String id) {
        return research ? slot >= 0 && slot < ids.length && ids[slot].equals(id) : slot == 0 && item().equals(id);
    }

    int quantity(boolean research, int slot) {
        return research && slot == 1 ? amount : 1;
    }

    @Nullable
    static Augment named(String name) {
        for (Augment upgrade : values()) {
            if (upgrade.name().equals(name)) {
                return upgrade;
            }
        }
        return null;
    }
}
