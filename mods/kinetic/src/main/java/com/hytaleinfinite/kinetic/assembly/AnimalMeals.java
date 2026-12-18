package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import java.util.HashMap;
import java.util.Map;

/** Foods accepted by the installed livestock roles. Each meal is paid by the machine. */
final class AnimalMeals {
    private static final Map<String, String> FOODS = new HashMap<>();

    static {
        food("Bison", "Cauliflower", "Bison_Calf");
        food("Boar", "Pumpkin", "Boar_Piglet");
        food("Camel", "Tomato", "Camel_Calf");
        food("Chicken", "Corn", "Chicken_Chick");
        food("Chicken_Desert", "Cotton", "Chicken_Desert_Chick");
        food("Cow", "Lettuce", "Cow_Calf");
        food("Goat", "Apple", "Goat_Kid");
        food("Horse", "Carrot", "Horse_Foal");
        food("Mosshorn", "Potato");
        food("Mosshorn_Plain", "Potato");
        food("Mouflon", "Apple", "Mouflon_Lamb");
        food("Pig", "Turnip", "Pig_Piglet");
        food("Pig_Wild", "Aubergine", "Pig_Wild_Piglet");
        food("Rabbit", "Carrot", "Bunny");
        food("Ram", "Apple", "Ram_Lamb");
        food("Sheep", "Lettuce", "Sheep_Lamb");
        food("Skrill", "Chilli", "Skrill_Chick");
        food("Turkey", "Corn", "Turkey_Chick");
        food("Warthog", "Onion", "Warthog_Piglet");
    }

    private AnimalMeals() {}

    private static void food(String adult, String crop, String... young) {
        String item = crop.equals("Apple") ? "Plant_Fruit_Apple" : "Plant_Crop_" + crop + "_Item";
        FOODS.put("Tamed_" + adult, item);
        for (String child : young) FOODS.put("Tamed_" + child, item);
    }

    static boolean supply(String id) {
        return (id.startsWith("Plant_Crop_") || id.equals("Plant_Fruit_Apple")) && FOODS.containsValue(id);
    }

    static boolean ready(Ref<EntityStore> animal, String role, ItemStack hand) {
        if (!hand.getItemId().equals(FOODS.get(role)) || !hand.isStackableWith(new ItemStack(hand.getItemId()))) return false;
        var store = animal.getStore();
        if (store.getExternalData().getWorld().getWorldConfig().isAllNPCFrozen()) return false;
        var states = store.getComponent(animal, StateSupport.getComponentType());
        var alarms = store.getComponent(animal, AlarmStore.getComponentType());
        if (states == null || alarms == null || states.inState("SeekFood", "Ate")) return false;
        var timer = alarms.get("Eat_Ready");
        if (timer == null || timer.isSet()) return false;
        String name = states.getStateName();
        return name != null && (name.startsWith("Idle") || name.startsWith("SeekFood") || name.startsWith("Greet"));
    }

    /** Enter the role's own meal state so it can restore health and manage its food and greeting alarms. */
    static boolean feed(Ref<EntityStore> animal, Deployer arm) {
        var store = animal.getStore();
        var states = store.getComponent(animal, StateSupport.getComponentType());
        if (states == null) return false;
        states.setState(animal, "SeekFood", "Ate", store);
        if (!states.inState("SeekFood", "Ate")) return false;
        arm.consumeOne();
        return true;
    }
}
