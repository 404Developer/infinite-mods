package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One portable measure shared by fluid machines. Conversions never mutate the offered stack. */
public final class FluidContainers {
    public static final int VOLUME = 1_000;
    public static final String EMPTY = "Infinite_Canister";
    public static final String WATER = "Infinite_Canister_Water";
    public static final String LAVA = "Infinite_Canister_Lava";

    private static final String SAMPLE = EMPTY + "_Sample";
    private static final String CONTENT = "InfiniteCanisterFluid";

    private FluidContainers() {}

    @Nonnull
    public static String name(@Nonnull String id) {
        return switch (id) {
            case "CrudeOil" -> "Crude Oil";
            case "HeavyOil" -> "Heavy Oil";
            case "Slime_Red" -> "Red Slime";
            case "Tar_Void" -> "Void Tar";
            case "BuildersTea" -> "Builder's Tea";
            default -> id.replace('_', ' ');
        };
    }

    /** The original eight materials with dedicated industrial tank windows. */
    public static boolean industrialWindow(@Nonnull String fluid) {
        return switch (fluid) {
            case "Water", "Lava", "CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam" -> true;
            default -> false;
        };
    }

    @Nonnull
    public static String skin(@Nonnull String id) {
        if (industrialWindow(id)) return id;
        return switch (id) {
            case "Poison", "Slime", "Slime_Red", "Tar", "Tar_Void", "Honey", "Chocolate", "BuildersTea", "Milk" -> id;
            default -> "Sample";
        };
    }

    public static boolean supported(@Nonnull String fluid) {
        if (fluid.isBlank() || fluid.length() > 128) return false;
        if (!"Sample".equals(skin(fluid))) return true;
        if (WorldLiquids.hasSource(fluid)) return true;
        var asset = Fluid.getAssetMap().getAsset(fluid);
        return asset != null && asset != Fluid.EMPTY && !asset.isUnknown() && fluid.equals(asset.getId());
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
        if (SAMPLE.equals(key)) {
            String id = stack.getFromMetadataOrNull(CONTENT, Codec.STRING);
            return id != null && supported(id) ? id : "";
        }
        String id = key.substring(EMPTY.length() + 1);
        return !skin(id).equals("Sample") ? id : "";
    }

    /** Preview the result for one empty canister. Reserve room before consuming either input. */
    @Nullable
    public static ItemStack fill(@Nullable ItemStack stack, @Nonnull String fluid) {
        if (!empty(stack) || !supported(fluid)) return null;
        if (!skin(fluid).equals("Sample")) return new ItemStack(EMPTY + "_" + fluid, 1);
        var sample = new ItemStack(SAMPLE, 1).withMetadata(CONTENT, Codec.STRING, fluid);
        var title = Message.raw(name(fluid) + " Canister");
        return sample.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(title, sample.getItem().getDescriptionTranslationMessage()));
    }

    @Nullable
    public static ItemStack drain(@Nullable ItemStack stack) {
        return fluid(stack).isEmpty() ? null : new ItemStack(EMPTY, 1);
    }
}
