package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** The stack carries the charge. Its model and meter are derived from that charge, never the reverse. */
public enum Equipment {
    DRILL("Circuitry_Electric_Drill", 10_000, 512),
    FORESTRY("Circuitry_Forestry_Tool", 12_000, 512),
    CRYSTAL("Circuitry_Crystal_Resonator", 10_000, 512),
    SILVER("Circuitry_Silver_Resonator", 10_000, 512),
    DEEP("Circuitry_Deep_Resonator", 10_000, 512),
    OIL("Circuitry_Oil_Resonator", 10_000, 512),
    NODE("Circuitry_Node_Resonator", 10_000, 512),
    RAILGUN("Circuitry_Pulse_Railgun", 5_000_000, 250_000),
    MACE("Circuitry_Storm_Mace", 500_000, 50_000),
    BANK("Circuitry_Power_Bank", 1_000_000, 10_000),
    PACK("Circuitry_Utility_Pack", 5_000_000, 10_000),
    HELMET("Circuitry_Airframe_Helmet", 100_000, 1_024),
    HARNESS("Circuitry_Airframe_Harness", 5_000_000, 10_000),
    PULSE("Circuitry_Airframe_Pulse", 100_000, 1_024),
    VECTOR("Circuitry_Airframe_Vector", 100_000, 1_024),
    ION("Circuitry_Airframe_Ion", 5_000_000, 10_000),
    RUNNERS("Circuitry_Airframe_Runners", 100_000, 1_024),
    GLOVES("Circuitry_Airframe_Gloves", 100_000, 1_024),
    GREAVES("Circuitry_Airframe_Greaves", 100_000, 1_024),
    BATTERY("Circuitry_Battery", 100_000, 1_000),
    HIGH_CAPACITY("Circuitry_High_Capacity_Battery", 1_000_000, 10_000);

    private static final String MODE = "CircuitryAlternate";
    private static final String SHARE = "CircuitrySharePower";
    private static final String FUEL = "CircuitryJetFuel";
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
    public boolean resonator() { return this == CRYSTAL || this == SILVER || this == DEEP || this == OIL || this == NODE; }
    boolean handheld() { return tool() || resonator() || this == RAILGUN || this == MACE; }
    public boolean suit() { return this == HELMET || jetpack() || this == GLOVES || this == GREAVES || this == RUNNERS; }
    public boolean jetpack() { return this == HARNESS || this == PULSE || this == VECTOR || this == ION; }
    public boolean glider() { return this == VECTOR || this == ION; }
    boolean sharingPack() { return this == HARNESS || this == ION; }
    public int fuelCapacity() { return !jetpack() ? 0 : this == PULSE || this == VECTOR ? 4_000 : 32_000; }
    public int fuelPulse() { return this == PULSE || this == VECTOR ? 40 : 60; }
    public long electricPulse() { return this == PULSE || this == VECTOR ? 512 : 1024; }
    public float thrust() {
        return switch (this) { case PULSE -> .4f; case VECTOR -> .6f; case ION -> 1.4f; default -> 1.5f; };
    }

    public static int fuel(@Nullable ItemStack stack) {
        var kind = of(stack);
        if (kind == null || !kind.jetpack()) return 0;
        Integer amount = stack.getFromMetadataOrNull(FUEL, Codec.INTEGER);
        return amount == null ? 0 : Math.clamp(amount, 0, kind.fuelCapacity());
    }

    public static ItemStack fuelled(ItemStack stack, int amount) {
        var kind = of(stack);
        if (kind == null || !kind.jetpack()) return stack;
        return charged(stack.withMetadata(FUEL, Codec.INTEGER, Math.clamp(amount, 0, kind.fuelCapacity())), energy(stack));
    }
    boolean portable() { return handheld() || suit() || this == BANK || this == PACK; }

    @Nullable
    public static Equipment of(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) || stack.getQuantity() != 1 ? null : BY_ID.get(stack.getItemId());
    }

    @Nullable
    public static Rechargeable rechargeable(ItemStack stack) {
        var kind = of(stack);
        return kind == null ? null : new Rechargeable(energy(stack), kind.capacity, kind.rate, kind.handheld(),
            amount -> charged(stack, amount));
    }

    public static long energy(@Nullable ItemStack stack) {
        Equipment kind = of(stack);
        return kind == null ? 0 : Math.min(kind.capacity, ItemEnergy.get(stack));
    }

    /** Discount electric work only. Fuel and transfers always pay the full amount delivered.
     * Round the saving down once per job so even the smallest action still draws power. */
    public static long operatingCost(ItemStack stack, long full) {
        Equipment kind = of(stack);
        if (kind == null || !kind.handheld() && !kind.jetpack() || full <= 0) return full;
        int ranks = Math.min(6, Glyph.INDUCTION.level(stack));
        long saving = full / 8 * ranks + full % 8 * ranks / 8;
        return full - saving;
    }

    public static boolean alternate(ItemStack stack) {
        return Boolean.TRUE.equals(stack.getFromMetadataOrNull(MODE, Codec.BOOLEAN));
    }

    private static boolean sharing(ItemStack stack) {
        return Boolean.TRUE.equals(stack.getFromMetadataOrNull(SHARE, Codec.BOOLEAN));
    }

    static ItemStack toggleSharing(ItemStack stack) {
        var kind = of(stack);
        return kind != null && kind.sharingPack()
            ? charged(stack.withMetadata(SHARE, Codec.BOOLEAN, !sharing(stack)), energy(stack)) : stack;
    }

    public static ItemStack toggle(ItemStack stack) {
        var kind = of(stack);
        if (kind != null && kind.suit()) {
            return SuitMode.cycle(stack);
        }
        if (kind == null || !kind.tool() && kind != BANK && kind != RAILGUN) {
            return stack;
        }
        return charged(stack.withMetadata(MODE, Codec.BOOLEAN, !alternate(stack)), energy(stack));
    }

    private Message mode(ItemStack stack) {
        boolean other = alternate(stack);
        String key = switch (this) {
            case DRILL -> other ? "seam" : "single";
            case FORESTRY -> other ? "tree" : "single";
            case CRYSTAL, SILVER, DEEP, OIL, NODE -> "resonator";
            case RAILGUN -> other ? "cutting" : "burst";
            case MACE -> "strike";
            case BANK -> other ? "off" : "on";
            case PACK -> "worn";
            case HELMET, HARNESS, GLOVES, GREAVES, RUNNERS, PULSE, VECTOR, ION -> SuitMode.of(stack).key();
            default -> throw new IllegalArgumentException("Use the battery meter for a placeable battery");
        };
        var selected = Message.translation("circuitry.equipment." + key);
        if (!sharingPack() || !sharing(stack)) return selected;
        return SuitMode.of(stack) == SuitMode.OFF ? Message.translation("circuitry.equipment.sharePaused")
            : Message.translation("circuitry.equipment.share").param("mode", selected);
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
            var previous = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var updated = ItemEnergy.with(stack, next, kind.capacity);
            if (previous == null || previous.getName() == null) return updated;
            var meter = updated.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            return updated.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(previous.getName(), meter.getDescription()));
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
        Message fuel = fuel(stack) > 0 ? Message.translation("circuitry.equipment.jetFuel")
            .param("amount", Format.number(fuel(stack))).param("capacity", Format.number(fuelCapacity())) : null;
        var details = Message.join(
            Message.translation(CHARGE).color(GOLD), Message.raw("  "),
            Message.translation("circuitry.equipment.amount").color(TEAL)
                .param("energy", Format.number(amount)).param("capacity", Format.number(capacity)),
            Message.raw("\n"),
            Message.translation("circuitry.equipment.mode").color(GOLD), Message.raw("  "), mode(stack).color(TEAL),
            fuel == null ? Message.raw("\n\n") : Message.join(Message.raw("\n"), fuel, Message.raw("\n\n")), instructions);
        return new ItemDisplayMetadata(title, details);
    }

    /** Keep a saved Starsteel mode visible. Preserve custom labels and the outer glyph line. */
    static ItemStack pickMeter(ItemStack stack) {
        var selection = stack.getFromMetadataOrNull(FieldTools.AREA, Codec.BOOLEAN);
        if (selection == null) return stack;
        String key = selection ? "circuitry.equipment.pickArea" : "circuitry.equipment.pickSpecimen";
        var previous = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = previous == null ? null : previous.getName();
        var text = previous == null ? null : previous.getDescription();
        if (title == null) title = stack.getItem().getTranslationMessage();
        if (text == null) text = stack.getItem().getDescriptionTranslationMessage();
        var ranks = startsWith(text, "circuitry.soul.ranks") && text.getChildren().size() == 3 ? text.getChildren() : null;
        if (ranks != null) text = ranks.getLast();
        if (startsWith(text, "circuitry.equipment.mode") && text.getChildren().size() == 5) {
            if (key.equals(text.getFormattedMessage().children[2].messageId)) return stack;
            text = text.getChildren().getLast();
        }
        var details = Message.join(Message.translation("circuitry.equipment.mode").color(GOLD), Message.raw("  "),
            Message.translation(key).color(TEAL), Message.raw("\n\n"), text);
        if (ranks != null) details = Message.join(ranks.getFirst(), ranks.get(1), details);
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, details));
    }

    /** Only write fresh equipment or an old generated meter, leaving player labels alone. */
    public static void updateMeters(ItemContainer items) {
        for (short slot = 0; slot < items.getCapacity(); slot++) {
            var stack = items.getItemStack(slot);
            if (!ItemStack.isEmpty(stack) && FieldTools.PICK.equals(stack.getItemId())) {
                var updated = pickMeter(stack);
                if (updated != stack) replace(items, slot, stack, updated);
                continue;
            }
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

    /** One source per pulse. The chest supply services gear directly, then any carried cells. */
    public static long supply(ItemContainer armor, ItemContainer bar, ItemContainer storage) {
        short slot = SuitMode.slot(PACK);
        var chest = slot < armor.getCapacity() ? of(armor.getItemStack(slot)) : null;
        long moved = chest != null && (chest == PACK || chest.sharingPack()) ? feed(armor, chest, armor, bar, storage) : 0;
        if (moved == 0) {
            moved = feed(armor, GLOVES, armor, bar, storage);
        }
        return moved > 0 ? moved : feed(bar, BANK, armor, bar, storage);
    }

    private static long feed(ItemContainer source, Equipment kind, ItemContainer armor, ItemContainer bar, ItemContainer storage) {
        for (short slot = 0; slot < source.getCapacity(); slot++) {
            ItemStack cell = source.getItemStack(slot);
            if (of(cell) != kind || kind == BANK && alternate(cell) || energy(cell) == 0) {
                continue;
            }
            if (kind != BANK && (slot != SuitMode.slot(kind) || cell.getMaxDurability() > 0 && cell.isBroken())) continue;
            if (kind == GLOVES) return SuitMode.of(cell) == SuitMode.FEED
                ? distribute(source, slot, kind, bar, 512, Target.GEAR) : 0;
            if (kind.sharingPack() && (!sharing(cell) || SuitMode.of(cell) == SuitMode.OFF)) return 0;
            long limit = kind == BANK ? 1_024 : energy(cell);
            if (kind.sharingPack()) limit = Math.max(0, limit - kind.electricPulse());
            long moved = distribute(source, slot, kind, armor, limit, Target.WORN);
            moved += distribute(source, slot, kind, bar, limit - moved, Target.GEAR);
            moved += distribute(source, slot, kind, storage, limit - moved, Target.GEAR);
            // An active hotbar bank can recharge a flight pack. Never send that power back.
            if (kind == PACK || kind.sharingPack()) {
                moved += distribute(source, slot, kind, bar, limit - moved, Target.HOTBAR_CELL);
                moved += distribute(source, slot, kind, storage, limit - moved, Target.CELL);
            }
            return moved;
        }
        return 0;
    }

    private enum Target { WORN, GEAR, HOTBAR_CELL, CELL }

    /** Share a bank refill across worn pieces. A pack has a separate limit per recipient. */
    private static long distribute(ItemContainer supply, short source, Equipment provider,
                                   ItemContainer tools, long limit, Target target) {
        int recipients = 0;
        if (target == Target.WORN && provider == BANK) {
            for (short i = 0; i < tools.getCapacity(); i++) {
                var stack = tools.getItemStack(i);
                var kind = of(stack);
                if (kind != null && kind.suit() && SuitMode.slot(kind) == i && energy(stack) < kind.capacity) {
                    recipients++;
                }
            }
        }
        long moved = 0;
        for (short slot = 0; slot < tools.getCapacity() && moved < limit; slot++) {
            var tool = tools.getItemStack(slot);
            var kind = of(tool);
            if (kind == null || tools == supply && slot == source) continue;
            boolean eligible = switch (target) {
                case WORN -> kind.suit() && SuitMode.slot(kind) == slot;
                case GEAR -> kind.handheld() || kind.suit() && provider != GLOVES;
                case HOTBAR_CELL, CELL -> kind == BANK && (target == Target.CELL || provider == PACK || alternate(tool))
                    || kind == PACK || kind == BATTERY || kind == HIGH_CAPACITY;
            };
            if (!eligible) continue;
            var cell = supply.getItemStack(source);
            if (of(cell) != provider || provider == BANK && alternate(cell)
                    || provider.sharingPack() && (!sharing(cell) || SuitMode.of(cell) == SuitMode.OFF
                        || cell.getMaxDurability() > 0 && cell.isBroken())
                    || provider == GLOVES && SuitMode.of(cell) != SuitMode.FEED) {
                break;
            }
            long stored = energy(tool);
            if (stored >= kind.capacity) {
                continue;
            }
            long available = energy(cell);
            long share = Math.min(limit - moved, available);
            if (provider == PACK) share = Math.min(share, PACK.rate);
            if (provider.sharingPack()) share = Math.min(share, Math.min(256, available - provider.electricPulse()));
            if (recipients > 0) {
                share = Math.ceilDiv(share, recipients--);
            }
            long amount = Math.min(share, Math.min(kind.rate, kind.capacity - stored));
            if (amount <= 0) {
                continue;
            }
            var less = charged(cell, available - amount);
            var more = charged(tool, stored + amount);
            if (!replace(supply, source, cell, less) || !less.equals(supply.getItemStack(source))) {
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
