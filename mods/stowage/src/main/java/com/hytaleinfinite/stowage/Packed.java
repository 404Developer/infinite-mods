package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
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
    private static final String KEY = "StowageStore";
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
            var data = SaveNumbers.widen(shell.getMetadata().getDocument(KEY), "Revision");
            if (!data.isInt32("Version") || !data.isString("Id") || !data.isDocument("Items")
                    || !data.getDocument("Items").isDocument("Items")) return null;
            var saved = shell.getFromMetadataOrNull(DATA);
            if (saved == null || saved.spec() != type || saved.partner() != null || !saved.readableCargo()) return null;
            // Reject any lossy decode, including an out-of-bounds or unrecognised slot.
            var encoded = Cabinet.CODEC.encode(saved).asDocument();
            for (var field : data.entrySet()) {
                if (!field.getValue().equals(encoded.get(field.getKey()))) return null;
            }
            return saved;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static ItemStack write(Cabinet source, ItemStack shell) {
        if (!source.intact() && !sameTrunk(source, shell)) return null;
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
            ItemMetadataValidation.requireValid(item.getMetadata());
            var decoded = read(item);
            if (decoded == null || !saved.id().equals(decoded.id())
                    || !Cargo.grid(saved.items(), 0, saved.slots()).equals(Cargo.grid(decoded.items(), 0, decoded.slots()))) return null;
            return item;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static List<ItemStack> drops(Cabinet store) {
        if (store.hub() && store.links().range() > 0) return List.of(new ItemStack(NetworkNode.RANGE, store.links().range()));
        if (store.controller() || store.spec() == null) return store.contents();
        var shell = new ItemStack(store.spec().id(), 1);
        var contents = store.contents();
        if (store.ticket() != null || store.spec().family() == StoreKind.Family.TRUNK || store.bulk() || store.fitted() || contents.size() > 27) {
            // Breaking an existing counted store must preserve its full balance. A single
            // visible stack can represent millions of units, including a retired variant.
            var item = store.readableCargo() ? encode(store, shell) : null;
            if (item != null) return List.of(item);
        }
        var loose = new ArrayList<ItemStack>(contents.size() + 1);
        loose.add(shell);
        for (int i = 0; i < store.fittings().count(); i++) loose.add(new ItemStack(store.fittings().id(i)));
        if (store.fittings().tool() != null) loose.add(new ItemStack(store.fittings().tool().type().id()));
        if (store.fitted()) loose.addAll(com.hytaleinfinite.api.item.Containers.stacks(store.gear()));
        loose.addAll(contents);
        return loose;
    }
}
