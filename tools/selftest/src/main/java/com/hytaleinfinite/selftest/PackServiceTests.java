package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;
import static com.hytaleinfinite.circuitry.equipment.Equipment.DRILL;
import static com.hytaleinfinite.circuitry.equipment.Equipment.HARNESS;
import static com.hytaleinfinite.circuitry.equipment.Equipment.VECTOR;

/** A real socket, a short supply in each line, and a neighbouring receiver. */
record PackServiceTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FUEL = "Turbofuel";
    private static final short SLOT = 0;

    void schedule() {
        test.step(90, this::start);
        test.step(91, this::stroke);
        test.step(95, this::stall);
        test.step(99, this::lastDrops);
        test.step(103, this::collect);
        test.step(107, this::powerStall);
        test.step(111, this::finish);
        test.step(115, this::output);
        test.step(119, this::checkOutput);
        test.step(123, this::measure);
        test.step(127, this::bucket);
        test.step(131, this::tankard);
    }

    private ChargeStation pad() { return ChargeStations.at(world, x, y, z); }

    private void start() {
        var pad = pad();
        pad.fluidPort(null).extract("Water", 185, false);
        pad.setEnergy(6_000);
        var pack = Equipment.fuelled(PackExchangeTests.pack(HARNESS, HARNESS.capacity() - 10_000),
            HARNESS.fuelCapacity() - 250);
        test.expect(pad.inlet().insert(FUEL, 100, false) == 100 && pad.port(UP).insert(pack, false) == 1,
            "start a partly charged, partly fuelled pack with two short supplies");
    }

    private void stroke() {
        var pad = pad();
        var pack = pad.input().getItemStack(SLOT);
        test.expect(Equipment.energy(pack) == HARNESS.capacity() - 5_000 && pad.getAmount() == 1_000
                && Equipment.fuel(pack) == HARNESS.fuelCapacity() - 150 && pad.inlet().amount() == 0,
            "one tick moves both 5,000 E and 100 mB, with neither supply delaying the other");
    }

    private void stall() {
        var pad = pad();
        var saved = ChargeStation.CODEC.encode(pad, new ExtraInfo());
        var loaded = ChargeStation.CODEC.decode(saved, new ExtraInfo()).clone();
        var pack = loaded.input().getItemStack(SLOT);
        test.expect(pad.output().isEmpty() && pad.getAmount() == 0 && loaded.inlet().amount() == 0
                && Equipment.energy(pack) == HARNESS.capacity() - 4_000
                && Equipment.fuel(pack) == HARNESS.fuelCapacity() - 150 && PackExchangeTests.named(pack)
                && saved.asDocument().getInt32("PackService").getValue() == 3
                && saved.equals(ChargeStation.CODEC.encode(loaded, new ExtraInfo())),
            "both pending supplies, exact remainders and a named pack survive save, load and clone");
        loaded.input().removeItemStackFromSlot(SLOT);
        var twin = Equipment.fuelled(PackExchangeTests.pack(HARNESS, Equipment.energy(pack)), Equipment.fuel(pack));
        test.expect(twin.equals(pack) && loaded.port(UP).insert(twin, false) == 1
                && ChargeStation.CODEC.encode(loaded, new ExtraInfo()).asDocument().getInt32("PackService").getValue() == 0,
            "swapping an identical pack between ticks cannot pass on the previous job's supply requirements");
        pad.setEnergy(4_000);
        pad.inlet().insert(FUEL, 53, false);
    }

    private void lastDrops() {
        var pad = pad();
        test.expect(pad.output().isEmpty() && pad.itemEnergy() == HARNESS.capacity() && pad.getAmount() == 0
                && pad.status() == ChargeStation.Status.NEED_FLUID
                && Equipment.fuel(pad.input().getItemStack(SLOT)) == HARNESS.fuelCapacity() - 97,
            "finishing the electric charge does not eject a pack awaiting the last 97 mB");
        pad.inlet().insert(FUEL, 101, false);
    }

    private void collect() {
        var pad = pad();
        var result = pad.port(UP).extract(1, any -> true, false);
        test.expect(PackExchangeTests.intact(PackExchangeTests.pack(HARNESS, HARNESS.capacity()), result,
                    HARNESS.fuelCapacity()) && pad.inlet().amount() == 4 && pad.input().isEmpty()
                && pad.port(UP).extract(1, any -> true, false) == null,
            "return one complete Airframe Harness and leave the unused 4 mB in the station");
        pad.setEnergy(7);
        var vector = Equipment.fuelled(PackExchangeTests.pack(VECTOR, VECTOR.capacity() - 29),
            VECTOR.fuelCapacity() - 4);
        pad.port(UP).insert(vector, false);
    }

    private void powerStall() {
        var pad = pad();
        test.expect(pad.output().isEmpty() && pad.itemEnergy() == VECTOR.capacity() - 22 && pad.getAmount() == 0
                && pad.status() == ChargeStation.Status.NO_ENERGY && pad.inlet().amount() == 0
                && Equipment.fuel(pad.input().getItemStack(SLOT)) == VECTOR.fuelCapacity(),
            "finishing fuel first leaves an electric shortfall in the socket");
        pad.setEnergy(22);
    }

    private void finish() {
        var pad = pad();
        var result = pad.port(UP).extract(1, any -> true, false);
        test.expect(PackExchangeTests.intact(PackExchangeTests.pack(VECTOR, VECTOR.capacity()), result,
                VECTOR.fuelCapacity()) && pad.getAmount() == 0, "an exact 22 E completes the dual service");
        pad.setEnergy(9_000);
        test.expect(BlockSides.setEnergy(world, x, y, z, WEST, SideMode.EXPORT)
                && BlockSides.setEnergy(world, x, y, z, EAST, SideMode.EXPORT),
            "open two faces for deliberate extraction");
        var west = EnergyLookup.find(world, x, y, z, WEST);
        var east = EnergyLookup.find(world, x, y, z, EAST);
        test.expect(west.extract(Long.MAX_VALUE, true) == 5_000 && pad.getAmount() == 9_000
                && west.extract(3_000, false) == 3_000 && east.extract(Long.MAX_VALUE, false) == 2_000
                && west.extract(1, true) == 0 && pad.getAmount() == 4_000,
            "two external consumers share one 5,000 E allowance without charging for simulation");
        pad.setEnergy(0);
    }

    private void output() {
        var pad = pad();
        pad.setEnergy(5_000);
        test.expect(pad.port(UP).insert(new ItemStack(DRILL.id()), false) == 1,
            "insert a drill while an adjacent station asks for power");
    }

    private void checkOutput() {
        var pad = pad();
        var other = ChargeStations.at(world, x + 1, y, z);
        test.expect(other != null && other.getAmount() == 5_000 - DRILL.rate() && pad.itemEnergy() == DRILL.rate()
                && pad.getAmount() == 0, "the socket takes priority and only the remaining budget reaches the neighbour");
        pad.input().removeItemStackFromSlot(SLOT);
        test.expect(pad.inlet().insert("Water", 999, false) == 999
                && pad.port(UP).insert(new ItemStack(LiquidMeasure.BUCKET), false) == 1,
            "supply a standard bucket and less than a bucket of water");
    }

    private void measure() {
        var pad = pad();
        test.expect(pad.output().isEmpty() && pad.inlet().amount() == 999
                && pad.status() == ChargeStation.Status.NEED_FLUID && pad.inlet().insert("Water", 251, false) == 251,
            "a bucket remains empty until the complete 1,000 mB is available");
    }

    private void bucket() {
        var pad = pad();
        test.expect(new ItemStack(LiquidMeasure.WATER).equals(pad.port(UP).extract(1, any -> true, false))
                && pad.inlet().amount() == 250 && pad.port(UP).insert(new ItemStack(LiquidMeasure.TANKARD), false) == 1,
            "a filled bucket leaves exactly one tankard of water");
    }

    private void tankard() {
        var pad = pad();
        test.expect(new ItemStack(LiquidMeasure.MUG).equals(pad.port(UP).extract(1, any -> true, false))
                && pad.inlet().amount() == 0 && pad.input().isEmpty() && pad.output().isEmpty(),
            "the socket fills a 250 mB tankard without a second debit");
    }
}
