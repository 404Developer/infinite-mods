package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/** Preview one complete container transfer, including the exact item left in the hand or machine. */
public record LiquidMeasure(String liquid, int amount, ItemStack result) {
    public static final String BUCKET = "Container_Bucket";
    public static final String WOODEN_BUCKET = "Deco_Bucket";
    public static final String TANKARD = "Deco_Tankard";
    public static final String WATER = "*Container_Bucket_State_Filled_Water";
    public static final String MILK = "*Container_Bucket_State_Filled_Milk";
    public static final String MOSSHORN = "*Container_Bucket_State_Filled_Mosshorn_Milk";
    public static final String MUG = "*Deco_Tankard_State_Filled_Water";
    public static final int CUP = 250;
    private static final String BOTTLE = "Potion_Empty";

    private static final Map<String, String> drinks = new ConcurrentHashMap<>();

    /** Installed food packs may offer one quarter-bucket drink for a standard empty bottle. */
    public static void registerDrink(String itemId, String liquid) {
        drinks.put(itemId, liquid);
    }

    public static boolean drink(String itemId) { return drinks.containsKey(itemId); }

    /** Only actual consumables are eligible. Decorative bottles and item templates stay items. */
    public static boolean potion(String id) {
        if (!id.startsWith("Potion_") || id.startsWith(BOTTLE) || id.equals("Potion_Template")) return false;
        Item item = Item.getAssetMap().getAsset(id);
        return item != null && id.equals(item.getId()) && item.isConsumable();
    }

    private static String bottle(String id) {
        if (id.endsWith("_Lesser") || id.endsWith("_Small")) return BOTTLE + "_Small";
        return id.endsWith("_Large") ? BOTTLE + "_Large" : BOTTLE;
    }

    public static boolean empty(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        return switch (stack.getItemId()) {
            case BUCKET, WOODEN_BUCKET, TANKARD, BOTTLE, "Potion_Empty_Small", "Potion_Empty_Large", FluidContainers.EMPTY -> true;
            default -> false;
        };
    }

    @Nullable
    public static LiquidMeasure fill(@Nullable ItemStack stack, String liquid) {
        if (liquid.isEmpty() || !empty(stack)) return null;
        String key = stack.getItemId();
        if (key.equals(FluidContainers.EMPTY)) {
            var filled = FluidContainers.fill(stack, liquid);
            return filled == null ? null : new LiquidMeasure(liquid, FluidContainers.VOLUME, filled);
        }
        if (key.equals(BUCKET) || key.equals(WOODEN_BUCKET)) {
            String item = switch (liquid) {
                case "Water" -> WATER;
                case "Milk" -> MILK;
                case "MosshornMilk" -> MOSSHORN;
                default -> null;
            };
            if (item == null) return null;
            var state = key.equals(BUCKET) ? item : item.replace(BUCKET, WOODEN_BUCKET);
            return new LiquidMeasure(liquid, FluidContainers.VOLUME, new ItemStack(state));
        }
        if (key.equals(TANKARD)) return liquid.equals("Water") ? new LiquidMeasure(liquid, CUP, new ItemStack(MUG)) : null;
        if (key.equals(BOTTLE)) {
            for (var drink : drinks.entrySet()) {
                if (liquid.equals(drink.getValue()) && Item.getAssetMap().getAsset(drink.getKey()) != null) {
                    return new LiquidMeasure(liquid, CUP, new ItemStack(drink.getKey()));
                }
            }
        }
        return potion(liquid) && key.equals(bottle(liquid)) ? new LiquidMeasure(liquid, CUP, new ItemStack(liquid)) : null;
    }

    @Nullable
    public static LiquidMeasure drain(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String key = stack.getItemId();
        boolean wooden = key.startsWith("*" + WOODEN_BUCKET + "_State_Filled_");
        String bucket = wooden ? key.replace(WOODEN_BUCKET, BUCKET) : key;
        if (bucket.equals(WATER) || bucket.equals(MILK) || bucket.equals(MOSSHORN)) {
            String liquid = bucket.equals(WATER) ? "Water" : bucket.equals(MILK) ? "Milk" : "MosshornMilk";
            return new LiquidMeasure(liquid, FluidContainers.VOLUME, new ItemStack(wooden ? WOODEN_BUCKET : BUCKET));
        }
        if (key.equals(MUG)) return new LiquidMeasure("Water", CUP, new ItemStack(TANKARD));
        String beverage = drinks.get(key);
        if (beverage != null) return new LiquidMeasure(beverage, CUP, new ItemStack(BOTTLE));
        if (potion(key)) return new LiquidMeasure(key, CUP, new ItemStack(bottle(key)));
        String id = FluidContainers.fluid(stack);
        return id.isEmpty() ? null : new LiquidMeasure(id, FluidContainers.VOLUME, new ItemStack(FluidContainers.EMPTY));
    }
}
