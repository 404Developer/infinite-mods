package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/** A sealed item carries the stacks themselves. There is no separate inventory for a label to point at. */
public final class Parcel {
    public static final String SMALL = "Kinetic_Package";
    public static final String LARGE = "Kinetic_Large_Package";
    private static final List<String> STANDARD = List.of(SMALL, LARGE, "Kinetic_Flat_Package", "Kinetic_Tall_Package");
    private static final List<String> SPECIAL = List.of(
        "Kinetic_Sun_Package", "Kinetic_Moon_Package", "Kinetic_Oak_Package", "Kinetic_River_Package",
        "Kinetic_Crown_Package", "Kinetic_Hearth_Package", "Kinetic_Anchor_Package", "Kinetic_Gear_Package",
        "Kinetic_Finch_Package", "Kinetic_Hare_Package");
    private static final int SPECIAL_DRAWS = SPECIAL.size() * STANDARD.size();
    public static final int DRAWS = 7500 * SPECIAL_DRAWS;
    public static final String TAG = "Kinetic_Address_Tag";
    public static final int SLOTS = 9;
    public static final int LIMIT = 64;
    static final int ADDRESSES = 16;
    private static final String DESTINATION = "KineticDestination";
    private static final String NAME = "KineticMailName";
    public static final int NAME_LENGTH = 25;
    /** Deliberately unaddressed. An absent label on an old or malformed shell stays invalid. */
    public static final String BLANK = "(blank)";
    private static final String CONTENTS = "KineticFreightItems";
    private static final ArrayCodec<ItemStack> MANIFEST = new ArrayCodec<>(ItemStack.CODEC, size -> {
        if (size > SLOTS) throw new IllegalArgumentException("Too many stacks in one shipment");
        return new ItemStack[size];
    });

    private Parcel() {}

    public static boolean box(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (STANDARD.contains(stack.getItemId()) || SPECIAL.contains(stack.getItemId()));
    }

    /** Four ordinary sizes share the common draws. One draw in 7,500 yields a special seal. */
    public static String wrapper(int draw) {
        if (draw < 0 || draw >= DRAWS) throw new IllegalArgumentException("Invalid wrapper draw");
        return draw < SPECIAL_DRAWS ? SPECIAL.get(draw % SPECIAL.size()) : STANDARD.get(draw % STANDARD.size());
    }

    public static boolean reinforced(ItemStack box) {
        return LARGE.equals(box.getItemId()) || SPECIAL.contains(box.getItemId());
    }

    static boolean packable(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && !box(stack) && stack.isValid() && stack.getItem() != null
            && stack.getQuantity() > 0 && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    /** Empty denotes a rejected label. Check server-side even for input from a constrained text box. */
    public static String clean(@Nullable String name) {
        if (name == null || name.length() > NAME_LENGTH) return "";
        if (BLANK.equals(name)) return BLANK;
        String value = name.strip();
        return AddressPattern.valid(value) ? value : "";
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

    /** Both tags can route a parcel. Each pattern is tried against the other label as written. */
    public static boolean matches(String filter, String address) {
        if (filter.isEmpty() || address.isEmpty() || filter.length() > NAME_LENGTH || address.length() > NAME_LENGTH)
            return false;
        if (BLANK.equals(filter) || BLANK.equals(address)) return filter.equals(address) || filter.equals("*");
        if (AddressPattern.same(filter, address)) return true;
        return !AddressPattern.literal(filter) && AddressPattern.fits(filter, address)
            || !AddressPattern.literal(address) && AddressPattern.fits(address, filter);
    }

    /** Prefer a concrete destination to a group. A catch-all receives the remaining parcels. */
    public static int rank(String filter, String address) {
        if (!matches(filter, address)) return -1;
        return AddressPattern.literal(filter) ? 0 : filter.equals("*") ? 2 : 1;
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
            if (stacks == null || stacks.length == 0 || stacks.length > SLOTS) {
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
    public static ItemStack seal(List<ItemStack> stacks, String address, @Nullable ItemStack existing) {
        if (existing != null && (!box(existing) || existing.getQuantity() != 1)) return null;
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
            ItemStack shell = existing == null ? new ItemStack(wrapper(ThreadLocalRandom.current().nextInt(DRAWS))) : existing;
            shell = shell.withMetadata(CONTENTS, MANIFEST, stacks.toArray(ItemStack[]::new));
            ItemStack parcel = label(shell, address, Message.raw(manifest.toString()));
            return stacks.equals(contents(parcel)) ? parcel : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
