package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import org.joml.Vector3i;

/** Power, upgrades and breaking a built part on a working two-storey battery. */
record LargeBatteryTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String CELL = "Circuitry_Battery_Cell";

    private void put(int dx, int dy, int dz, String item) {
        test.place(x + dx, y + dy, z + dz, item, Direction.UP);
    }

    private Battery bank() {
        return Batteries.at(world, x, y, z);
    }

    private void waitFor(String state) {
        test.expect(state.equals(Blocks.state(world, x, y, z)) && !Assemblies.isReady(world, x, y, z)
            && EnergyLookup.find(world, x, y, z, null) == null, "bank remains disconnected in " + state);
    }

    @SuppressWarnings("deprecation")
    int schedule() {
        screens.largeBattery = new Vector3i(x, y, z);
        test.step(0, () -> {
            for (int dx = -1; dx <= 7; dx++) {
                for (int dy = 0; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 3; dz++) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        });
        test.step(2, () -> {
            test.expect(Blocks.place(world, x, y, z, Batteries.LARGE, RotationTuple.NONE), "place a large battery");
            test.expect(Blocks.place(world, x, y, z + 2, Batteries.LARGE, RotationTuple.NONE), "place its neighbour");
            for (var r : RotationTuple.VALUES) {
                if (Blocks.rotate(r, 0, 1, 0).y == 1 && Blocks.rotate(r, 1, 0, 0).z == 1) {
                    test.expect(Blocks.place(world, x + 6, y, z, Batteries.LARGE, r), "turn the third battery");
                    break;
                }
            }
        });
        test.step(5, () -> {
            test.expect(Assemblies.of(world).missing(x, y, z).size() == 3, "three parts complete a large battery");
            put(1, 0, 0, FRAME);
            put(0, 1, 0, CELL);
            put(1, 0, 2, FRAME);
            put(0, 1, 2, CELL);
            put(1, 1, 2, CELL);
            put(6, 0, 1, FRAME);
            put(6, 1, 0, CELL);
            put(6, 1, 1, CELL);
            put(5, 1, 1, Batteries.CAPACITOR);
        });
        test.step(9, () -> {
            waitFor(Blocks.DEFAULT_STATE);
            put(1, 1, 0, CELL);
        });
        test.step(15, () -> waitFor(Assembly.FIT));
        test.step(72, () -> waitFor(Assembly.UNFOLD));
        test.step(175, this::ready);
        test.step(185, this::expanded);
        test.step(195, () -> {
            var next = Batteries.at(world, x, y, z + 2);
            test.expect(bank().expansionMask() == 255 && Integer.bitCount(next.expansionMask()) == 1,
                "a capacitor mounted between two banks fits only the bank it faces");
            put(0, 0, 2, "air");
        });
        test.step(210, () -> {
            test.expect(bank().expansionMask() == 255 && bank().getCapacity() == 36_000_000,
                "all eight sockets fit across two faces");
            bank().setEnergy(36_000_000);
            bank().setOutputLimit(0);
            put(-1, 1, 0, "Circuitry_Battery");
        });
        test.step(220, () -> {
            test.expect("Charge_8".equals(Blocks.state(world, x, y, z))
                && bank().getAmount() == 36_000_000 && bank().extract(1, false) == 0,
                "a zero output limit keeps a full bank full");
            put(1, 1, -1, "air");
        });
        test.step(230, () -> {
            test.expect(bank().getAmount() == 36_000_000 && bank().insert(1, false) == 0
                && Inspector.inspect(world, x, y, z).stream().anyMatch(line -> line.contains("34,000,000")),
                "unplugging at full charge preserves the surplus and reports the new charging threshold");
            bank().setOutputLimit(375);
        });
        test.step(300, () -> {
            long delivered = Batteries.at(world, x - 1, y + 1, z).getAmount();
            test.expect(delivered > 0 && delivered <= 71 * 375 && delivered + bank().getAmount() == 36_000_000
                && bank().netSample(0) == -375, "output through an upper part obeys the limit, conserves E and records net flow");
            put(-1, 1, 0, "air");
            put(1, 1, 0, "air");
        });
        test.step(310, () -> {
            waitFor(Blocks.DEFAULT_STATE);
            Battery copy = (Battery) bank().clone();
            test.expect(copy.getAmount() == bank().getAmount() && copy.getAmount() > 34_000_000 && copy.outputLimit() == 375,
                "a stored component retains all charge and the custom output limit");
            Battery saved = Battery.CODEC.decode(Battery.CODEC.encode(bank()));
            saved.copySettingsFrom(bank());
            test.expect(saved.getAmount() == bank().getAmount() && saved.outputLimit() == 375
                && saved.getCapacity() >= saved.getAmount() && saved.insert(1, false) == 0,
                "saving without fitted capacitors preserves the reserve and output setting");
            test.expect(Blocks.isClear(Blocks.type(world, x + 1, y + 1, z + 1))
                && Batteries.CAPACITOR.equals(Blocks.type(world, x, y + 1, z + 1).getId()),
                "removing one cell releases its front attachment and leaves the next cell's capacitor in place");
            put(1, 1, 0, CELL);
        });
        test.step(322, () -> waitFor(Assembly.FIT));
        test.step(380, () -> waitFor(Assembly.UNFOLD));
        test.step(498, () -> {
            test.expect(Assemblies.isReady(world, x, y, z) && bank().expansionMask() == 119
                && bank().getAmount() > 34_000_000, "the rebuilt bank keeps six supported capacitors and its surplus energy");
            test.place(x + 1, y + 1, z - 1, Batteries.CAPACITOR, Direction.NORTH);
            test.place(x + 1, y + 1, z + 1, Batteries.CAPACITOR, Direction.SOUTH);
        });
        test.step(510, () -> {
            test.expect(Assemblies.isReady(world, x, y, z) && bank().getAmount() > 34_000_000
                && bank().expansionMask() == 255, "rebuilding restores the reserve and all sockets");
            bank().setOutputLimit(100_000);
            test.expect(bank().outputLimit() == 25_000, "output cannot exceed the hardware limit");
            bank().setEnergy(36_000_000);
        });
        return 520;
    }

    private void ready() {
        test.expect(Assembly.BUILT.equals(Blocks.state(world, x, y, z)) && bank().getCapacity() == 20_000_000
            && Blocks.base(world, x + 1, y + 1, z) == BlockPos.pack(x, y, z), "a built empty bank exposes its four parts");
        var throughTop = EnergyLookup.find(world, x + 1, y + 1, z, Direction.UP);
        var output = EnergyLookup.find(world, x, y, z, Direction.WEST);
        test.expect(throughTop.canInsert() && !throughTop.canExtract() && output.canExtract() && !output.canInsert(),
            "only the amber end exports by default");
        test.expect(throughTop.insert(40_000, true) == 25_000 && bank().getAmount() == 0
            && throughTop.insert(15_000, false) == 15_000 && bank().insert(15_000, false) == 10_000
            && output.extract(99_000, false) == 25_000 && bank().getAmount() == 0, "all ports share one budget per direction");
        var turned = Batteries.at(world, x + 6, y, z);
        test.expect(turned.expansionMask() == 8 && EnergyLookup.find(world, x + 6, y, z, Direction.NORTH).canExtract(),
            "turning the machine turns the sockets and output with it");
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                put(dx, dy, -1, Batteries.CAPACITOR);
            }
        }
    }

    private void expanded() {
        test.expect(bank().expansionMask() == 240 && bank().getCapacity() == 28_000_000
            && bank().insert(99_000, false) == 33_000 && bank().extract(99_000, true) == 25_000,
            "four rear capacitors increase storage and charging speed only");
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                test.place(x + dx, y + dy, z + 1, Batteries.CAPACITOR, Direction.SOUTH);
            }
        }
        put(0, 0, 3, Batteries.CAPACITOR);
    }
}
