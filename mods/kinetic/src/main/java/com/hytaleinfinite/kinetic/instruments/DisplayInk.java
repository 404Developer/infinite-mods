package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.kinetic.building.WorkshopColours;
import javax.annotation.Nullable;

/** The cloth swatch stays in the player's hand. */
public final class DisplayInk {
    private static final String WOOL = "Cloth_Block_Wool_";

    private DisplayInk() {}

    public static String clean(String name) { return WorkshopColours.WOOL.contains(name) ? name : ""; }

    @Nullable public static String swatch(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String id = stack.getItemId();
        if (FluidContainers.WATER.equals(id)) return "";
        if (!id.startsWith(WOOL)) return null;
        String name = id.substring(WOOL.length());
        return WorkshopColours.WOOL.contains(name) ? name : null;
    }

    static String state(String ink, String glyph) {
        return ink.isEmpty() ? glyph : "Ink" + ink.replace("_", "") + glyph;
    }
}
