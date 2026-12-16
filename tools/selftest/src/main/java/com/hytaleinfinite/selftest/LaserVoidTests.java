package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.List;
import org.joml.Vector3i;

/** A full laser tray may clear a discarded lid, but must leave the wanted ore intact. */
record LaserVoidTests(SelfTest test, World world, int x, int y, int z) {
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String ORE = "Circuitry_Resource_Node_Iron";
    private static final String IRON = "Ore_Iron";

    int schedule() {
        test.step(5, () -> {
            put(8, 8, 5, MiningMachines.LASER);
            for (int dx = 6; dx <= 10; dx++) {
                for (int dz = 6; dz <= 10; dz++) {
                    if (dx == 6 || dx == 10 || dz == 6 || dz == 10) put(dx, 8, dz, WorkArea.MARKER);
                }
            }
            put(8, 6, 8, ORE);
            put(8, 7, 8, COBBLE);
        });
        test.step(14, () -> put(8, 8, 4, "Circuitry_Machine_Frame"));
        int ready = 4 * world.getTps() + 50;
        test.step(ready, this::limits);
        return ready + 1;
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private MiningMachine laser() {
        return MiningMachines.at(world, x + 8, y + 8, z + 5);
    }

    private boolean at(int dy, String id) {
        var block = Blocks.type(world, x + 8, y + dy, z + 8);
        return block != null && id.equals(block.getId());
    }

    private void limits() {
        var machine = laser();
        if (!test.expect(machine != null && machine.voidList().isEmpty()
                && !new MiningMachine().toggleVoid(COBBLE), "laser disposal starts empty and is unavailable on drills")) return;
        var copy = machine.clone();
        for (var id : List.of(COBBLE, IRON, "Ore_Copper", "Ore_Gold", "Soil_Dirt", "Rock_Stone",
                "Ingredient_Bar_Iron", "Ingredient_Bar_Copper", "Ingredient_Bar_Gold")) {
            test.expect(copy.toggleVoid(id), "a laser accepts a distinct drop in slot " + copy.voidList().size());
        }
        var snapshot = copy.voidList();
        test.expect(!copy.toggleVoid("Ore_Silver") && !copy.toggleVoid("") && snapshot.size() == 9
                && copy.toggleVoid(IRON) && !copy.voids(IRON) && copy.toggleVoid("Ore_Silver")
                && snapshot.contains(IRON) && machine.voidList().isEmpty(),
            "full filters cannot evict other choices or change another controller or viewer");
        copy.clearVoid();
        test.expect(copy.voidList().isEmpty(), "clearing the void list restores collection of every drop");
    }

    void use(PretendPlayer visitor, Runnable then) {
        var machine = laser();
        var pos = new Vector3i(x + 8, y + 8, z + 5);
        visitor.stand(pos.x + .5, pos.y, z + 3.5);
        var page = MiningPage.laser(visitor.ref(), world, pos);
        if (!test.expect(machine != null && page != null, "the operator opens the disposal test laser")) {
            then.run();
            return;
        }
        var ref = visitor.ref().getReference();
        var storage = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        var old = storage.getItemStack((short) 0);
        var sample = new ItemStack(COBBLE, 3);
        storage.setItemStackForSlot((short) 0, sample);
        var tray = machine.output();
        for (short i = 0; i < 3; i++) tray.setItemStackForSlot(i, new ItemStack("Ingredient_Bar_Copper"));
        int wasteCost = MiningMachine.laserCost(COBBLE);
        int oreCost = MiningMachine.laserCost(ORE);
        machine.setEnergy(wasteCost + oreCost);
        visitor.open(page);
        test.later(4, () -> visitor.click("Void"));
        test.later(8, () -> visitor.click("Output1", 0, false));
        test.later(12, () -> {
            test.expect(machine.voids("Ingredient_Bar_Copper") && tray.getItemStack((short) 0) != null,
                "selecting a tray drop never destroys the stack already collected");
            visitor.click("Void1", 0, false);
        });
        test.later(16, () -> {
            test.expect(machine.voidList().isEmpty(), "one click removes the displayed drop from the list");
            visitor.click("Storage", 0, false);
        });
        test.later(20, () -> {
            var saved = MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.voidList().equals(List.of(COBBLE)) && saved.voids(COBBLE) && !saved.voids("Rock_Stone")
                    && !saved.voids(IRON) && sample.equals(storage.getItemStack((short) 0)),
                "the inventory sample stays put and only the exact saved drop is discarded");
            visitor.click("Back");
        });
        test.later(24, () -> visitor.click("Excavate"));
        int work = 24 + 2 * world.getTps();
        test.later(work, () -> {
            test.expect(machine.getAmount() == oreCost && at(7, BlockType.EMPTY_KEY) && at(6, ORE)
                    && machine.status() == MiningMachine.Status.FULL && tray.getItemStack((short) 0) != null,
                "voided cobble costs one block of energy and clears above iron with all trays full · " + machine.status());
            tray.clear();
        });
        test.later(work + 2 * world.getTps(), () -> {
            var result = tray.getItemStack((short) 0);
            test.expect(machine.getAmount() == 0 && at(6, BlockType.EMPTY_KEY) && !ItemStack.isEmpty(result)
                    && IRON.equals(result.getItemId()) && result.getQuantity() == 1,
                "making room resumes extraction of one kept iron drop without charging twice · " + machine.status());
            visitor.click("Void");
        });
        test.later(work + 2 * world.getTps() + 4, () -> visitor.click("ClearVoid"));
        test.later(work + 2 * world.getTps() + 8, () -> {
            test.expect(machine.voidList().isEmpty() && !tray.isEmpty(), "clear list keeps stored output");
            if (visitor.hasPage()) visitor.dismiss();
            storage.setItemStackForSlot((short) 0, old);
            then.run();
        });
    }
}
