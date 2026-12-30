package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class ChannelChecks {
    static void run(String ore) {
        ChannelRecoveryChecks.run(ore);
        ChannelFaultChecks.run(ore);
        try {
            var dir = Files.createTempDirectory("stowage-channels");
            var file = dir.resolve("Channels.bson");
            try {
                Channels.open(file);
                var a = UUID.randomUUID();
                var b = UUID.randomUUID();
                var one = UUID.randomUUID();
                var two = UUID.randomUUID();
                var first = new AtomicReference<String>();
                var other = new AtomicReference<String>();
                String echo = StoreKind.ECHO;
                check(Channels.join(a, echo, one, null, s -> { first.set(s); return true; }).startsWith("Primary"),
                    "Create a private Echo channel");
                var id = Channels.Ticket.read(first.get()).id();
                check(Channels.join(b, echo, two, id, s -> true).contains("private")
                    && Channels.join(a, Cabinet.CHEST, two, id, s -> true).contains("same model")
                    && Channels.join(a, echo, two, id, s -> false).startsWith("Could not")
                    && Channels.get(id).seats().equals(List.of(one)), "Owner, type and failed write guards");
                Channels.close();
                Channels.open(file);
                check(Channels.get(id).seats().equals(List.of(one)), "Failed assignment rolled back on disk");
                var former = Channels.get(id).tray();
                var pending = former.clone();
                check(pending.put(new ItemStack(ore), false) == 1, "Prepare a channel edit before membership changes");
                check(Channels.join(a, echo, two, id, s -> { other.set(s); return true; }).startsWith("Joined"),
                    "Create second view");
                check(!Channels.replace(former, pending), "A membership change expires all previous transactions");
                var tray = Channels.resolve(echo, first.get()).tray();
                var stock = tray.clone();
                check(stock.put(new ItemStack(ore, 7), false) == 7 && Channels.replace(tray, stock)
                    && !Channels.replace(tray, stock), "Only one writer can claim a snapshot");
                var current = Channels.resolve(echo, other.get()).tray();
                var copy = current.clone();
                copy.take(3, s -> true, false);
                check(!Channels.commit(List.of(current), List.of(copy), () -> false)
                    && Channels.get(id).tray().count(0) == 7, "A failed inventory payment cannot debit a channel");
                check(Channels.leave(a, echo, first.get(), true, s -> true).contains("Empty"), "Protect a loaded balance");
                Channels.close();
                Channels.open(file);
                var after = Channels.resolve(echo, other.get()).tray();
                check(after.id().equals(id) && after.count(0) == 7 && !Channels.replace(current, copy),
                    "Reopen the exact channel and reject pre-reload references");
                var empty = after.clone();
                check(empty.take(7, s -> true, false).getQuantity() == 7 && Channels.replace(after, empty)
                    && Channels.leave(a, echo, first.get(), false, s -> true).contains("other views")
                    && Channels.leave(a, echo, other.get(), true, s -> true).contains("primary")
                    && Channels.leave(a, echo, first.get(), true, s -> true).contains("cleared")
                    && Channels.retired(other.get()) && Channels.get(id) == null, "Only primary can retire an empty group");
                var cabinet = NetworkChecks.create(Cabinet.CHEST);
                check(Channels.compatible(cabinet), "Bare store accepts a key");
                cabinet.plan("Exclude", 2, null);
                check(!Channels.compatible(cabinet), "Do not silently lose a sorting rule");
                cabinet.plan("Exclude", 2, null);
                check(Channels.compatible(cabinet), "A cleared slot plan does not block an empty link");
                cabinet.put(new ItemStack(ore), false);
                check(!Channels.compatible(cabinet), "Do not consume an occupied tray");
                var pack = new ItemStack(Pack.IRON);
                var actual = Pack.read(pack);
                var written = actual.write(pack);
                var bound = written.withMetadata(Channels.SEAT, new Channels.Ticket(id, actual.id()).encode());
                check(Channels.validBag(bound) && Pack.read(bound) == null && !Cargo.allowed(bound)
                    && Channels.emptyBag(bound).id().equals(actual.id()), "Preserve shell identity without a nested balance");
                for (var tier : StoreKind.TIERS) {
                    var name = "Stowage_" + tier + "_Pack";
                    check(Channels.schema(name).capacity() == Pack.read(new ItemStack(name)).items().getCapacity(),
                        "Capacity for shared " + tier + " pack");
                }
            } finally {
                Channels.close();
                Files.deleteIfExists(file.resolveSibling("Channels.bson.receipt"));
                Files.deleteIfExists(file);
                Files.deleteIfExists(dir);
            }
        } catch (IOException e) { throw new AssertionError("Test channel bank", e); }
    }
}
