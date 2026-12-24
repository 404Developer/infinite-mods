package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionPort;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import com.hytaleinfinite.circuitry.transport.ItemSplitter;

import static com.hytaleinfinite.api.world.Direction.*;

/** In-flight rate changes run after the other fixtures finish in the disposable reactor world. */
record StepRateTests(SelfTest test, World world, int x, int y, int z) {
    void build() {
        test.place(x, y, z, FissionCharge.SMALL, UP);
        test.place(x + 1, y, z, "Circuitry_Item_Splitter", UP);
        for (int i = 0; i <= 8; i++) test.place(x + 1, y + i, z + 3, FluidTank.BLOCK, UP);
    }

    private FluidPort tank(int height) { return FluidLookup.find(world, x + 1, y + height, z + 3, UP); }

    void start(FissionReactor plant, Runnable done) {
        int start = world.getTps();
        var charge = FissionPlants.charge(world, x, y, z);
        var splitter = ItemSplitter.at(world, x + 1, y, z);
        if (!test.expect(plant != null && plant.grid() != null && plant.feed(5) != null && charge != null
                && splitter != null && tank(8) != null, "all four devices are ready for in-flight rate changes")) {
            done.run();
            return;
        }
        splitter.setOutput(NORTH, true);
        splitter.setOutput(EAST, true);
        splitter.cycle();
        test.expect(splitter.port(UP).insert(new ItemStack("Ingredient_Stick", 2), false) == 2
            && splitter.port(EAST).extract(1, s -> true, false) != null && splitter.reserved(NORTH) == 1
            && tank(8).insert("Water", 230, false) == 230, "start a blocked share and a gravity delivery together");

        var fuel = plant.feed(5);
        int before = reserve(fuel);
        charge.arm();
        boolean enabled = plant.enabled();
        plant.setEnabled(true);
        // Ten ticks sum to 0.3 seconds. Choosing rates independent of world tick number matters.
        int[] rates = {60, 30, 60, 20, 30, 30, 20, 30, 60, 60};
        world.setTps(rates[0]);
        test.later(1, () -> {
            var data = FissionCharge.CODEC.encode(charge, new ExtraInfo());
            var saved = FissionCharge.CODEC.decode(data, new ExtraInfo());
            var copy = FissionCharge.CODEC.encode(saved.clone(), new ExtraInfo()).asDocument();
            var phase = copy.get("Phase");
            test.expect(phase != null && Math.abs(phase.asDouble().getValue() - 1.0 / 3) < 1e-8 && saved.fuse() == 100,
                "a saved charge retains one third of the next countdown step");
        });
        for (int i = 1; i < rates.length; i++) {
            int rate = rates[i];
            test.later(i, () -> world.setTps(rate));
        }
        test.later(rates.length, () -> {
            world.setTps(20);
            plant.setEnabled(enabled);
            test.place(x, y, z, "air", UP);
            test.expect(charge.fuse() == 94,
                "a 5 s fuse loses exactly six steps across 60/20/30 TPS, got " + charge.fuse() + " remaining");
            int spent = before - reserve(fuel);
            test.expect(spent == 30, "six fission steps on a five-storey single rod across 60/20/30 TPS cost 30 fuel, got " + spent);
            int total = 0;
            for (int i = 0; i <= 8; i++) total += tank(i).amount();
            test.expect(tank(2).amount() == 230 && total == 230,
                "an entire gravity delivery moves six tanks and retains every drop across rate changes");
        });
        test.later(rates.length + 13, () -> test.expect(splitter.reserved(NORTH) == 1 && splitter.reserved(EAST) == 0,
            "at 19 steps a blocked splitter still holds its share for the original exit"));
        test.later(rates.length + 14, () -> {
            world.setTps(start);
            test.expect(splitter.reserved(NORTH) == 0 && splitter.reserved(EAST) == 1 && splitter.count() == 1,
                "the splitter releases the blocked share on step 20 exactly once");
            done.run();
        });
    }

    private static int reserve(FissionPort port) {
        var waiting = port.input().getItemStack((short) 0);
        return port.remaining() + (ItemStack.isEmpty(waiting) ? 0 : 4000 * waiting.getQuantity());
    }
}
