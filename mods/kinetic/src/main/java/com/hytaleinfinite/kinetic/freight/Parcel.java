package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import java.util.List;
import javax.annotation.Nullable;

/** A sealed item carries the stacks themselves. There is no separate inventory for a label to point at. */
public final class Parcel {
    public static final String SMALL = "Kinetic_Package";
    public static final String LARGE = "Kinetic_Large_Package";
    public static final String TAG = "Kinetic_Address_Tag";
    public static final int SLOTS = 9;
    public static final int LIMIT = 64;
    static final int ADDRESSES = 16;
    private static final String DESTINATION = "KineticDestination";
    private static final String CONTENTS = "KineticFreightItems";
    private static final ArrayCodec<ItemStack> MANIFEST = new ArrayCodec<>(ItemStack.CODEC, size -> {
        if (size > SLOTS) throw new IllegalArgumentException("Too many stacks in one shipment");
        return new ItemStack[size];
    });

    private Parcel() {}

    public static boolean box(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (SMALL.equals(stack.getItemId()) || LARGE.equals(stack.getItemId()));
    }

    static boolean packable(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && !box(stack) && stack.isValid() && stack.getItem() != null
            && stack.getQuantity() > 0 && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    /** A fresh tag starts at one. An unlabelled shell from the item catalogue is never valid freight. */
    public static int address(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return 0;
        }
        boolean tag = TAG.equals(stack.getItemId());
        if (!tag && !box(stack)) {
            return 0;
        }
        try {
            Integer number = stack.getFromMetadataOrNull(DESTINATION, Codec.INTEGER);
            if (number == null) return tag ? 1 : 0;
            return number >= 1 && number <= ADDRESSES ? number : 0;
        } catch (RuntimeException malformed) {
            return 0;
        }
    }

    public static ItemStack tune(ItemStack tag, int number) {
        if (!TAG.equals(tag.getItemId()) || tag.getQuantity() != 1) {
            return tag;
        }
        return label(tag, Math.clamp(number, 1, ADDRESSES), tag.getItem().getDescriptionTranslationMessage());
    }

    private static ItemStack label(ItemStack item, int number, Message text) {
        var title = Message.join(item.getItem().getTranslationMessage(), Message.raw(" "),
            Message.translation("kinetic.freight.label").param("address", number));
        return item.withMetadata(DESTINATION, Codec.INTEGER, number)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, text));
    }

    /** Read the full stack codec, including wear, inventory metadata and any data from other mods. */
    public static List<ItemStack> contents(@Nullable ItemStack box) {
        if (!box(box) || box.getQuantity() != 1 || address(box) == 0) {
            return List.of();
        }
        try {
            ItemStack[] stacks = box.getFromMetadataOrNull(CONTENTS, MANIFEST);
            if (stacks == null || stacks.length == 0 || stacks.length > SLOTS
                || (stacks.length > 1) != LARGE.equals(box.getItemId())) {
                return List.of();
            }
            for (ItemStack stack : stacks) {
                if (!packable(stack) || stack.getQuantity() > LIMIT) {
                    return List.of();
                }
            }
            return List.of(stacks);
        } catch (RuntimeException malformed) {
            // Keep damaged or unavailable freight sealed so it can be retrieved when its items return.
            return List.of();
        }
    }

    /** Merge compatible withdrawals without discarding variant metadata, wear or stack limits. */
    static void combine(List<ItemStack> contents, ItemStack stack) {
        int left = stack.getQuantity();
        int limit = Math.min(LIMIT, stack.getItem().getMaxStack());
        for (int i = 0; i < contents.size(); i++) {
            ItemStack held = contents.get(i);
            if (held.getQuantity() >= limit || !StockNetwork.matches(stack, held)) continue;
            int amount = Math.min(left, limit - held.getQuantity());
            contents.set(i, held.withQuantity(held.getQuantity() + amount));
            left -= amount;
            if (left == 0) return;
        }
        contents.add(stack.withQuantity(left));
    }

    /** Called only with stacks that have left an actual source. Failed encodes leave those stacks in the machine. */
    @Nullable
    public static ItemStack seal(List<ItemStack> stacks, int address) {
        return seal(stacks, address, null);
    }

    /** A single redirect reuses the existing wrapper, including marks from other mods. */
    @Nullable
    static ItemStack seal(List<ItemStack> stacks, int address, @Nullable ItemStack existing) {
        if (stacks.isEmpty() || stacks.size() > SLOTS || address < 1 || address > ADDRESSES) {
            return null;
        }
        StringBuilder manifest = new StringBuilder();
        try {
            for (ItemStack stack : stacks) {
                if (!packable(stack) || stack.getQuantity() > LIMIT) {
                    return null;
                }
                if (!manifest.isEmpty()) {
                    manifest.append('\n');
                }
                manifest.append(Format.items(stack));
            }
            ItemStack shell = existing == null ? new ItemStack(stacks.size() == 1 ? SMALL : LARGE, 1) : existing;
            shell = shell.withMetadata(CONTENTS, MANIFEST, stacks.toArray(ItemStack[]::new));
            ItemStack parcel = label(shell, address, Message.raw(manifest.toString()));
            return stacks.equals(contents(parcel)) ? parcel : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
