package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.UUID;
import java.util.function.Consumer;

/** Receipts live on specific fittings. Neither an entity payload nor an inventory travels in a receipt. */
record WildsMark(UUID pack, UUID owner, UUID world, UUID serial, String occupant, long value) {
    static final KeyedCodec<String> DATA = new KeyedCodec<>("StowageWilds", Codec.STRING);

    @SuppressWarnings("deprecation")
    static boolean marked(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getMetadata() != null && item.getMetadata().containsKey("StowageWilds");
    }

    String token() { return pack + "/" + owner + "/" + world + "/" + serial + "/" + occupant + "/" + value; }

    long mat() { return value; }

    static WildsMark parse(String data) {
        if (data == null || data.length() > 240) return null;
        String[] parts = data.split("/", -1);
        if (parts.length != 6) return null;
        try {
            var mark = new WildsMark(UUID.fromString(parts[0]), UUID.fromString(parts[1]), UUID.fromString(parts[2]),
                UUID.fromString(parts[3]), parts[4], Long.parseLong(parts[5]));
            return mark.token().equals(data) ? mark : null;
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    static boolean valid(ItemStack module, UUID id, boolean nested) {
        if (!marked(module)) return true;
        var mark = parse(module.getFromMetadataOrNull(DATA));
        var rule = FittingRule.read(module);
        if (nested || mark == null || !mark.pack.equals(id) || rule == null || rule.paused) return false;
        return switch (Fitting.type(module)) {
            case BEDROLL -> mark.occupant.isEmpty();
            case CARRIER -> mark.value != 0 && WildsCarrier.supported(mark.occupant, Fitting.CARRIER.advanced(module));
            default -> false;
        };
    }

    static WildsMark on(Pack bag, Fitting type) {
        if (bag == null) return null;
        short slot = type.index(bag.sockets());
        if (slot < 0) return null;
        return parse(bag.sockets().getItemStack(slot).getFromMetadataOrNull(DATA));
    }

    static ItemStack write(Pack bag, ItemStack shell, Fitting type, WildsMark next) {
        short index = type.index(bag.sockets());
        if (index < 0 || !bag.fitted(type.id)) return null;
        var tray = bag.sockets();
        var before = tray.getItemStack(index);
        var module = before.withMetadata(DATA, next == null ? null : next.token());
        tray.setItemStackForSlot(index, module, false);
        try { return bag.write(shell); }
        finally { tray.setItemStackForSlot(index, before, false); }
    }

    static void describe(Pack bag, Consumer<String> add) {
        if (bag.fitted(Fitting.BEDROLL.id)) {
            add.accept(on(bag, Fitting.BEDROLL) == null ? "Bedroll    /    Stowed" : "Bedroll    /    Deployed");
        }
        if (bag.fitted(Fitting.CARRIER.id)) {
            var mark = on(bag, Fitting.CARRIER);
            add.accept("Carrier    /    " + (mark == null ? "Empty" : mark.occupant.replace('_', ' ')));
        }
    }
}
