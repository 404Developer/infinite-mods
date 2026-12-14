package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.fluid.FluidPump;

/** The two intakes overlap. A bucket has exactly one owner, even in a shared pool. */
record LavaPumpTests(SelfTest test, World world, int x, int y, int z) {
    private static final String LAVA = "Lava_Source";

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::place);
        test.step(start + 5, this::charge);
        test.step(start + 18, this::twoPumps);
        test.step(start + 34, this::separate);
        test.step(start + 49, this::finish);
        test.step(start + 65, this::changeFluid);
        test.step(start + 81, this::water);
        test.step(start + 96, this::flow);
        test.step(start + 108, this::cut);
        test.step(start + 146, this::clear);
        return start + 147;
    }

    private void clear() {
        for (int i = -1; i <= 5; i++) {
            Blocks.place(world, x + i, y, z, "air", Direction.UP);
            Fluids.set(world, x + i, y - 1, z, null, 0);
        }
    }

    private void set(int dx, String fluid) {
        test.expect(Fluids.set(world, x + dx, y - 1, z, fluid, fluid == null ? 0 : 1), "set pump source " + dx + " to " + fluid);
    }

    private boolean source(int dx) {
        var fluid = Fluids.fluid(world, x + dx, y - 1, z);
        return fluid != null && LAVA.equals(fluid.getId());
    }

    private void place() {
        test.place(x, y, z, "Circuitry_Fluid_Pump", Direction.UP);
        test.place(x + 2, y, z, "Circuitry_Fluid_Pump", Direction.UP);
        for (int i : new int[]{0, 1, 2, 4}) {
            set(i, LAVA);
        }
    }

    private FluidPort port(int dx) {
        return FluidLookup.find(world, x + dx, y, z, Direction.UP);
    }

    private long energy(int dx) {
        return EnergyLookup.find(world, x + dx, y, z, Direction.UP).getAmount();
    }

    private void charge() {
        for (int dx : new int[]{0, 2}) {
            var power = EnergyLookup.find(world, x + dx, y, z, Direction.UP);
            for (int i = 0; i < 4; i++) {
                test.expect(power.insert(512, false) == 512, "charge intake at " + dx);
            }
        }
    }

    private void twoPumps() {
        test.expect(source(0) && !source(2) && source(4), "drain the far end of the connected pool first");
        test.expect(port(2).amount() == 0 && energy(2) == 2048, "the second pump cannot take an already claimed source");
        test.expect("Lava".equals(port(0).fluid()) && port(0).amount() + energy(0) / 512 * 1000 == 4000,
            "only drained buckets cost energy");
    }

    private void separate() {
        test.expect(port(0).amount() == 3000 && energy(0) == 512 && !source(0) && !source(1) && source(4),
            "a dry intake stops without reaching across the gap");
        var pump = FluidPump.at(world, x, y, z);
        var saved = FluidPump.CODEC.decode(FluidPump.CODEC.encode(pump, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.getAmount() == 512 && saved.fluidPort(null).amount() == 3000
            && "Lava".equals(saved.fluidPort(null).fluid()), "saved lava keeps its type, quantity and charge");
        set(0, "Water_Source");
    }

    private void finish() {
        test.expect(energy(0) == 512 && port(0).extract("Lava", 4000, false) == 3000,
            "a new water source cannot dilute lava or waste energy");
    }

    private void changeFluid() {
        test.expect("Water".equals(port(0).fluid()) && port(0).amount() == 1000, "a drained pump can change to water");
        set(0, LAVA);
        test.expect(EnergyLookup.find(world, x, y, z, Direction.UP).insert(512, false) == 512, "recharge the filled pump");
    }

    private void water() {
        test.expect(source(0) && energy(0) == 512 && port(0).extract("Water", 1000, false) == 1000,
            "a water buffer protects the lava source below it");
        set(0, "Lava");
    }

    private void flow() {
        test.expect(energy(0) == 512 && port(0).amount() == 0, "flowing lava is never counted as a bucket");
    }

    private void cut() {
        Blocks.place(world, x + 2, y, z, "air", Direction.UP);
        for (int i = 0; i <= 4; i++) {
            set(i, LAVA);
        }
        var power = EnergyLookup.find(world, x, y, z, Direction.UP);
        power.insert(512, false);
        test.when(() -> port(0).amount() > 0, 12, () -> {
            test.expect(!source(4) && source(3), "one stroke starts at the farthest source");
            set(1, null);
            test.later(20, () -> test.expect(source(2) && source(3) && !source(0) && port(0).amount() == 2_000,
                "removing a connecting source invalidates the old route without draining detached lava"));
        });
    }
}
