package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.Set;
import javax.annotation.Nullable;

/** The cloth swatch stays in the player's hand. */
public final class DisplayInk {
    private static final String WOOL = "Cloth_Block_Wool_";
    private static final Set<String> COLOURS = Set.of("Black", "Blue", "Blue_Light", "Cyan", "Cyan_Light",
        "Gray", "Gray_Light", "Green", "Green_Light", "Orange", "Orange_Light", "Pink", "Pink_Light",
        "Purple", "Purple_Light", "Red", "Red_Light", "White", "Yellow", "Yellow_Light");

    private DisplayInk() {}

    public static String clean(String name) { return COLOURS.contains(name) ? name : ""; }

    @Nullable public static String swatch(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String id = stack.getItemId();
        if (FluidContainers.WATER.equals(id)) return "";
        if (!id.startsWith(WOOL)) return null;
        String name = id.substring(WOOL.length());
        return COLOURS.contains(name) ? name : null;
    }

    static String state(String ink, String glyph) {
        return ink.isEmpty() ? glyph : "Ink" + ink.replace("_", "") + glyph;
    }
}
