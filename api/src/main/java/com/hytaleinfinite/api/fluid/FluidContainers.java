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

    public static boolean empty(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && EMPTY.equals(stack.getItemId());
    }

    /** Returns the fluid id, or an empty string if this item has no supported contents. */
    @Nonnull
    public static String fluid(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return "";
        }
        return switch (stack.getItemId()) {
            case WATER -> "Water";
            case LAVA -> "Lava";
            default -> "";
        };
    }

    /** Preview the result for one empty canister. Reserve room before consuming either input. */
    @Nullable
    public static ItemStack fill(@Nullable ItemStack stack, @Nonnull String fluid) {
        if (!empty(stack)) {
            return null;
        }
        return switch (fluid) {
            case "Water" -> new ItemStack(WATER, 1);
            case "Lava" -> new ItemStack(LAVA, 1);
            default -> null;
        };
    }

    @Nullable
    public static ItemStack drain(@Nullable ItemStack stack) {
        return fluid(stack).isEmpty() ? null : new ItemStack(EMPTY, 1);
    }
}
