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
    private static final String NAME = "KineticMailName";
    public static final int NAME_LENGTH = 25;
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

    /** Empty denotes a rejected label. Check server-side even for input from a constrained text box. */
    public static String clean(@Nullable String name) {
        if (name == null || name.length() > NAME_LENGTH) return "";
        String value = name.strip();
        return value.codePoints().allMatch(c -> Character.isLetterOrDigit(c) || " *.-_'".indexOf(c) >= 0)
            ? value : "";
    }

    /** Old numeric tags and train lines keep their integer representation. */
    public static int number(String name) {
        if (name.length() < 1 || name.length() > 2 || name.charAt(0) == '0') return 0;
        int result = 0;
        for (int i = 0; i < name.length(); i++) {
            int digit = name.charAt(i) - '0';
            if (digit < 0 || digit > 9) return 0;
            result = result * 10 + digit;
        }
        return result <= ADDRESSES ? result : 0;
    }

    public static String destination(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !TAG.equals(stack.getItemId()) && !box(stack)) return "";
        try {
            String name = stack.getFromMetadataOrNull(NAME, Codec.STRING);
            if (name != null && !name.isEmpty()) return clean(name);
        } catch (RuntimeException malformed) {
            return "";
        }
        int value = address(stack);
        return value == 0 ? "" : Integer.toString(value);
    }

    /** Only a receiving filter can expand '*'. Never interpret a sender's label as a pattern. */
    public static boolean matches(String filter, String address) {
        if (address.isEmpty() || filter.isEmpty()) return false;
        if (filter.indexOf('*') < 0) return filter.equalsIgnoreCase(address);
        int i = 0, j = 0, star = -1, retry = 0;
        while (j < address.length()) {
            if (i < filter.length() && filter.charAt(i) == '*') {
                star = i++;
                retry = j;
            } else if (i < filter.length() && filter.regionMatches(true, i, address, j, 1)) {
                i++;
                j++;
            } else if (star >= 0) {
                i = star + 1;
                j = ++retry;
            } else return false;
        }
        while (i < filter.length() && filter.charAt(i) == '*') i++;
        return i == filter.length();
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
        return tune(tag, Integer.toString(Math.clamp(number, 1, ADDRESSES)));
    }

    public static ItemStack tune(ItemStack tag, String address) {
        String value = clean(address);
        if (value.isEmpty() || !TAG.equals(tag.getItemId()) || tag.getQuantity() != 1) {
            return tag;
        }
        return label(tag, value, tag.getItem().getDescriptionTranslationMessage());
    }

    private static ItemStack label(ItemStack item, String address, Message text) {
        int number = number(address);
        var title = Message.join(item.getItem().getTranslationMessage(), Message.raw(" "),
            Message.translation("kinetic.freight.label").param("address", address));
        return item.withMetadata(DESTINATION, Codec.INTEGER, number)
            .withMetadata(NAME, Codec.STRING, number == 0 ? address : "")
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, text));
    }

    /** Read the full stack codec, including wear, inventory metadata and any data from other mods. */
    public static List<ItemStack> contents(@Nullable ItemStack box) {
        if (!box(box) || box.getQuantity() != 1 || destination(box).isEmpty()) {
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
        return address < 1 || address > ADDRESSES ? null : seal(stacks, Integer.toString(address), null);
    }

    @Nullable
    public static ItemStack seal(List<ItemStack> stacks, String address) {
        return seal(stacks, address, null);
    }

    /** A single redirect reuses the existing wrapper, including marks from other mods. */
    @Nullable
    static ItemStack seal(List<ItemStack> stacks, String address, @Nullable ItemStack existing) {
        address = clean(address);
        if (stacks.isEmpty() || stacks.size() > SLOTS || address.isEmpty()) {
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
