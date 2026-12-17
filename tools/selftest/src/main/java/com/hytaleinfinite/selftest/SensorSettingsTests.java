package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.monitor.MachineReader;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.ui.ThresholdPage;
import com.hytaleinfinite.signals.SignalPlacement;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two independent rigs for exact switching boundaries, measurement selection and the live drawer. */
record SensorSettingsTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String DISPLAY = "Signals_Display";

    int schedule(int start) {
        test.step(0, () -> {
            for (int i = 0; i <= 3; i++) {
                for (int j = 0; j <= 6; j++) {
                    Blocks.place(world, x + i, y, z + j, "air", UP);
                }
            }
            Fluids.set(world, x, y - 1, z + 5, null, 0);
        });
        test.step(start, this::place);
        test.step(start + 5, this::fill);
        test.step(start + 10, this::almostHigh);
        test.step(start + 15, this::high);
        test.step(start + 20, this::almostLow);
        test.step(start + 25, this::low);
        test.step(start + 30, this::almostFull);
        test.step(start + 35, this::full);
        test.step(start + 40, this::lost);
        test.step(start + 45, this::reattached);
        return start + 46;
    }

    private ThresholdSwitch sensor() { return ThresholdSwitch.at(world, x + 1, y, z); }
    private FluidPort tank() { return FluidLookup.find(world, x, y, z, UP); }
    private MachineReader reader() { return MachineReader.at(world, x + 1, y, z + 5); }
    private Kind cycle() { return reader().cycle(world, x + 1, y, z + 5); }
    private int output(int dz) { return SignalInputs.level(world, x + 2, y, z + dz); }

    private void place() {
        test.place(x, y, z, TANK, UP);
        test.expect(Blocks.place(world, x, y, z + 1, "Signals_Comparator", SignalPlacement.along(0, 1)),
            "point a comparator away from the same tank");
        test.place(x, y, z + 2, DISPLAY, UP);
        test.place(x + 1, y, z, "Kinetic_Threshold_Switch", WEST);
        test.place(x + 2, y, z, DISPLAY, UP);
        test.place(x, y, z + 5, "Circuitry_Fluid_Pump", UP);
        test.place(x + 1, y, z + 5, "Circuitry_Machine_Reader", WEST);
        test.place(x + 2, y, z + 5, DISPLAY, UP);
        test.expect(new SignalOutputs.Output(42, EAST).level() == 15
            && new SignalOutputs.Output(-1, null).level() == 0, "shared signal outputs clamp to the usable range");
    }

    private void fill() {
        test.expect(sensor().low() == 25 && sensor().high() == 75 && sensor().kind() == Kind.AUTO
            && sensor().reading().kind() == Kind.FLUID && !sensor().powered(), "an empty tank selects fluid with the default limits");
        tank().insert("Water", 191_999, false);
        var energy = EnergyLookup.find(world, x, y, z + 5, UP);
        for (int i = 0; i < 10; i++) {
            energy.insert(1_000, false);
        }
        test.expect(reader().mode() == Kind.AUTO && cycle() == Kind.FLUID, "the reader skips an unsupported inventory");
    }

    private void almostHigh() {
        test.expect(output(0) == 0 && !sensor().latched(), "one mB below the high limit keeps the output off");
        tank().insert("Water", 1, false);
        test.expect(output(5) == 0 && cycle() == Kind.ENERGY, "switch from the empty pump buffer to its energy");
    }

    private void high() {
        test.expect(output(0) == 15 && sensor().latched(), "the upper limit is inclusive");
        tank().extract("Water", 127_999, false);
        MachineReader saved = MachineReader.CODEC.decode(MachineReader.CODEC.encode(reader(), new ExtraInfo()), new ExtraInfo());
        test.expect(output(5) == 8 && saved.mode() == Kind.ENERGY && "Energy2".equals(Blocks.state(world, x + 1, y, z + 5)),
            "half charge gives eight, two bars and a saved energy setting");
        test.expect(cycle() == Kind.ACTIVITY, "activity follows energy on a pump");
    }

    private void almostLow() {
        ThresholdSwitch saved = ThresholdSwitch.CODEC.decode(ThresholdSwitch.CODEC.encode(sensor(), new ExtraInfo()), new ExtraInfo());
        test.expect(output(0) == 15 && saved.latched(), "the latch survives saving one mB above the low limit");
        tank().extract("Water", 1, false);
        test.expect(output(5) == 0 && cycle() == Kind.AUTO, "an idle charged pump reports no work and cycles back to Auto");
        test.expect(Fluids.set(world, x, y - 1, z + 5, "Water_Source", 1), "provide water to start the pump");
        cycle();
        cycle();
        cycle();
    }

    private void low() {
        test.expect(output(0) == 0 && !sensor().latched(), "the lower limit is inclusive");
        sensor().configure(0, 100, false, Kind.FLUID);
        tank().insert("Water", 191_999, false);
    }

    private void almostFull() {
        test.expect(SignalInputs.level(world, x, y, z + 2) == 14, "a comparator can read a nearly full tank directly");
        var fluid = SignalReadings.read(world, x, y, z, Kind.AUTO);
        test.expect(output(0) == 0 && fluid.level() == 14 && fluid.percent() == 99, "a nearly full tank cannot trip a full-only switch");
        test.expect(output(5) == 15 && SignalInputs.level(world, x, y, z + 5) == 0, "activity lights the display without pausing its own pump");
        tank().insert("Water", 1, false);
    }

    private void full() {
        test.expect(SignalInputs.level(world, x, y, z + 2) == 15, "a direct tank comparator reaches fifteen only when full");
        test.expect(output(0) == 15 && sensor().reading().percent() == 100, "the very last mB trips the full-only switch");
        sensor().configure(25, 75, true, Kind.AUTO);
        test.place(x, y, z, "air", UP);
    }

    private void lost() {
        test.expect(output(0) == 0 && sensor().reading() == null, "an inverted threshold loses power when its target disappears");
        test.place(x, y, z, TANK, UP);
        Fluids.set(world, x, y - 1, z + 5, null, 0);
    }

    private void reattached() {
        test.expect(output(0) == 15 && sensor().inverted(), "replacing the tank reactivates the inverted low signal");
        sensor().configure(25, 75, false, Kind.AUTO);
    }

    private ThresholdPage page(PretendPlayer player) {
        return ThresholdPage.open(player.ref(), BlockModule.getBlockEntity(world, x + 1, y, z));
    }

    void use(ScreenTests screens, PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var old = bar.getInventory().getItemStack(slot);
        ThresholdPage drawer = page(player);
        screens.checkFeed("a threshold switch", drawer, false);
        player.open(drawer);
        test.later(3, () -> {
            player.click("HighMinus");
            player.click("LowMore");
            player.click("Invert");
        });
        test.later(7, () -> {
            test.expect(sensor().low() == 35 && sensor().high() == 74 && sensor().inverted()
                && "35%".equals(player.text("Low")) && "74%".equals(player.text("High")) && output(0) == 15,
                "the live threshold drawer sets both limits and inverts the output");
            screens.checkFeed("an active threshold switch", page(player), true);
            player.click("Kind");
        });
        test.later(11, () -> {
            test.expect(sensor().kind() != Kind.AUTO, "the drawer selects a measurement");
            player.click("Reset");
        });
        test.later(15, () -> {
            test.expect(sensor().kind() == Kind.AUTO && !sensor().inverted() && sensor().low() == 25
                && sensor().high() == 75 && output(0) == 0, "reset restores both limits and the default signal");
            if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
            bar.getInventory().setItemStackForSlot(slot, new ItemStack("Ingredient_Stick"), false);
            player.click("Units");
            player.click("Sample");
            player.click("Step");
            player.click("HighMore");
        });
        test.later(19, () -> {
            test.expect(sensor().filtered() && sensor().unit() == ThresholdSwitch.Unit.ITEMS
                && sensor().low() == 64 && sensor().high() == 228 && "228".equals(player.text("High"))
                && bar.getInventory().getItemStack(slot).getQuantity() == 1,
                "the threshold drawer copies the held sample, selects item units and applies a tenfold step");
            player.click("Clear");
            player.click("Reset");
        });
        test.later(23, () -> {
            test.expect(!sensor().filtered() && sensor().unit() == ThresholdSwitch.Unit.PERCENT && sensor().low() == 25,
                "clear and reset restore the percentage switch");
            bar.getInventory().setItemStackForSlot(slot, old, false);
            if (active < 0) bar.setActiveSlot(active, ref, store);
            player.click(BlockScreen.CLOSE);
        });
        test.later(26, then);
    }
}
