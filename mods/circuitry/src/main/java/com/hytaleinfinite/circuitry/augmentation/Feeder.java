package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nullable;

/** Prepared meals and safe raw ingredients require separate permission from the wearer. */
enum Feeder {
    RATION(0, false), PRODUCE(0, false), RAW_MEAT(0, true),
    VEGETABLE(1, false), GRILL(1, true), SALAD(2, false), KEBAB(2, true),
    FEAST(3, false), PIE(3, true);

    enum Diet {
        RATIONS("Rations only"), MEALS("Rations and prepared meals"),
        RAW("Rations, produce and common raw meat"), ALL("Rations, meals, produce and common raw meat");

        final String label;

        Diet(String label) { this.label = label; }

        static Diet of(AugmentProfile p) {
            return p.raw ? p.meals ? ALL : RAW : p.meals ? MEALS : RATIONS;
        }

        void cycle(AugmentProfile p) {
            var next = values()[(ordinal() + 1) % values().length];
            p.meals = next == MEALS || next == ALL;
            p.raw = next == RAW || next == ALL;
        }
    }

    private final int tier;
    private final boolean meat;

    Feeder(int tier, boolean meat) {
        this.tier = tier;
        this.meat = meat;
    }

    private int healing() { return 10 + tier * 5; }

    @Nullable private static Feeder meal(String item) {
        return switch (item) {
            case "Food_Bread", "Food_Cheese", "Food_Egg", "Food_Popcorn" -> RATION;
            // Explicit native healing foods. Skip poison, inedible crop items, mushrooms and trophy fish.
            case "Plant_Crop_Aubergine_Item", "Plant_Crop_Carrot_Item", "Plant_Crop_Cauliflower_Item",
                    "Plant_Crop_Chilli_Item", "Plant_Crop_Corn_Item", "Plant_Crop_Lettuce_Item",
                    "Plant_Crop_Onion_Item", "Plant_Crop_Potato_Item", "Plant_Crop_Pumpkin_Item",
                    "Plant_Crop_Rice_Item", "Plant_Crop_Tomato_Item", "Plant_Crop_Turnip_Item",
                    "Plant_Fruit_Apple", "Plant_Fruit_Azure", "Plant_Fruit_Berries_Red", "Plant_Fruit_Coconut",
                    "Plant_Fruit_Mango", "Plant_Fruit_Pinkberry", "Plant_Fruit_Spiral", "Plant_Fruit_Windwillow" -> PRODUCE;
            case "Food_Beef_Raw", "Food_Chicken_Raw", "Food_Fish_Raw", "Food_Pork_Raw", "Food_Wildmeat_Raw" -> RAW_MEAT;
            case "Food_Fish_Grilled", "Food_Wildmeat_Cooked" -> GRILL;
            case "Food_Vegetable_Cooked" -> VEGETABLE;
            case "Food_Kebab_Meat" -> KEBAB;
            case "Food_Kebab_Fruit", "Food_Kebab_Vegetable", "Food_Kebab_Mushroom",
                    "Food_Salad_Berry", "Food_Salad_Mushroom" -> SALAD;
            case "Food_Pie_Apple", "Food_Pie_Pumpkin", "Food_Salad_Caesar" -> FEAST;
            case "Food_Pie_Meat" -> PIE;
            default -> null;
        };
    }

    private boolean allowed(AugmentProfile profile) {
        return switch (this) {
            case RATION -> true;
            case PRODUCE, RAW_MEAT -> profile.raw;
            default -> profile.meals;
        };
    }

    static boolean eat(Ref<EntityStore> wearer, EntityStatMap stats, float missing, AugmentProfile profile) {
        var items = InventoryComponent.getCombined(wearer.getStore(), wearer, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        Feeder choice = null;
        short slot = -1;
        ItemStack held = null;
        for (short i = 0; i < items.getCapacity(); i++) {
            var item = items.getItemStack(i);
            if (ItemStack.isEmpty(item)) continue;
            var candidate = meal(item.getItemId());
            if (candidate == null || !candidate.allowed(profile) || candidate.healing() > missing
                    || choice != null && candidate.tier <= choice.tier
                    || !item.isStackableWith(new ItemStack(item.getItemId()))) continue;
            choice = candidate;
            slot = i;
            held = item;
            if (!profile.meals || choice.tier == 3) break;
        }
        if (choice == null || !items.removeItemStackFromSlot(slot, held, 1).succeeded()) return false;
        stats.addStatValue(DefaultEntityStatTypes.getHealth(), choice.healing());
        if (choice == PRODUCE) choice.buff(wearer, "HealthRegen_Buff_T");
        else if (choice.tier > 0) {
            choice.buff(wearer, "HealthRegen_Buff_T");
            choice.buff(wearer, choice.meat ? "Meat_Buff_T" : "FruitVeggie_Buff_T");
        }
        return true;
    }

    /** Follow the native meal groups. A lesser serving cannot replace a stronger buff. */
    private void buff(Ref<EntityStore> wearer, String group) {
        var store = wearer.getStore();
        var effects = store.getComponent(wearer, EffectControllerComponent.getComponentType());
        var map = EntityEffect.getAssetMap();
        var effect = map.getAsset(this == PRODUCE ? "HealthRegen_Buff_Raw" : group + tier);
        if (effects == null || effect == null) return;
        for (int above = tier + 1; above <= 3; above++) {
            int index = map.getIndexOrDefault(group + above, -1);
            if (index >= 0 && effects.hasEffect(index)) return;
        }
        if (!effects.addEffect(wearer, effect, store) || this == PRODUCE) return;
        if (group.equals("HealthRegen_Buff_T")) {
            int raw = map.getIndexOrDefault("HealthRegen_Buff_Raw", -1);
            if (raw >= 0 && effects.hasEffect(raw)) effects.removeEffect(wearer, raw, store);
        }
        for (int below = 1; below < tier; below++) {
            int index = map.getIndexOrDefault(group + below, -1);
            if (index >= 0 && effects.hasEffect(index)) effects.removeEffect(wearer, index, store);
        }
    }
}
