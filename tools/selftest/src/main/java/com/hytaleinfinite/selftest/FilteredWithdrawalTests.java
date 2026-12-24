package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.UUID;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A pull predicate is a call out to another integration. The machine can change during that call. */
record FilteredWithdrawalTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        test.step(4, () -> {
            test.place(x, y, z, ArcaneMachines.ARCHIVE, UP);
            test.place(x + 6, y, z, Transmission.STATION, UP);
            test.place(x + 12, y, z, "Circuitry_Block_Breaker", UP);
            test.place(x + 18, y, z, Augmentations.ARCANE, UP);
            test.place(x, y, z + 7, BulkStore.SMALL, UP);
            test.place(x + 3, y, z + 7, CarryCase.ITEM, UP);
            test.place(x + 6, y, z + 7, SoulMachine.CRUCIBLE, UP);
        });
        test.step(13, () -> {
            for (int a = x; a <= x + 18; a += 6) {
                for (var part : Assemblies.of(world).missing(a, y, z)) {
                    test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
                }
            }
        });
        int ready = 24 + 8 * world.getTps();
        test.step(ready, this::bulk);
        test.step(ready, this::gates);
        test.step(ready, this::archive);
        test.step(ready, this::research);
    }

    private static ItemStack stock() { return new ItemStack("Circuitry_Biomass", 2); }

    private void retained(ItemPort port, ItemStack expected, Runnable close, Runnable open, String name) {
        if (!test.expect(port != null && expected.equals(port.extract(64, s -> true, true)), name + " offers its stock")) return;
        for (boolean simulate : new boolean[]{true, false}) {
            var result = port.extract(64, s -> {
                close.run();
                return true;
            }, simulate);
            boolean refused = !port.canExtract() && ItemStack.isEmpty(result);
            open.run();
            test.expect(refused && expected.equals(port.extract(64, s -> true, true)),
                name + " honors mid-filter closure on " + (simulate ? "preview" : "withdrawal"));
        }
        test.expect(expected.equals(port.extract(64, s -> true, false)) && port.extract(64, s -> true, true) == null,
            name + " reopens and releases its original stack exactly once");
    }

    private void cycle(int a) {
        StorageUse.adjust(world, a, y, z + 7);
        StorageUse.adjust(world, a, y, z + 7);
    }

    private void bulk() {
        var store = BulkStore.at(world, x, y, z + 7);
        var port = ItemLookup.find(world, x, y, z + 7, NORTH);
        if (!test.expect(store != null && port != null && port.insert(stock(), false) == 2, "seed a live bulk ledger")) return;
        retained(port, stock(), () -> cycle(x), () -> cycle(x), "bulk output");
        if (!test.expect(store.count() == 0 && port.insert(stock(), false) == 2, "restock the bulk ledger")) return;
        var inner = new ItemStack[1];
        var outer = port.extract(2, stack -> {
            inner[0] = port.extract(2, s -> true, false);
            return true;
        }, false);
        test.expect(stock().equals(inner[0]) && ItemStack.isEmpty(outer) && store.count() == 0,
            "a nested withdrawal cannot return the last bulk stack twice or overdraw the ledger");
        if (store.count() != 0) return;
        var replacement = new ItemStack("Circuitry_Logic_Board", 2);
        port.insert(stock(), false);
        var stale = port.extract(2, stack -> {
            port.extract(2, s -> true, false);
            port.insert(replacement, false);
            return true;
        }, false);
        test.expect(ItemStack.isEmpty(stale) && store.count() == 2 && replacement.equals(port.extract(2, s -> true, false)),
            "a different bulk sample at the same count survives the stale request");
    }

    private void gates() {
        var bag = ItemLookup.find(world, x + 3, y, z + 7, NORTH);
        if (test.expect(bag != null && bag.insert(stock(), false) == 2, "seed a live Carry Case")) {
            retained(bag, stock(), () -> cycle(x + 3), () -> cycle(x + 3), "Carry Case output");
        }
        var drone = Transmission.at(world, x + 6, y, z);
        var dig = FieldMachines.at(world, x + 12, y, z);
        if (!test.expect(drone != null && dig != null, "load both automated output controllers")) return;
        drone.allFaces(true);
        drone.output().setItemStackForSlot((short) 0, stock());
        retained(ItemLookup.find(world, x + 6, y, z, UP), stock(),
            () -> drone.allFaces(false), () -> drone.allFaces(true), "drone top output");
        if (!dig.allFaces()) dig.toggleFaces();
        dig.output().setItemStackForSlot((short) 0, stock());
        retained(ItemLookup.find(world, x + 12, y, z, NORTH), stock(), dig::toggleFaces, dig::toggleFaces,
            "Breaker side output");
        var soul = SoulMachines.at(world, x + 6, y, z + 7);
        UUID user = UUID.randomUUID();
        if (!test.expect(soul != null && soul.claim(user), "claim the test crucible")) return;
        if (!soul.pipes()) soul.command(user, "Pipes");
        soul.output().setItemStackForSlot((short) 0, stock(), false);
        Runnable toggle = () -> soul.command(user, "Pipes");
        retained(ItemLookup.find(world, x + 6, y, z + 7, DOWN), stock(), toggle, toggle, "crucible output");
        var side = ItemLookup.find(world, x + 6, y, z + 7, NORTH);
        var reagent = new ItemStack(ArcaneMachine.CRYSTAL, 2);
        if (test.expect(side != null && side.insert(reagent, false) == 2
                && side.outputsOnly().extract(2, s -> true, true) == null, "ordinary pulls leave the crucible reagent")) {
            retained(side, reagent, () -> soul.command(user, "Start"), () -> soul.command(user, "Stop"),
                "targeted crucible input");
        }
    }

    private void archive() {
        var vault = ArcaneMachines.at(world, x, y, z);
        UUID user = UUID.randomUUID();
        var in = ItemLookup.find(world, x, y, z, UP);
        var out = ItemLookup.find(world, x, y, z, DOWN);
        if (!test.expect(vault != null && vault.claim(user) && in != null && out != null, "load a live Archive pair")) return;
        if (!vault.pipes()) vault.togglePipes(user);
        vault.setEnergy(32);
        if (!test.expect(in.insert(stock(), false) == 2 && vault.getAmount() == 16, "pay for two Archive imports")) return;
        for (boolean simulate : new boolean[]{true, false}) {
            var taken = out.extract(2, stack -> {
                vault.extract(16L, false);
                return true;
            }, simulate);
            test.expect(taken == null && vault.getAmount() == 0 && stock().equals(vault.input().getItemStack((short) 0)),
                "a competing draw leaves no Archive export credit on " + (simulate ? "preview" : "withdrawal"));
            vault.setEnergy(16);
        }
        Runnable toggle = () -> vault.togglePipes(user);
        retained(out, stock(), toggle, toggle, "Archive output");
        test.expect(vault.getAmount() == 0, "the valid two-item export pays sixteen E exactly once");
        vault.setEnergy(32);
        if (in.insert(stock(), false) != 2) {
            test.expect(false, "restock the Archive for a smaller quote");
            return;
        }
        var stale = out.extract(2, item -> vault.extract(8L, false) == 8, false);
        var one = stock().withQuantity(1);
        test.expect(stale == null && vault.getAmount() == 8 && one.equals(out.extract(2, s -> true, true))
                && one.equals(out.extract(2, s -> true, false)) && vault.getAmount() == 0
                && one.equals(vault.input().getItemStack((short) 0)),
            "a stale two-item quote is declined before a fresh one-item withdrawal at the remaining balance");
    }

    private void research() {
        var lab = Augmentations.at(world, x + 18, y, z);
        var route = ItemLookup.find(world, x + 18, y, z, NORTH);
        var sample = new ItemStack("Circuitry_Ingot_Electrum", 2);
        if (!test.expect(lab != null && lab.arcane() && route != null && route.insert(sample, false) == 2
                && sample.equals(route.extract(2, s -> true, false)) && route.insert(sample, false) == 2,
                "idle arcane stock is available to a targeted filter")) return;
        var parts = Augment.PROSPECTOR.ingredients();
        for (short i = 0; i < parts.length; i++) lab.input().setItemStackForSlot(i, parts[i]);
        var taken = route.extract(2, item -> lab.startResearch(Augment.PROSPECTOR, new AugmentProfile()), false);
        test.expect(lab.busy() && taken == null && sample.equals(lab.stock().getItemStack((short) 0)),
            "a new research job closes an older material offer before extraction");
    }
}
