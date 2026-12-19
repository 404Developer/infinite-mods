package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightAccess;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Same coordinates, two independent inventories, only the same private key may see both. */
record WorldStockTests(SelfTest test, World world, int x, int y, int z) {
    private static final UUID OWNER = new UUID(15, 92), STRANGER = new UUID(12, 17);
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final ItemStack LOT = new ItemStack(IRON).withMetadata("Lot", Codec.INTEGER, 41);

    private Freight link(World where) { return Freight.at(where, x, y + 1, z); }
    private ItemVault vault(World where) { return ItemVault.at(where, x, y, z + 1); }

    private boolean build(World where) {
        return Blocks.place(where, x - 2, y, z, "Kinetic_Stock_Requester", RotationTuple.NONE)
            && Blocks.place(where, x, y, z + 1, ItemVault.BLOCK, RotationTuple.NONE)
            && Blocks.place(where, x, y, z, "Kinetic_Packager", RotationTuple.NONE)
            && Blocks.place(where, x, y + 1, z, "Kinetic_Stock_Link", RotationTuple.NONE);
    }

    void run(Runnable finish) {
        test.when(() -> Universe.get().getWorld("farshore") != null, 240, () -> {
            var peer = Universe.get().getWorld("farshore");
            if (!test.expect(peer != null && peer != world && !peer.isInThread() && build(world),
                    "prepare a linked press in the first world")) {
                finish.run();
                return;
            }
            var setup = PeerWorld.prepare(peer, x, y, z, () -> build(peer));
            test.when(setup::isDone, 420, () -> {
                if (!test.expect(setup.getNow(false), "build a matching press at the same position in another world")) {
                    finish.run();
                    return;
                }
                test.later(10, () -> setup(peer, finish));
            });
        });
    }

    private void on(World other, BooleanSupplier action, String label, Runnable next) {
        var answer = CompletableFuture.supplyAsync(action::getAsBoolean, other);
        test.when(answer::isDone, 90, () -> {
            test.expect(answer.getNow(false), label);
            next.run();
        });
    }

    private int count(ItemStack sample) {
        return link(world).offers(world, x, y + 1, z, OWNER).stream()
            .filter(row -> sample.equals(row.sample())).mapToInt(Freight.Offer::count).sum();
    }

    private void setup(World peer, Runnable finish) {
        test.expect(link(world).pair(OWNER) && vault(world).insert(LOT.withQuantity(3), false) == 3 && count(LOT) == 3,
            "share three marked bars locally on a numbered network");
        on(peer, () -> vault(peer).insert(LOT.withQuantity(9), false) == 9
                && vault(peer).insert(new ItemStack(IRON, 4), false) == 4 && link(peer).pair(OWNER) && link(peer).togglePrivate(OWNER),
            "lock a second supply with nine matching bars and four unmarked bars", () -> test.later(22, () -> {
                test.expect(count(LOT) == 3 && count(new ItemStack(IRON)) == 0, "a public link cannot read another world's private supply");
                var reader = link(world);
                test.expect(reader.togglePrivate(OWNER), "lock the local reader");
                test.when(() -> count(LOT) == 12, 120, () -> inspect(peer, finish));
            }));
    }

    private void inspect(World peer, Runnable finish) {
        var reader = link(world);
        test.expect(count(LOT) == 12 && count(new ItemStack(IRON)) == 4
            && reader.ledger(world, x, y + 1, z).equals(List.of(new Freight.Stock(IRON, 16))),
            "merge both loaded listings and keep separate item variants");
        test.expect(reader.offers(world, x, y + 1, z, STRANGER).isEmpty(), "a stranger sees neither inventory");
        reader.cycleNetwork(1);
        test.expect(count(LOT) == 3, "a different channel excludes remote stock");
        reader.cycleNetwork(-1);
        test.expect(reader.pair(OWNER) && count(LOT) == 3 && reader.pair(OWNER) && count(LOT) == 12,
            "isolated network keys cannot join a numbered network");
        order(peer, finish);
    }

    private static boolean holds(Freight press, String destination, ItemStack line) {
        return press.contents().stream().anyMatch(box -> Parcel.box(box) && destination.equals(Parcel.destination(box))
            && Parcel.contents(box).equals(List.of(line)));
    }

    private void order(World peer, Runnable finish) {
        var reader = link(world);
        var port = FreightAccess.connect(world, x, y + 1, z, OWNER);
        if (!test.expect(port != null && FreightAccess.connect(world, x, y + 1, z, STRANGER) == null,
                "only the owner can address a private supply network")) {
            finish.run();
            return;
        }
        var lines = List.of(LOT.withQuantity(7));
        var invalid = reader.dispatchAsync(world, x, y + 1, z, STRANGER, "Private", lines, false);
        var shortOrder = port.orderAsync("Too many", List.of(LOT.withQuantity(13)), false);
        test.expect(invalid.isDone() && invalid.join().count() == 0 && shortOrder.isDone() && shortOrder.join().count() == 0,
            "refuse a foreign order and an unfillable order without touching either inventory");
        var packed = port.orderAsync("Shipyard", lines, false);
        var again = port.orderAsync("Duplicate", lines, false);
        test.expect(!packed.isDone() && again.isDone() && again.join().count() == 0 && !reader.togglePrivate(OWNER),
            "an outstanding remote order cannot be submitted or reconfigured twice");
        test.when(packed::isDone, 120, () -> {
            test.expect(packed.isDone() && packed.join().count() == 7 && packed.join().problem().isEmpty()
                && Freight.at(world, x, y, z).contents().isEmpty() && vault(world).extract(9, s -> true, true).getQuantity() == 3,
                "the remote press confirms a whole order without withdrawing the three local bars");
            on(peer, () -> {
                var press = Freight.at(peer, x, y, z);
                return press.contents().size() == 1 && holds(press, "Shipyard", lines.getFirst())
                    && LOT.withQuantity(2).equals(vault(peer).extract(10, s -> LOT.equals(s.withQuantity(1)), true));
            }, "the peer owns one real parcel with the right marks, address and remaining stock", () ->
                test.when(() -> count(LOT) == 5, 120, () -> requester(peer, finish)));
        });
    }

    private void requester(World peer, Runnable finish) {
        test.expect(count(LOT) == 5, "the next listing reflects the packager withdrawal");
        var request = Freight.at(world, x - 2, y, z);
        var line = new ItemStack(IRON, 2);
        request.address("Machine shop");
        test.expect(request.pair(OWNER) && request.togglePrivate(OWNER) && request.order(line) && FreightSystem.trigger(world, x - 2, y, z)
            && !FreightSystem.trigger(world, x - 2, y, z), "trigger a private stock requester exactly once");
        // Hold the peer's task queue for one short pulse. Never wait on the originating world.
        // The timeout also releases the peer if the test aborts before the falling edge.
        var release = new CompletableFuture<Void>();
        peer.execute(() -> release.completeOnTimeout(null, 3, TimeUnit.SECONDS).join());
        test.when(() -> request.status().equals("Checking supply"), 15, () -> {
            test.expect(request.status().equals("Checking supply")
                    && Blocks.place(world, x - 3, y, z, "Signals_Constant", RotationTuple.NONE),
                "start a second order while the supplying world is still processing the first");
            test.later(5, () -> {
                test.expect(request.powered() && request.status().equals("Checking supply"),
                    "the rising edge reaches the waiting requester without replacing the active reservation");
                Blocks.place(world, x - 3, y, z, "air", RotationTuple.NONE);
                test.later(4, () -> {
                    test.expect(!request.powered() && release.complete(null), "release the peer after the falling edge");
                    test.when(request::lastSuccess, 120, () -> {
                        test.expect(request.lastSuccess(), "the requester reports success after a remote withdrawal");
                        test.later(60, () -> on(peer, () -> {
                            var press = Freight.at(peer, x, y, z);
                            return press.contents().size() == 3 && holds(press, "Machine shop", line)
                                && press.contents().stream().filter(box -> Parcel.contents(box).equals(List.of(line))).count() == 2
                                && vault(peer).extract(1, s -> s.withQuantity(1).equals(new ItemStack(IRON)), true) == null;
                        }, "the remote press keeps the first order and exactly two separately triggered parcels",
                            () -> unlock(peer, finish)));
                    });
                });
            });
        });
    }

    private void unlock(World peer, Runnable finish) {
        on(peer, () -> link(peer).togglePrivate(OWNER), "unlock the remote link", () ->
            test.when(() -> count(LOT) == 3, 120, () -> {
                test.expect(count(LOT) == 3 && count(new ItemStack(IRON)) == 0, "an unlocked supply disappears on refresh");
                new WorldDispatchTests(test, world, peer, x + 6, y + 2, z + 6).run(finish);
            }));
    }
}
