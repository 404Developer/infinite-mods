package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.ItemEnergy;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** The stack carries the charge. Its model and meter are derived from that charge, never the reverse. */
public enum Equipment {
    DRILL("Circuitry_Electric_Drill", 10_000, 512),
    FORESTRY("Circuitry_Forestry_Tool", 10_000, 512),
    BANK("Circuitry_Power_Bank", 1_000_000, 10_000),
    PACK("Circuitry_Utility_Pack", 5_000_000, 10_000),
    BATTERY("Circuitry_Battery", 100_000, 1_000),
    HIGH_CAPACITY("Circuitry_High_Capacity_Battery", 1_000_000, 10_000);

    private static final String MODE = "CircuitryAlternate";
    private static final Map<String, Equipment> BY_ID = new HashMap<>();

    static {
        for (var kind : values()) {
            BY_ID.put(kind.id, kind);
            if (kind.portable()) {
                for (String suffix : new String[]{"_Low", "_Half", "_Full"}) {
                    BY_ID.put(kind.id + suffix, kind);
                }
            }
        }
    }

    private final String id;
    private final long capacity;
    private final long rate;

    Equipment(String id, long capacity, long rate) {
        this.id = id;
        this.capacity = capacity;
        this.rate = rate;
    }

    public String id() { return id; }
    public long capacity() { return capacity; }
    public long rate() { return rate; }
    public boolean tool() { return this == DRILL || this == FORESTRY; }
    boolean portable() { return tool() || this == BANK || this == PACK; }

    @Nullable
    public static Equipment of(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) || stack.getQuantity() != 1 ? null : BY_ID.get(stack.getItemId());
    }

    public static long energy(@Nullable ItemStack stack) {
        Equipment kind = of(stack);
        return kind == null ? 0 : Math.min(kind.capacity, ItemEnergy.get(stack));
    }

    public static boolean alternate(ItemStack stack) {
        return Boolean.TRUE.equals(stack.getFromMetadataOrNull(MODE, Codec.BOOLEAN));
    }

    public static ItemStack toggle(ItemStack stack) {
        var kind = of(stack);
        if (kind == null || !kind.tool() && kind != BANK) {
            return stack;
        }
        return charged(stack.withMetadata(MODE, Codec.BOOLEAN, !alternate(stack)), energy(stack));
    }

    static Message readout(ItemStack stack) {
        var kind = of(stack);
        boolean other = alternate(stack);
        String mode = switch (kind) {
            case DRILL -> other ? "seam" : "single";
            case FORESTRY -> other ? "tree" : "single";
            case BANK -> other ? "off" : "on";
            case PACK -> "worn";
            default -> throw new IllegalArgumentException("Use the battery meter for a placeable battery");
        };
        return Message.translation("circuitry.equipment.readout")
            .param("mode", Message.translation("circuitry.equipment." + mode))
            .param("energy", Format.number(energy(stack))).param("capacity", Format.number(kind.capacity));
    }

    /** Changing the lamps must preserve unrelated metadata, quality and mode. */
    @SuppressWarnings("deprecation") // The stack API exposes custom data through getMetadata().
    static ItemStack model(ItemStack stack, String id) {
        if (stack.getItemId().equals(id)) {
            return stack;
        }
        var copy = new ItemStack(id, 1, stack.getDurability(), stack.getMaxDurability(),
            stack.getQualityIndex(), stack.getMetadata());
        copy.setOverrideDroppedItemAnimation(stack.getOverrideDroppedItemAnimation());
        return copy;
    }

    public static ItemStack charged(ItemStack stack, long amount) {
        Equipment kind = of(stack);
        if (kind == null) {
            return stack;
        }
        long next = Math.clamp(amount, 0, kind.capacity);
        if (!kind.portable()) {
            return ItemEnergy.with(stack, next, kind.capacity);
        }
        long percent = next * 100 / kind.capacity;
        String suffix = next == 0 ? "" : percent <= 33 ? "_Low" : percent <= 66 ? "_Half" : "_Full";
        var result = model(stack, kind.id + suffix).withMetadata(ItemEnergy.KEY, next);
        var details = Message.join(readout(result), Message.raw("\n"), result.getItem().getDescriptionTranslationMessage());
        return result.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(result.getItem().getTranslationMessage(), details));
    }

    /** Add a meter to new tools and relocate the old title meter when a saved item reaches a player. */
    public static void updateMeters(ItemContainer items) {
        for (short slot = 0; slot < items.getCapacity(); slot++) {
            var stack = items.getItemStack(slot);
            var kind = of(stack);
            if (kind == null || !kind.portable()) {
                continue;
            }
            var display = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            if (display != null) {
                var name = display.getName();
                if (name == null || name.getChildren() == null || name.getChildren().stream()
                        .noneMatch(part -> "circuitry.equipment.readout".equals(part.getMessageId()))) {
                    continue;
                }
            }
            replace(items, slot, stack, charged(stack, energy(stack)));
        }
    }

    /** A compare-and-replace guard for both hands and unattended inventory transfers. */
    static boolean replace(ItemContainer items, short slot, ItemStack expected, ItemStack next) {
        return slot >= 0 && slot < items.getCapacity() && expected.equals(items.getItemStack(slot))
            && items.replaceItemStackInSlot(slot, expected, next).succeeded();
    }

    /** The pack supplies the whole tool belt first. A bank works only from the quick bar. */
    public static long supply(ItemContainer armor, ItemContainer bar, ItemContainer storage) {
        long moved = feed(armor, PACK, bar, storage);
        return moved > 0 ? moved : feed(bar, BANK, bar, storage);
    }

    private static long feed(ItemContainer source, Equipment kind, ItemContainer bar, ItemContainer storage) {
        for (short slot = 0; slot < source.getCapacity(); slot++) {
            ItemStack cell = source.getItemStack(slot);
            if (of(cell) != kind || kind == BANK && alternate(cell) || energy(cell) == 0) {
                continue;
            }
            long limit = kind == BANK ? 1_024 : 10_000;
            long moved = distribute(source, slot, bar, limit);
            return moved + distribute(source, slot, storage, limit - moved);
        }
        return 0;
    }

    /** One world-thread transaction per tool. Never debit for charge the tool refused. */
    private static long distribute(ItemContainer supply, short source, ItemContainer tools, long limit) {
        long moved = 0;
        for (short slot = 0; slot < tools.getCapacity() && moved < limit; slot++) {
            var tool = tools.getItemStack(slot);
            var kind = of(tool);
            if (kind == null || !kind.tool()) {
                continue;
            }
            var cell = supply.getItemStack(source);
            var provider = of(cell);
            if (provider != PACK && provider != BANK || provider == BANK && alternate(cell)) {
                break;
            }
            long available = energy(cell);
            long stored = energy(tool);
            long amount = Math.min(Math.min(limit - moved, kind.rate), Math.min(available, kind.capacity - stored));
            if (amount <= 0) {
                continue;
            }
            var less = charged(cell, available - amount);
            var more = charged(tool, stored + amount);
            if (!replace(supply, source, cell, less)) {
                break;
            }
            if (!replace(tools, slot, tool, more)) {
                replace(supply, source, less, cell);
                break;
            }
            moved += amount;
        }
        return moved;
    }
}
