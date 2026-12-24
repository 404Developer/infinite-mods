package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Reusable instructions only. No stack read from a shopping list ever enters an inventory. */
public final class ShoppingListUse extends SimpleInstantInteraction {
    public static final String ITEM = "Kinetic_Shopping_List";
    public static final int ORDER_LIMIT = 4096;
    private static final String PARTIAL = "KineticAllowPartial";
    private static final String KEY = "KineticShoppingList";
    private static final String COST = "KineticShoppingCost";
    static final ArrayCodec<ItemStack> LINES = new ArrayCodec<>(ItemStack.CODEC, n -> {
        if (n > Parcel.SLOTS) throw new IllegalArgumentException("Shopping list exceeds nine lines");
        return new ItemStack[n];
    });
    public static final BuilderCodec<ShoppingListUse> CODEC = BuilderCodec
        .builder(ShoppingListUse.class, ShoppingListUse::new, SimpleInstantInteraction.CODEC)
        .documentation("Read a shopping list. Crouch to erase the writing.").build();

    static boolean paper(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && ITEM.equals(item.getItemId()) && item.getQuantity() == 1;
    }

    // Instructions may specify several physical stacks. A sale lot must fit one shipment.
    static boolean validOrder(List<ItemStack> lines) {
        if (lines.size() > Parcel.SLOTS) return false;
        var seen = new HashSet<ItemStack>();
        for (ItemStack line : lines) {
            if (ItemStack.isEmpty(line) || line.getQuantity() < 1 || line.getQuantity() > ORDER_LIMIT
                    || ITEM.equals(line.getItemId())) return false;
            var unit = line.withQuantity(1);
            if (!Parcel.packable(unit) || !seen.add(unit)) return false;
        }
        return true;
    }

    static boolean validShipment(List<ItemStack> lines) {
        if (validOrder(lines)) return true;
        if (lines.size() > BlueprintStation.MATERIALS) return false;
        int remaining = BlueprintStation.MAX_LAYOUT;
        var ids = new HashSet<String>();
        for (var line : lines) {
            if (ItemStack.isEmpty(line) || line.getQuantity() < 1 || line.getQuantity() > remaining
                    || !ids.add(line.getItemId()) || !BlueprintStation.billable(line.withQuantity(1))) return false;
            remaining -= line.getQuantity();
        }
        return true;
    }

    public static boolean partial(@Nullable ItemStack sheet) {
        if (!paper(sheet)) return false;
        try {
            return Boolean.TRUE.equals(sheet.getFromMetadataOrNull(PARTIAL, Codec.BOOLEAN));
        } catch (RuntimeException damaged) {
            return false;
        }
    }

    static boolean valid(List<ItemStack> lines) {
        if (lines.size() > Parcel.SLOTS) return false;
        var seen = new HashSet<ItemStack>();
        for (ItemStack line : lines) {
            if (!Parcel.packable(line) || paper(line) || line.getQuantity() > Parcel.LIMIT || !seen.add(line.withQuantity(1))) {
                return false;
            }
        }
        return true;
    }

    /** Null means damaged or unreadable. A clean sheet is an empty list. */
    @Nullable
    public static List<ItemStack> read(@Nullable ItemStack sheet) {
        if (!paper(sheet)) return null;
        try {
            ItemStack[] data = sheet.getFromMetadataOrNull(KEY, LINES);
            if (data == null) return List.of();
            List<ItemStack> lines = List.of(data);
            return validOrder(lines) ? lines : null;
        } catch (RuntimeException damaged) {
            return null;
        }
    }

    static String summary(List<ItemStack> lines) {
        return lines.stream().map(stack -> {
            if (FluidContainers.SAMPLE.equals(stack.getItemId())) {
                String fluid = FluidContainers.fluid(stack);
                if (!fluid.isEmpty()) return Format.number(stack.getQuantity()) + " " + FluidContainers.name(fluid) + " Canister";
            }
            return Format.items(stack);
        }).collect(Collectors.joining("\n"));
    }

    @Nullable
    public static ItemStack write(ItemStack sheet, List<ItemStack> lines) {
        return write(sheet, lines, null);
    }

    /** Quoted totals are for display. The actual debit is calculated at the register. */
    public static List<ItemStack> totals(@Nullable ItemStack sheet) {
        var quoted = cost(sheet);
        return quoted == null ? MarketBasket.prices(sheet) : List.of(quoted);
    }

    static boolean validPrice(@Nullable ItemStack price) {
        return !ItemStack.isEmpty(price) && price.getQuantity() >= 1 && price.getQuantity() <= StockMarket.MAX_PRICE
            && !ITEM.equals(price.getItemId()) && Parcel.packable(price.withQuantity(1));
    }

    /** A quoted price is for comparison only. Every purchase checks the live table. */
    @Nullable
    public static ItemStack cost(@Nullable ItemStack sheet) {
        if (!paper(sheet)) return null;
        try {
            ItemStack[] price = sheet.getFromMetadataOrNull(COST, LINES);
            return price != null && price.length == 1 && validPrice(price[0]) ? price[0] : null;
        } catch (RuntimeException damaged) {
            return null;
        }
    }

    @Nullable
    static ItemStack write(ItemStack sheet, List<ItemStack> lines, @Nullable ItemStack price) {
        return write(sheet, lines, price, false);
    }

    @Nullable
    public static ItemStack write(ItemStack sheet, List<ItemStack> lines, boolean partial) {
        return write(sheet, lines, null, partial);
    }

    @Nullable
    private static ItemStack write(ItemStack sheet, List<ItemStack> lines, @Nullable ItemStack price, boolean partial) {
        if (!paper(sheet) || !validOrder(lines) || price != null && !valid(lines)) return null;
        partial &= !lines.isEmpty();
        try {
            Message description = lines.isEmpty() ? sheet.getItem().getDescriptionTranslationMessage()
                : Message.raw(summary(lines) + (partial ? "\nAllow partial orders" : "") + (price == null ? "" : "\nTotal · " + Format.items(price)));
            ItemStack result = CraftOrder.clear(MarketBasket.clear(sheet)).withMetadata(KEY, LINES, lines.toArray(ItemStack[]::new))
                .withMetadata(PARTIAL, Codec.BOOLEAN, partial)
                .withMetadata(COST, LINES, price == null ? new ItemStack[0] : new ItemStack[]{price})
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                    new ItemDisplayMetadata(sheet.getItem().getTranslationMessage(), description));
            return lines.equals(read(result)) && partial == partial(result)
                && java.util.Objects.equals(price, cost(result)) ? result : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var entities = context.getCommandBuffer();
        var entity = context.getEntity();
        var sheet = context.getHeldItem();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (entity == null || entities == null || !paper(sheet) || hand == null
            || slot < 0 || slot >= hand.getCapacity() || !sheet.equals(hand.getItemStack(slot))) return;
        PlayerRef player = entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null) return;
        if (FreightUse.crouching(entities, entity)) {
            var blank = write(sheet, List.of());
            if (blank == null || !hand.replaceItemStackInSlot(slot, sheet, blank).succeeded()) return;
            context.setHeldItem(blank);
            player.sendMessage(Message.translation("kinetic.market.clear"));
        } else {
            var lines = read(sheet);
            var prices = totals(sheet);
            player.sendMessage(lines == null ? Message.translation("kinetic.market.invalid")
                : lines.isEmpty() ? Message.translation("kinetic.market.empty")
                : Message.join(Message.translation("kinetic.market.list"), Message.raw("\n" + summary(lines) + (partial(sheet) ? "\nAllow partial orders" : "")
                    + (prices.isEmpty() ? "" : "\nTotal\n" + summary(prices)))));
        }
        context.getState().state = InteractionState.Finished;
    }
}
