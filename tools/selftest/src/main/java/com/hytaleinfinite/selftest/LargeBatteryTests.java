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
        BatterySocketTests.schedule(test, world, screens.largeBattery);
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
            put(4, 0, 3, Batteries.HIGH_CAPACITY);
            put(3, 0, 3, "Signals_Constant");
            test.expect(Blocks.place(world, x + 6, y, z, Batteries.LARGE, RotationTuple.NONE), "place the north-output battery");
            for (var r : RotationTuple.VALUES) {
                if (Blocks.rotate(r, 0, 1, 0).y == 1 && Blocks.rotate(r, 0, 0, 1).x == 1) {
                    test.expect(Blocks.place(world, x, y, z, Batteries.LARGE, r), "place a west-output battery");
                    test.expect(Blocks.place(world, x, y, z + 2, Batteries.LARGE, r), "place its neighbour");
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
        test.step(25, () -> {
            var cell = Batteries.at(world, x + 4, y, z + 3);
            test.expect(cell.insert(1_000, false) == 1_000 && cell.extract(1_000, false) == 0
                && cell.getAmount() == 1_000, "a signal pauses battery output without blocking charging");
            put(3, 0, 3, "air");
        });
        test.step(45, () -> {
            test.expect(Batteries.at(world, x + 4, y, z + 3).extract(1_000, false) == 1_000,
                "removing the signal releases the stored charge");
            put(4, 0, 3, "air");
        });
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
            history(copy);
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
            test.expect(bank().outputLimit() == 41_000, "eight capacitors raise the hardware output limit");
            bank().setEnergy(36_000_000);
        });
        return 520;
    }

    private void history(Battery copy) {
        var basic = new Battery();
        test.expect(basic.insert(1_500, false) == 1_000 && basic.insert(1_500, false) == 1_000
                && basic.extract(1_500, false) == 1_000 && basic.extract(1_500, false) == 1_000,
            "a basic Battery retains its per-transfer limits when history is enabled");
        basic.advance(1f / 30, false);
        var simple = basic.history().reading();
        test.expect(simple.input() == 2_000 && simple.output() == 2_000 && simple.inserts() == 2,
            "the basic Battery records both transfers in a single tick without netting them together");
        copy.setEnergy(0);
        copy.insert(18_000, false);
        for (int i = 0; i < 30 * 60 * 30; i++) {
            copy.advance(1f / 30, false);
        }
        test.expect(copy.netSample(1799) == 600 && copy.netSample(1740, 60) == 10 && copy.netSample(0) == 0,
            "the oldest minute includes the first second of a half hour of battery history");
        for (int i = 0; i < 30; i++) copy.advance(1f / 30, false);
        test.expect(copy.netSample(1799) == 0 && copy.netSample(1800) == 0, "old samples expire after thirty minutes");
        for (int rate : new int[]{20, 30, 60}) {
            var meter = (Battery) copy.clone();
            meter.setOutputLimit(500);
            meter.setEnergy(100_000);
            for (int i = 0; i < rate; i++) {
                meter.insert(1_000, true);
                meter.extract(500, true);
                meter.insert(400, false);
                meter.extract(400, false);
                meter.advance(1f / rate, false);
            }
            var frozen = meter.history().snapshot();
            var flow = frozen.sample(0, 60);
            var rates = frozen.reading();
            test.expect(meter.inPerTick() == 400 && meter.outPerTick() == 400,
                "the battery's live In and Out labels also average exactly one second at " + rate + " TPS");
            test.expect(rates.inserts() == 1 && rates.input() == 400 && rates.output() == 400
                    && rates.peakIn() == 400 && rates.peakOut() == 400 && rates.averageIn() == 400 && rates.averageOut() == 400,
                "battery previews never inflate live totals, insertion counts or peaks at " + rate + " TPS");
            test.expect(frozen.size() == 1 && flow.ticks() == rate && flow.stored() == 100_000
                && flow.incoming() == 400 && flow.outgoing() == 400 && flow.net() == 0,
                "equal real input and output remain visible after one second at " + rate + " TPS");
            for (int i = 0; i < rate; i++) {
                meter.extract(300, false);
                meter.advance(1f / rate, false);
            }
            var minute = meter.history().sample(0, 60);
            var live = meter.history().reading();
            test.expect(meter.inPerTick() == 0 && meter.outPerTick() == 300,
                "all old input expires from the battery labels after one idle input second at " + rate + " TPS");
            meter.insert(rate, false);
            test.expect(meter.inPerTick() == 1 && meter.outPerTick() == Math.round(3000f * (rate - 1) / rate) / 10f,
                "the first live transfer replaces the oldest completed tick on both labels at " + rate + " TPS");
            test.expect(rates.equals(frozen.reading()) && live.input() == 0 && live.peakIn() == 0
                    && live.output() == 300 && live.peakOut() == 300 && live.averageOut() == 300 && live.inserts() == 0,
                "the rolling meter expires old peaks and Pause keeps its own readings at " + rate + " TPS");
            test.expect(minute.stored() == 100_000 - 300L * rate && minute.incoming() == 200
                && minute.outgoing() == 350 && minute.net() == -150 && frozen.size() == 1
                && frozen.sample(0, 1).stored() == 100_000,
                "an incomplete minute uses actual ticks and a paused snapshot stays put at " + rate + " TPS");
        }
        var changed = (Battery) copy.clone();
        changed.setEnergy(0);
        for (int i = 0; i < 10; i++) {
            changed.insert(200, false);
            changed.advance(1f / 20, false);
        }
        for (int i = 0; i < 30; i++) {
            changed.insert(40, false);
            changed.advance(1f / 60, false);
        }
        var mixed = changed.history().reading();
        test.expect(changed.inPerTick() == 80 && changed.outPerTick() == 0,
            "both live battery labels share the graph's actual forty ticks after acceleration");
        test.expect(mixed.input() == 40 && mixed.averageIn() == 80 && mixed.peakIn() == 200,
            "a mid-second speed change keeps both halves of the measured second");
        var first = changed.history().sample(0, 1);
        test.expect(changed.history().size() == 1 && first.ticks() == 40 && first.received() == 3200
                && first.incoming() == 80 && first.stored() == 3200,
            "a 20 to 60 TPS change closes the chart's first second at its fortieth actual tick");
        for (int i = 0; i < 30; i++) changed.advance(1f / 60, false);
        for (int i = 0; i < 9; i++) changed.advance(1f / 20, false);
        test.expect(changed.history().size() == 1, "slowing to 20 TPS does not close a partial chart second early");
        changed.advance(1f / 20, false);
        var pair = changed.history().sample(0, 2);
        test.expect(changed.history().size() == 2 && pair.ticks() == 80 && pair.incoming() == 40 && pair.received() == 3200,
            "the reverse speed change preserves the two-second totals and the actual tick count");
    }

    private void ready() {
        test.expect(Assembly.BUILT.equals(Blocks.state(world, x, y, z)) && bank().getCapacity() == 20_000_000
            && Blocks.base(world, x + 1, y + 1, z) == BlockPos.pack(x, y, z), "a built empty bank exposes its four parts");
        var throughTop = EnergyLookup.find(world, x + 1, y + 1, z, Direction.UP);
        var output = EnergyLookup.find(world, x, y, z, Direction.WEST);
        test.expect(throughTop.canInsert() && !throughTop.canExtract() && output.canExtract() && !output.canInsert(),
            "only the amber end exports by default");
        var otherTop = EnergyLookup.find(world, x, y + 1, z, Direction.UP);
        test.expect(throughTop.insert(40_000, true) == 25_000 && bank().getAmount() == 0
            && throughTop.insert(15_000, false) == 15_000
            && EnergyLookup.find(world, x + 1, y + 1, z, Direction.UP).insert(15_000, false) == 10_000
            && throughTop.insert(1, true) == 0 && otherTop.insert(40_000, false) == 25_000
            && output.extract(99_000, false) == 25_000 && output.extract(1, false) == 0 && bank().getAmount() == 25_000,
            "each input has its own budget and the whole bank respects the chosen output limit");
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
            && bank().insert(99_000, false) == 33_000 && bank().extract(99_000, true) == 33_000,
            "four rear capacitors increase storage, charging and output speed");
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                test.place(x + dx, y + dy, z + 1, Batteries.CAPACITOR, Direction.SOUTH);
            }
        }
        put(0, 0, 3, Batteries.CAPACITOR);
    }
}
