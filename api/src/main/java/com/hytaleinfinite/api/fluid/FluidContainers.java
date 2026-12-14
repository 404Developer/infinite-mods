package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One portable measure shared by fluid machines. Conversions never mutate the offered stack. */
public final class FluidContainers {
    public static final int VOLUME = 1_000;
    public static final String EMPTY = "Infinite_Canister";
    public static final String WATER = "Infinite_Canister_Water";
    public static final String LAVA = "Infinite_Canister_Lava";

    private FluidContainers() {}

    @Nonnull
    public static String name(@Nonnull String id) {
        return switch (id) {
            case "CrudeOil" -> "Crude Oil";
            case "HeavyOil" -> "Heavy Oil";
            default -> id;
        };
    }

    public static boolean supported(@Nonnull String fluid) {
        return switch (fluid) {
            case "Water", "Lava", "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam" -> true;
            default -> false;
        };
    }

    public static boolean empty(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && EMPTY.equals(stack.getItemId());
    }

    /** Returns the fluid id, or an empty string if this item has no supported contents. */
    @Nonnull
    public static String fluid(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return "";
        }
        String key = stack.getItemId();
        if (!key.startsWith(EMPTY + "_")) {
            return "";
        }
        String id = key.substring(EMPTY.length() + 1);
        return supported(id) ? id : "";
    }

    /** Preview the result for one empty canister. Reserve room before consuming either input. */
    @Nullable
    public static ItemStack fill(@Nullable ItemStack stack, @Nonnull String fluid) {
        return empty(stack) && supported(fluid) ? new ItemStack(EMPTY + "_" + fluid, 1) : null;
    }

    @Nullable
    public static ItemStack drain(@Nullable ItemStack stack) {
        return fluid(stack).isEmpty() ? null : new ItemStack(EMPTY, 1);
    }
}
