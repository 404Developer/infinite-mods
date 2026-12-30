package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** The old ledger used an ordinary drawer internally. Only an Echo account may expand. */
@SuppressWarnings("deprecation")
final class ChannelEchoChecks {
    private static final String ITEM = "Echo_Paid_Item";

    private static final class Definition extends Item {
        Definition(int max) { super(ITEM); maxStack = max; }
    }

    private static ItemStack sample() {
        return new ItemStack(ITEM, 1, new BsonDocument("Batch", new BsonString("C11")));
    }

    static void run(Map<String, Item> items) throws IOException {
        var previous = items.put(ITEM, new Definition(64));
        try {
            var old = NetworkChecks.create(Cabinet.DRAWER);
            var owner = UUID.randomUUID();
            var seats = List.of(UUID.randomUUID(), UUID.randomUUID());
            check(old.acceptAmount(sample(), 8192, false) == 32 * 64 && old.toggleLock(null) && old.intact(),
                "Build a full, locked standard 32-stack drawer with an exact variant");
            var plain = new Channels.Balance(owner, Cabinet.DRAWER, seats, old);
            var physical = Channels.Balance.read(old.id(), plain.encode());
            check(physical.tray().slots() == 32 && physical.tray().put(sample(), true) == 0
                && Channels.schema(StoreKind.ECHO_BALANCE.id()) == null && !StoreKind.registered().contains(StoreKind.ECHO_BALANCE.id()),
                "Ordinary shared drawers stay at 32 and the private tray cannot become a shell");
            var original = new Channels.Balance(owner, StoreKind.ECHO, seats, old);
            var saved = original.encode();
            var guard = saved.clone();
            var migrated = Channels.Balance.read(old.id(), saved);
            check(migrated.tray().slots() == 128 && migrated.owner().equals(owner) && migrated.seats().equals(seats)
                && migrated.tray().revision() == old.revision() && migrated.tray().locked()
                && sample().equals(migrated.tray().sample()) && migrated.tray().capacity(0) == 8192
                && migrated.tray().quantity(sample()) == 2048 && migrated.tray().quantity(new ItemStack(ITEM)) == 0
                && saved.equals(guard), "A read widens just the in-memory Echo balance without editing its receipt");
            check(migrated.tray().acceptAmount(sample(), 8193, true) == 6144 && migrated.tray().count(0) == 2048,
                "The preview charges no units and exposes exactly 96 more native stacks");

            var empty = old.clone();
            check(empty.withdrawAmount(sample(), 2048, false) == 2048, "Empty the retained sample");
            var locked = Channels.Balance.read(old.id(), original.change(empty).encode()).tray();
            check(locked.locked() && locked.count(0) == 0 && locked.capacity(0) == 8192
                && locked.put(new ItemStack(ITEM), true) == 0 && locked.put(sample(), true) == 1,
                "The empty lock retains its metadata across enlargement");
            for (int malformed : List.of(31, 33, 128)) {
                var altered = saved.clone();
                altered.getDocument("Tray").getDocument("Items").put("Capacity", new BsonInt32(malformed));
                reject(old.id(), altered, "Unexpected old capacity " + malformed);
            }
            var hidden = saved.clone();
            var slots = hidden.getDocument("Tray").getDocument("Items").getDocument("Items");
            slots.put("32", slots.get("0"));
            reject(old.id(), hidden, "A forged slot beyond the original boundary cannot be imported");

            // A native withdrawal reserve may have been created before this update.
            items.put(ITEM, new Definition(16));
            var smaller = Channels.Balance.read(old.id(), plain.encode()).tray();
            check(smaller.space() != null && smaller.units(31) == 64, "Changed native maximum retains the paid 32nd stack");
            var scaled = original.change(smaller).encode();
            var widened = Channels.Balance.read(old.id(), scaled).tray();
            check(widened.slots() == 128 && widened.quantity(sample()) == 2048 && widened.units(31) == 64
                && widened.acceptAmount(sample(), 1, true) == 0, "Widen the native reserve without spending excess");
            widened.debit((short)31, 1);
            widened.touch();
            var issued = Channels.Balance.read(old.id(), original.change(widened).encode()).tray();
            check(issued.units(31) == 63 && issued.quantity(sample()) == 2047 && issued.withdrawAmount(sample(), 2048, false) == 2047,
                "A single shared-screen debit and a bulk withdrawal redeem exactly the conserved reserve");
            var plainAgain = Channels.Balance.read(old.id(), original.change(issued).encode()).tray();
            check(plainAgain.space() == null && plainAgain.acceptAmount(sample(), 3000, false) == 128 * 16,
                "A completed checkout accepts tagged items again at the actual new native limit");
            items.put(ITEM, new Definition(64));
            exerciseFile(original, saved);
        } finally {
            if (previous == null) items.remove(ITEM);
            else items.put(ITEM, previous);
        }
    }

    private static void reject(UUID id, BsonDocument saved, String action) {
        try { Channels.Balance.read(id, saved); }
        catch (RuntimeException expected) { check(true, action); return; }
        throw new AssertionError(action);
    }

    private static void exerciseFile(Channels.Balance original, BsonDocument saved) throws IOException {
        var root = Files.createTempDirectory("stowage-echo-");
        var file = root.resolve("Channels.bson");
        var receipt = root.resolve("Channels.bson.receipt");
        UUID id = original.id();
        var data = new BsonDocument("Version", new BsonInt32(1))
            .append("Channels", new BsonDocument(id.toString(), saved));
        var bytes = new RawBsonDocument(data, new BsonDocumentCodec()).getByteBuffer().asNIO();
        var legacy = new byte[bytes.remaining()];
        bytes.get(legacy);
        Files.write(file, legacy);
        try {
            Channels.open(file);
            var old = Channels.get(id).tray();
            var emptyChange = old.clone();
            emptyChange.touch();
            check(!Channels.commit(List.of(old), List.of(emptyChange), () -> { throw new AssertionError("Unpaid migration"); }),
                "A schema change and revision bump cannot trigger a payment");
            var next = old.clone();
            check(next.acceptAmount(sample(), 6145, false) == 6144
                && !Channels.commit(List.of(old), List.of(next), () -> false)
                && Arrays.equals(legacy, Files.readAllBytes(file)) && !Files.exists(receipt),
                "Declined capacity expansion restores the precise old ledger");
            check(Channels.replace(old, next) && !Channels.replace(old, next), "Only the current channel may fund the extension");
            Channels.close();
            Channels.open(file);
            var live = Channels.get(id);
            var second = new Channels.Ticket(id, original.seats().getLast()).encode();
            check(live == Channels.resolve(StoreKind.ECHO, second) && live.tray().locked() && live.tray().count(0) == 8192
                && live.tray().items().getItemStack((short)127).equals(sample().withQuantity(64))
                && live.tray().put(sample(), false) == 0, "Both views reopen one complete 128th stack and refuse overflow");
            var drained = live.tray().clone();
            check(drained.withdrawAmount(sample(), 8193, false) == 8192 && Channels.replace(live.tray(), drained),
                "Redeem the original and new units once");
            Channels.close();
            Channels.open(file);
            var now = Channels.get(id).tray();
            check(now.locked() && now.slots() == 128 && now.count(0) == 0 && now.withdrawAmount(sample(), 1, false) == 0,
                "No repeat conversion or duplicate units after another restart");
        } finally {
            Channels.close();
            Files.deleteIfExists(receipt);
            Files.delete(file);
            Files.delete(root);
        }
    }
}
