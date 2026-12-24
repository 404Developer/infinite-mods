package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One portable measure shared by fluid machines. Conversions never mutate the offered stack. */
public final class FluidContainers {
    public static final int VOLUME = 1_000;
    public static final String EMPTY = "Infinite_Canister";
    public static final String WATER = "Infinite_Canister_Water";
    public static final String LAVA = "Infinite_Canister_Lava";

    /** Container for a liquid identified by its saved ID instead of a dedicated item. */
    public static final String SAMPLE = EMPTY + "_Sample";
    private static final String CONTENT = "InfiniteCanisterFluid";

    private FluidContainers() {}

    /** Give an add-on liquid a stable canister identity without requiring a new item asset. */
    public static void register(String id, String displayName) {
        register(id, displayName, null);
    }

    /** Use a nonstandard source id for world transfers. World placement always requires a real asset. */
    public static void register(String id, String displayName, @Nullable String sourceId) {
        WorldLiquids.register(id, displayName, sourceId);
    }

    @Nonnull
    public static String name(@Nonnull String id) {
        String registered = WorldLiquids.name(id);
        if (registered != null) return registered;
        return switch (id) {
            case "CrudeOil" -> "Crude Oil";
            case "HeavyOil" -> "Heavy Oil";
            case "Slime_Red" -> "Red Slime";
            case "Tar_Void" -> "Void Tar";
            case "BuildersTea" -> "Builder's Tea";
            case "MosshornMilk" -> "Mosshorn Milk";
            case "Potion_Health" -> "Health Potion";
            case "Potion_Stamina" -> "Stamina Potion";
            case "Potion_Signature" -> "Energy Potion";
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
        if (!"Sample".equals(skin(fluid)) || WorldLiquids.name(fluid) != null) return true;
        if ("MosshornMilk".equals(fluid) || LiquidMeasure.potion(fluid) || WorldLiquids.hasSource(fluid)) return true;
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

    /** Exchange one container against a stable tank on its owning thread. With a stack,
     * reserve a second slot for the return before debiting either side. */
    public static boolean exchange(FluidPort tank, ItemContainer items, short slot, ItemStack held, ItemContainer inventory) {
        return exchange(tank, tank, items, slot, held, inventory);
    }

    /** A selected gauge always fills the carried item, even a compatible partly filled reservoir. */
    public static boolean collect(FluidPort source, ItemContainer items, short slot, ItemStack held, ItemContainer inventory) {
        return exchange(null, source, items, slot, held, inventory);
    }

    /** Directional machines normally pour into a feed and collect from a separate product tank. */
    public static boolean exchange(@Nullable FluidPort inlet, FluidPort outlet, ItemContainer items, short slot,
                                   ItemStack held, ItemContainer inventory) {
        if (ItemStack.isEmpty(held) || slot < 0 || slot >= items.getCapacity()) return false;
        var reservoir = TankExchange.unpack(held);
        // Use the same direction as an automatic tray. An inlet-only valve can top
        // up a partial tank, but it cannot let that tank empty into the block.
        boolean drain = inlet == null || (reservoir == null ? LiquidMeasure.empty(held)
            : reservoir.contents().amount() == 0 || !reservoir.contents().canExtract());
        FluidPort tank = drain ? outlet : inlet;
        var transfer = TankExchange.preview(tank, held, drain, reservoir);
        if (transfer == null) return false;
        String id = transfer.liquid();
        int volume = transfer.amount();
        if (id.isEmpty() || (drain ? tank.extract(id, volume, true) : tank.insert(id, volume, true)) != volume) {
            return false;
        }
        var result = transfer.result();
        if (!held.equals(items.getItemStack(slot))) return false;
        if (held.getQuantity() == 1) {
            if (!items.replaceItemStackInSlot(slot, held, result).succeeded()) return false;
        } else {
            var target = ContainerPort.of(inventory);
            if (target.insert(result, true) != 1 || !items.removeItemStackFromSlot(slot, 1).succeeded()) {
                return false;
            }
            if (target.insert(result, false) != 1) {
                items.setItemStackForSlot(slot, held, false);
                return false;
            }
        }
        if (drain) tank.extract(id, volume, false);
        else tank.insert(id, volume, false);
        return true;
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
