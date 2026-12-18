package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Same coordinates, two independent inventories, only the same private key may see both. */
record WorldStockTests(SelfTest test, World world, int x, int y, int z) {
    private static final UUID OWNER = new UUID(15, 92), STRANGER = new UUID(12, 17);
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final ItemStack LOT = new ItemStack(IRON).withMetadata("Lot", Codec.INTEGER, 41);

    private Freight link(World where) { return Freight.at(where, x, y + 1, z); }
    private ItemVault vault(World where) { return ItemVault.at(where, x, y, z + 1); }

    private boolean build(World where) {
        return Blocks.place(where, x, y, z + 1, ItemVault.BLOCK, RotationTuple.NONE)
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
        test.expect(vault(world).insert(LOT.withQuantity(3), false) == 3 && count(LOT) == 3, "three marked bars locally");
        on(peer, () -> vault(peer).insert(LOT.withQuantity(9), false) == 9
                && vault(peer).insert(new ItemStack(IRON, 4), false) == 4 && link(peer).togglePrivate(OWNER),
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
            && reader.ledger(world, x, y + 1, z).equals(java.util.List.of(new Freight.Stock(IRON, 16))),
            "merge both loaded listings and keep separate item variants");
        test.expect(reader.offers(world, x, y + 1, z, STRANGER).isEmpty(), "a stranger sees neither inventory");
        reader.cycleNetwork(1);
        test.expect(count(LOT) == 3, "a different channel excludes remote stock");
        reader.cycleNetwork(-1);
        test.expect(reader.pair(OWNER) && count(LOT) == 3 && reader.pair(OWNER) && count(LOT) == 12,
            "isolated network keys cannot join a numbered network");
        on(peer, () -> link(peer).togglePrivate(OWNER), "unlock the remote link", () ->
            test.when(() -> count(LOT) == 3, 120, () -> {
                test.expect(count(LOT) == 3 && count(new ItemStack(IRON)) == 0, "an unlocked supply disappears on refresh");
                finish.run();
            }));
    }
}
