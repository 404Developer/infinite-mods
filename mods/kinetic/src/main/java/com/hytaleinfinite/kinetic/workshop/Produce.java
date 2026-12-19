package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Reload is expressed in twentieths of a second, independent of the world's tick rate. */
public enum Produce {
    POTATO("Potato", 6, 15),
    CARROT("Carrot", 5, 10),
    PUMPKIN("Pumpkin", 15, 100),
    MELON("Melon", "Kinetic_Melon", 10, 35, 1),
    CHILLI("Chilli", 4, 15),
    TOMATO("Tomato", 3, 8),
    CORN("Corn", 2, 20, 5),
    AUBERGINE("Aubergine", 7, 20),
    CAULIFLOWER("Cauliflower", 8, 25),
    COTTON("Cotton", 1, 10, 3),
    LETTUCE("Lettuce", 3, 10),
    ONION("Onion", 4, 12),
    RICE("Rice", 1, 15, 8),
    TURNIP("Turnip", 6, 12),
    WHEAT("Wheat", 2, 12, 3),
    APPLE("Apple", "Plant_Fruit_Apple", 5, 10, 1),
    AZURE("Azure", "Plant_Fruit_Azure", 4, 25, 1),
    BERRIES("Berries_Red", "Plant_Fruit_Berries_Red", 1, 5, 3),
    COCONUT("Coconut", "Plant_Fruit_Coconut", 12, 35, 1),
    MANGO("Mango", "Plant_Fruit_Mango", 6, 15, 1),
    PINKBERRY("Pinkberry", "Plant_Fruit_Pinkberry", 2, 5, 1),
    POISON("Poison", "Plant_Fruit_Poison", 3, 20, 1),
    SPIRAL("Spiral", "Plant_Fruit_Spiral", 2, 40, 1),
    WINDWILLOW("Windwillow", "Plant_Fruit_Windwillow", 2, 12, 1),
    EGG("Egg", "Food_Egg", 2, 8, 1);

    private static final Map<String, Produce> TYPES = new HashMap<>();
    static {
        for (var round : values()) TYPES.put(round.item, round);
    }

    private final String model, item;
    private final int power, reload, count;

    Produce(String name, int power, int reload) { this(name, power, reload, 1); }
    Produce(String name, int power, int reload, int count) {
        this(name, "Plant_Crop_" + name + "_Item", power, reload, count);
    }
    Produce(String name, String item, int power, int reload, int count) {
        this.model = "Kinetic_Shot_" + name;
        this.item = item;
        this.power = power;
        this.reload = reload;
        this.count = count;
    }

    @Nullable public static Produce of(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) ? null : TYPES.get(stack.getItemId());
    }
    @Nullable public ProjectileConfig projectile() { return ProjectileConfig.getAssetMap().getAsset(model); }
    public String item() { return item; }
    public int power() { return power; }
    public int reload() { return reload; }
    public int count() { return count; }

    /** Small pellets push lightly. A single heavy fruit carries the full impact. */
    public double knockback() {
        return switch (this) {
            case RICE, COTTON, BERRIES -> .05;
            case WHEAT, CORN, PINKBERRY, SPIRAL -> .1;
            case LETTUCE, EGG, TOMATO, CHILLI, POISON -> .2;
            case APPLE, AZURE, CARROT, ONION -> .35;
            case MANGO, TURNIP, POTATO -> .5;
            case AUBERGINE, CAULIFLOWER -> .75;
            case MELON, COCONUT -> 1;
            case PUMPKIN -> 1.5;
            case WINDWILLOW -> 2;
        };
    }
    public int delay(int tps) { return Math.max(1, (reload * tps + 19) / 20); }
}
