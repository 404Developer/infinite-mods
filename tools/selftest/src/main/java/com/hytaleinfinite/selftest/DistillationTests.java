package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Six hot towers and a separate row of measured washes with real inlet and output ports. */
record DistillationTests(SelfTest test, World world, int x, int y, int z) {
    private static final String RESIN = "Circuitry_Plant_Resin";
    private record Wash(String material, int count, String liquid, int dose, String output, int made, double seconds) {}
    private static final List<Wash> WASHES = List.of(
        new Wash("Soil_Dirt", 1, "Water", 250, "Soil_Clay", 1, 2.5),
        new Wash("Circuitry_Carbon_Fibre", 1, "SiliconWash", 1000, "Circuitry_Silicon_Wafer", 4, 5),
        new Wash("Soil_Sand", 1, "Biofuel", 100, RESIN, 1, 5),
        new Wash("Plant_Crop_Wheat_Item", 4, "Water", 250, RESIN, 1, 2.5),
        new Wash("Circuitry_Biomass_Block", 1, "Water", 250, RESIN, 1, 2.5),
        new Wash("Circuitry_Bio_Briquette", 1, "Water", 250, RESIN, 1, 2.5),
        new Wash(RESIN, 1, "Water", 500, "Circuitry_Plastic", 2, 2));

    int schedule(int ready) {
        test.step(0, () -> {
            for (int dx = 0; dx <= 17; dx++) for (int dz = 14; dz <= 26; dz++) for (int dy = 3; dy >= 0; dy--) {
                if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz)))
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
            }
        });
        for (int row : new int[]{16, 21}) for (int decks = 0; decks <= 2; decks++) {
            tower(ready, x + 2 + decks * 5, z + row, decks, row == 21);
        }
        for (int i = 0; i < WASHES.size(); i++) wash(ready, x + 2 * i, z + 25, WASHES.get(i), i % 2 == 1);
        smallDose(ready, x + 14, z + 25);
        return ready + 7 * world.getTps() + 1;
    }

    private void assemble(int a, int b, int c) {
        for (var cell : Assemblies.of(world).missing(a, b, c)) {
            test.place(BlockPos.x(cell.pos()), BlockPos.y(cell.pos()), BlockPos.z(cell.pos()), cell.part(), UP);
        }
    }

    private void tower(int ready, int a, int c, int decks, boolean matrix) {
        String id = matrix ? "strange" : "fire";
        test.step(3, () -> {
            test.place(a, y, c, FluidProcessors.REFINERY, UP);
            for (int i = 0; i < decks; i++) test.place(a, y + 2 + i, c, FluidProcessors.CHAMBER, UP);
        });
        test.step(12, () -> {
            assemble(a, y, c);
            for (int i = 0; i < decks; i++) assemble(a, y + 2 + i, c);
        });
        test.step(ready, () -> {
            var p = FluidProcessors.at(world, a, y, c);
            test.expect(p.chambers() == decks && (!matrix || p.port(UP).insert(new ItemStack("Circuitry_Prism_Matrix"), false) == 1)
                    && p.inlet().insert("Lava", 1000, false) == 1000
                    && p.recipe().id().equals(matrix || decks > 0 ? id : "steam"),
                "automatic lava selection for " + id + " with " + decks + " chambers");
            test.expect((matrix || p.select("steam") && p.recipe().outputItem().equals("Rock_Magma_Cooled"))
                    && p.select(id) && p.recipe().requiredChambers() == 0 && (decks != 1 || p.select("auto")),
                "select " + id + " without a chamber minimum and retain the steam recipe");
            p.setEnergy(50_000);
        });
        test.step(ready + 25, () -> {
            var p = FluidProcessors.at(world, a, y, c);
            var saved = FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.recipe().id().equals(id) && saved.progressShare() > 0 && !p.select(matrix ? "fire" : "steam"),
                "paid " + id + " stays locked through a save at " + decks + " chambers");
        });
        test.step(ready + 7 * world.getTps(), () -> {
            var p = FluidProcessors.at(world, a, y, c);
            int base = (matrix ? 1000 : 4000) * (decks == 0 ? 2 : 1);
            int mid = (matrix ? 250 : 100) * (decks == 1 ? 2 : 1);
            test.expect(p.input().isEmpty() && p.output().isEmpty() && p.inlet().amount() == 0
                    && p.outlet(0).extract(matrix ? "SulfuricAcid" : "Steam", 16000, false) == base
                    && (decks < 1 || p.outlet(1).extract(matrix ? "SheolFire" : "SulfuricAcid", 4000, false) == mid)
                    && (decks < 2 || p.outlet(2).extract(matrix ? "StrangeMatter" : "SheolFire", 4000, false) == (matrix ? 100 : 200))
                    && p.outlet(1).amount() == 0 && p.outlet(2).amount() == 0,
                "collect exactly the visible " + id + " fractions with " + decks + " chambers");
        });
    }

    /** A single piece of biomass can be separated with a quarter bucket and no solid return. */
    private void smallDose(int ready, int a, int c) {
        test.step(3, () -> {
            test.place(a, y, c, PoweredMachine.CENTRIFUGE, UP);
            test.place(a, y, c + 1, "Circuitry_Fluid_Attachment", UP);
        });
        test.step(12, () -> assemble(a, y, c));
        test.step(ready, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            p.setEnergy(10_000);
            for (short slot = 0; slot < p.outputSlots(); slot++) {
                p.output().setItemStackForSlot(slot, new ItemStack("Rock_Stone", 100));
            }
            test.expect(feed.insert("Water", 249, false) == 249
                    && p.port(UP).insert(new ItemStack("Circuitry_Biomass"), false) == 1,
                "reserve a single Biomass alongside two blocked solid slots");
        });
        test.step(ready + 6, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            test.expect(p.status() == PoweredMachine.Status.NO_WATER && p.getAmount() == 10_000 && feed.amount() == 249,
                "a single Biomass waits on the last mB without paying");
            feed.insert("Water", 1, false);
        });
        test.step(ready + 9, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            test.expect(p.progressShare() > 0 && p.port(UP).insert(new ItemStack("Circuitry_Biomass", 3), false) == 3,
                "three more Biomass cannot replace a paid single dose with the bulk wash");
        });
        test.step(ready + world.getTps(), () -> {
            var p = PoweredMachines.at(world, a, y, c);
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            test.expect(p.getAmount() == 9360 && feed.amount() == 0
                    && new ItemStack("Circuitry_Biomass", 3).equals(p.input().getItemStack((short) 0))
                    && p.fluidPort(UP).extract("Biofuel", 1000, false) == 100 && p.fluidPort(UP).amount() == 0
                    && new ItemStack("Rock_Stone", 100).equals(p.output().getItemStack((short) 0))
                    && new ItemStack("Rock_Stone", 100).equals(p.output().getItemStack((short) 1)),
                "one Biomass buys only 100 mB Biofuel in half a second, with no extra solids or empty canister");
        });
    }

    private void wash(int ready, int a, int c, Wash wash, boolean wetOnly) {
        test.step(3, () -> {
            test.place(a, y, c, PoweredMachine.CENTRIFUGE, UP);
            test.place(a, y, c + 1, "Circuitry_Fluid_Attachment", UP);
        });
        test.step(12, () -> assemble(a, y, c));
        test.step(ready, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            if (wetOnly) p.toggleWashOnly();
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            var item = ItemLookup.find(world, a, y + 1, c, UP);
            test.expect(item.insert(new ItemStack(wash.material, wash.count), false) == wash.count
                    && feed.insert(wash.liquid, wash.dose - 1, false) == wash.dose - 1,
                "load " + wash.material + " and a short dose of " + wash.liquid);
            p.setEnergy(10_000);
        });
        test.step(ready + 6, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            test.expect(p.status() == PoweredMachine.Status.NO_WATER && p.getAmount() == 10_000 && !p.input().isEmpty()
                    && p.worksOn() == wash.count && feed.insert(wash.liquid, 1, false) == 1,
                "hold " + wash.material + " until the last mB arrives");
        });
        if (wash.material.equals(RESIN)) test.step(ready + 20, () -> {
            var p = PoweredMachines.at(world, a, y, c);
            test.expect(p.progressShare() > 0 && ItemLookup.find(world, a, y + 1, c, UP).insert(new ItemStack(RESIN), false) == 1,
                "adding another resin mid-cycle cannot replace a paid half-bucket recipe");
        });
        test.step(ready + 6 * world.getTps(), () -> {
            var p = PoweredMachines.at(world, a, y, c);
            var feed = FluidLookup.find(world, a, y, c + 1, UP);
            var left = p.input().getItemStack((short) 0);
            test.expect(feed.amount() == 0 && p.getAmount() == 10_000 - Math.round(1280 * wash.seconds)
                    && (wash.material.equals(RESIN) ? new ItemStack(RESIN).equals(left) : p.input().isEmpty())
                    && new ItemStack(wash.output, wash.made).equals(p.output().getItemStack((short) 0)),
                "one measured wash of " + wash.material + " pays the exact liquid and energy for " + wash.output);
        });
    }
}
