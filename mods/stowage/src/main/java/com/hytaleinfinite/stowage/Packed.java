package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

/** Only the physical shell holds the inventory in transit. No link into the old wall survives. */
public final class Packed {
    public static final String TAPE = "Stowage_Packing_Tape", STRONG = "Stowage_Reinforced_Tape";
    static final String KEY = "StowageStore";
    static final KeyedCodec<Cabinet> DATA = new KeyedCodec<>(KEY, Cabinet.CODEC);
    private Packed() {}

    static boolean tape(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (TAPE.equals(stack.getItemId()) || STRONG.equals(stack.getItemId()));
    }

    @SuppressWarnings("deprecation")
    static boolean sealed(ItemStack shell) {
        return !ItemStack.isEmpty(shell) && shell.getMetadata() != null && shell.getMetadata().containsKey(KEY);
    }

    @SuppressWarnings("deprecation")
    public static Cabinet read(ItemStack shell) {
        if (ItemStack.isEmpty(shell) || shell.getQuantity() != 1 || !Cargo.resolved(shell)
                || Containers.hasAttachedInventory(shell)) return null;
        var type = StoreKind.of(shell.getItemId());
        if (type == null || type.family() == StoreKind.Family.CONTROLLER) return null;
        if (!sealed(shell)) {
            if (type.family() != StoreKind.Family.TRUNK) return null;
            var plain = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(type.id())));
            plain.id = UUID.randomUUID();
            return plain;
        }
        try {
            var raw = RecoveryShell.read(shell, KEY);
            if (raw == null) return null;
            var data = SaveNumbers.widen(raw, "Revision");
            if (!data.isInt32("Version") || !data.isString("Id") || !data.isDocument("Items")
                    || !data.getDocument("Items").isDocument("Items")) return null;
            var saved = Cabinet.CODEC.decode(data, new ExtraInfo());
            boolean recovered = shell.getMetadata().getDocument(KEY).containsKey(RecoveryShell.RECOVERY);
            if (saved == null || saved.spec() != type || !recovered && saved.partner() != null) return null;
            // Reject any lossy decode, including an out-of-bounds or unrecognised slot.
            var encoded = Cabinet.CODEC.encode(saved).asDocument();
            for (var field : data.entrySet()) {
                if (!field.getValue().equals(encoded.get(field.getKey()))) return null;
            }
            if (!saved.readableCargo()) return null;
            // An opaque receipt holds the exact, unmodified old component.
            // Detach links only after its entire contents can be understood.
            if (recovered) {
                saved.forgetLink();
                if (saved.partner() != null) saved.pair(null, null);
            }
            return saved;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static ItemStack write(Cabinet source, ItemStack shell) {
        if (RecoveryShell.external(shell) || !source.intact() && !sameTrunk(source, shell)) return null;
        return encode(source, shell);
    }

    // A carried trunk may have several formerly ordinary items. Let the owner take
    // them out one at a time, never introduce a new one or replace its payload.
    private static boolean sameTrunk(Cabinet next, ItemStack shell) {
        if (next.spec() == null || next.spec().family() != StoreKind.Family.TRUNK
                || !sealed(shell) || !next.readableCargo()) return false;
        var before = read(shell);
        if (before == null || before.spec() != next.spec() || !before.id().equals(next.id())) return false;
        for (short i = 0; i < next.slots(); i++) {
            var item = next.items().getItemStack(i);
            if (Cargo.recoverable(item) && !item.equals(before.items().getItemStack(i))) return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private static ItemStack encode(Cabinet source, ItemStack shell) {
        var saved = source.clone();
        saved.forgetLink();
        if (saved.partner() != null) saved.pair(null, null);
        try {
            var item = shell.withMetadata(DATA, saved);
            if (!RecoveryShell.fits(item)) return null;
            var decoded = read(item);
            if (decoded == null || !saved.id().equals(decoded.id())
                    || !Cargo.grid(saved.items(), 0, saved.slots()).equals(Cargo.grid(decoded.items(), 0, decoded.slots()))) return null;
            return item;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static List<ItemStack> drops(Cabinet store) {
        if (store.moving()) return List.of();
        var type = store.spec();
        if (store.frozen() || type == null) return recovery(store);
        if (store.controller() && !store.available()) return recovery(store);
        if (store.hub() && store.links().range() > 0) return List.of(new ItemStack(NetworkNode.RANGE, store.links().range()));
        if (store.controller()) return List.of();
        // An incomplete tray may be just the visible fraction of the payment.
        // Never ask it to enumerate its contents, even as a last resort.
        if (!store.readableCargo()) return recovery(store);
        var shell = new ItemStack(type.id(), 1);
        if (!store.keepsSettings() && type.family() != StoreKind.Family.TRUNK) {
            var contents = store.contents();
            if (contents.size() <= 27 && contents.stream().allMatch(RecoveryShell::fits)) {
                var loose = new ArrayList<ItemStack>(contents.size() + 1);
                loose.add(shell);
                loose.addAll(contents);
                return loose;
            }
        }
        var packed = encode(store, shell);
        return packed == null ? recovery(store) : List.of(packed);
    }

    private static List<ItemStack> recovery(Cabinet store) {
        var raw = Cabinet.CODEC.encode(store, new ExtraInfo());
        String kind = store.spec() == null ? Cabinet.CHEST : store.spec().id();
        return List.of(RecoveryShell.keep(KEY, kind, raw));
    }
}
