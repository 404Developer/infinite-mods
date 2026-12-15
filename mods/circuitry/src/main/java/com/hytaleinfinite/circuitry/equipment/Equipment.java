package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** The stack carries the charge. Its model and meter are derived from that charge, never the reverse. */
public enum Equipment {
    DRILL("Circuitry_Electric_Drill", 10_000, 512),
    FORESTRY("Circuitry_Forestry_Tool", 10_000, 512),
    BANK("Circuitry_Power_Bank", 1_000_000, 10_000),
    PACK("Circuitry_Utility_Pack", 5_000_000, 10_000),
    HELMET("Circuitry_Airframe_Helmet", 100_000, 1_024),
    HARNESS("Circuitry_Airframe_Harness", 5_000_000, 10_000),
    GLOVES("Circuitry_Airframe_Gloves", 100_000, 1_024),
    GREAVES("Circuitry_Airframe_Greaves", 100_000, 1_024),
    BATTERY("Circuitry_Battery", 100_000, 1_000),
    HIGH_CAPACITY("Circuitry_High_Capacity_Battery", 1_000_000, 10_000);

    private static final String MODE = "CircuitryAlternate";
    private static final String READOUT = "circuitry.equipment.readout";
    private static final String CHARGE = "circuitry.equipment.charge";
    private static final String GOLD = "#f4c56a";
    private static final String TEAL = "#72e4d2";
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
    public boolean suit() { return this == HELMET || this == HARNESS || this == GLOVES || this == GREAVES; }
    boolean portable() { return tool() || suit() || this == BANK || this == PACK; }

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
        if (kind != null && kind.suit()) {
            return SuitMode.cycle(stack);
        }
        if (kind == null || !kind.tool() && kind != BANK) {
            return stack;
        }
        return charged(stack.withMetadata(MODE, Codec.BOOLEAN, !alternate(stack)), energy(stack));
    }

    private Message mode(ItemStack stack) {
        boolean other = alternate(stack);
        String key = switch (this) {
            case DRILL -> other ? "seam" : "single";
            case FORESTRY -> other ? "tree" : "single";
            case BANK -> other ? "off" : "on";
            case PACK -> "worn";
            case HELMET, HARNESS, GLOVES, GREAVES -> SuitMode.of(stack).key();
            default -> throw new IllegalArgumentException("Use the battery meter for a placeable battery");
        };
        return Message.translation("circuitry.equipment." + key);
    }

    /** The short confirmation on a mode change stays on one line in chat. */
    static Message readout(ItemStack stack) {
        var kind = of(stack);
        return Message.translation(READOUT).param("mode", kind.mode(stack))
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
        return result.withMetadata(ItemDisplayMetadata.KEYED_CODEC, kind.display(result, next));
    }

    /** The first meter followed the item name. Later versions put it above the controls. */
    private static boolean meteredTitle(@Nullable Message title) {
        var parts = title == null ? null : title.getFormattedMessage().children;
        return parts != null && parts.length == 3 && " · ".equals(parts[1].rawText) && READOUT.equals(parts[2].messageId);
    }

    private static boolean startsWith(@Nullable Message message, String key) {
        var parts = message == null ? null : message.getFormattedMessage().children;
        return parts != null && parts.length >= 3 && key.equals(parts[0].messageId);
    }

    private ItemDisplayMetadata display(ItemStack stack, long amount) {
        var previous = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = previous == null ? null : previous.getName();
        if (title == null) {
            title = stack.getItem().getTranslationMessage();
        } else if (meteredTitle(title)) {
            title = title.getChildren().getFirst();
        }
        var instructions = previous == null ? null : previous.getDescription();
        if (instructions == null) {
            instructions = stack.getItem().getDescriptionTranslationMessage();
        } else if (startsWith(instructions, READOUT) || startsWith(instructions, CHARGE)) {
            // Retain the original paragraph, including custom text, across repeated charges.
            instructions = instructions.getChildren().getLast();
        }
        var details = Message.join(
            Message.translation(CHARGE).color(GOLD), Message.raw("  "),
            Message.translation("circuitry.equipment.amount").color(TEAL)
                .param("energy", Format.number(amount)).param("capacity", Format.number(capacity)),
            Message.raw("\n"),
            Message.translation("circuitry.equipment.mode").color(GOLD), Message.raw("  "), mode(stack).color(TEAL),
            Message.raw("\n\n"), instructions);
        return new ItemDisplayMetadata(title, details);
    }

    /** Only write fresh equipment or an old generated meter, leaving player labels alone. */
    public static void updateMeters(ItemContainer items) {
        for (short slot = 0; slot < items.getCapacity(); slot++) {
            var stack = items.getItemStack(slot);
            var kind = of(stack);
            if (kind == null || !kind.portable()) {
                continue;
            }
            var display = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            if (display != null && !meteredTitle(display.getName()) && !startsWith(display.getDescription(), READOUT)) {
                continue;
            }
            replace(items, slot, stack, charged(stack, energy(stack)));
        }
    }

    /** A compare-and-replace guard for both hands and unattended inventory transfers. */
    public static boolean replace(ItemContainer items, short slot, ItemStack expected, ItemStack next) {
        return slot >= 0 && slot < items.getCapacity() && expected.equals(items.getItemStack(slot))
            && items.replaceItemStackInSlot(slot, expected, next).succeeded();
    }

    /** One source per pulse. Gloves feed the tool belt, then the pack or bank can recharge worn gear. */
    public static long supply(ItemContainer armor, ItemContainer bar, ItemContainer storage) {
        long moved = feed(armor, GLOVES, armor, bar, storage);
        if (moved == 0) {
            moved = feed(armor, PACK, armor, bar, storage);
        }
        return moved > 0 ? moved : feed(bar, BANK, armor, bar, storage);
    }

    private static long feed(ItemContainer source, Equipment kind, ItemContainer armor, ItemContainer bar, ItemContainer storage) {
        for (short slot = 0; slot < source.getCapacity(); slot++) {
            ItemStack cell = source.getItemStack(slot);
            if (of(cell) != kind || kind == BANK && alternate(cell) || energy(cell) == 0) {
                continue;
            }
            if (kind == GLOVES) {
                if (slot != SuitMode.slot(GLOVES) || SuitMode.of(cell) != SuitMode.FEED
                        || cell.getMaxDurability() > 0 && cell.isBroken()) {
                    continue;
                }
                return distribute(source, slot, kind, bar, 512, false);
            }
            long limit = kind == BANK ? 1_024 : 10_000;
            long moved = distribute(source, slot, kind, armor, limit, true);
            moved += distribute(source, slot, kind, bar, limit - moved, false);
            return moved + distribute(source, slot, kind, storage, limit - moved, false);
        }
        return 0;
    }

    /** Share a refill across worn pieces so a large empty harness cannot starve the other slots. */
    private static long distribute(ItemContainer supply, short source, Equipment provider,
                                   ItemContainer tools, long limit, boolean worn) {
        int recipients = 0;
        if (worn) {
            for (short i = 0; i < tools.getCapacity(); i++) {
                var stack = tools.getItemStack(i);
                var kind = of(stack);
                if (kind != null && kind.suit() && energy(stack) < kind.capacity) {
                    recipients++;
                }
            }
        }
        long moved = 0;
        for (short slot = 0; slot < tools.getCapacity() && moved < limit; slot++) {
            var tool = tools.getItemStack(slot);
            var kind = of(tool);
            if (kind == null || !(kind.tool() && !worn || kind.suit() && provider != GLOVES)) {
                continue;
            }
            var cell = supply.getItemStack(source);
            if (of(cell) != provider || provider == BANK && alternate(cell)
                    || provider == GLOVES && SuitMode.of(cell) != SuitMode.FEED) {
                break;
            }
            long stored = energy(tool);
            if (stored >= kind.capacity) {
                continue;
            }
            long available = energy(cell);
            long share = Math.min(limit - moved, available);
            if (recipients > 0) {
                share = Math.ceilDiv(share, recipients--);
            }
            long amount = Math.min(share, Math.min(kind.rate, kind.capacity - stored));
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
