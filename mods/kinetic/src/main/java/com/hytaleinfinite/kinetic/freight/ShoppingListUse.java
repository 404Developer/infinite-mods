package com.hytaleinfinite.kinetic.freight;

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
import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Reusable instructions only. No stack read from a shopping list ever enters an inventory. */
public final class ShoppingListUse extends SimpleInstantInteraction {
    public static final String ITEM = "Kinetic_Shopping_List";
    private static final String KEY = "KineticShoppingList";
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

    static boolean valid(List<ItemStack> lines) {
        if (lines.size() > Parcel.SLOTS) return false;
        var seen = new HashSet<ItemStack>();
        for (ItemStack line : lines) {
            if (!Parcel.packable(line) || line.getQuantity() > Parcel.LIMIT || !seen.add(line.withQuantity(1))) {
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
            return valid(lines) && lines.stream().noneMatch(ShoppingListUse::paper) ? lines : null;
        } catch (RuntimeException damaged) {
            return null;
        }
    }

    private static String summary(List<ItemStack> lines) {
        return lines.stream().map(Format::items).collect(Collectors.joining("\n"));
    }

    @Nullable
    static ItemStack write(ItemStack sheet, List<ItemStack> lines) {
        if (!paper(sheet) || !valid(lines)) return null;
        try {
            Message description = lines.isEmpty() ? sheet.getItem().getDescriptionTranslationMessage()
                : Message.raw(summary(lines));
            ItemStack result = sheet.withMetadata(KEY, LINES, lines.toArray(ItemStack[]::new))
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                    new ItemDisplayMetadata(sheet.getItem().getTranslationMessage(), description));
            return lines.equals(read(result)) ? result : null;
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
            player.sendMessage(lines == null ? Message.translation("kinetic.market.invalid")
                : lines.isEmpty() ? Message.translation("kinetic.market.empty")
                : Message.join(Message.translation("kinetic.market.list"), Message.raw("\n" + summary(lines))));
        }
        context.getState().state = InteractionState.Finished;
    }
}
