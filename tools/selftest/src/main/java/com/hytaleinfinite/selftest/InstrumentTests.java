package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.UUID;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** A pair of radios and a workshop dashboard driven by actual storage, shafts and signal ports. */
record InstrumentTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String DISPLAY = "Signals_Display";
    private static final String CONSTANT = "Signals_Constant";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String LEVER = "Kinetic_Analog_Lever";

    int schedule() {
        // Run between the world-wide quiet checks, since adjusting a transmitter changes the wiring.
        test.step(220, this::clear);
        test.step(223, this::build);
        test.step(230, this::configure);
        test.step(241, this::measure);
        test.step(251, this::remote);
        test.step(261, this::retune);
        test.step(274, this::count);
        test.step(287, this::reset);
        test.step(301, this::unplug);
        test.step(324, this::quiet);
        test.step(330, this::clear);
        return 331;
    }

    private void clear() {
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 10; j++) {
                Blocks.place(world, x + i, y, z + j, "air", UP);
            }
        }
    }

    private void put(int i, int j, String block) {
        test.place(x + i, y, z + j, block, UP);
    }

    private Instrument at(int i, int j) {
        return Instrument.at(world, x + i, y, z + j);
    }

    private void use(int i, int j, boolean crouch) {
        InstrumentUse.adjust(world, x + i, y, z + j, crouch, null, false);
    }

    private void wrench(int i, int j) {
        InstrumentUse.adjust(world, x + i, y, z + j, false, null, true);
    }

    private void tune(int i, int j, int channel, boolean crouch) {
        for (int n = 0; n < 16 && at(i, j).channel() != channel; n++) {
            use(i, j, crouch);
        }
    }

    private void state(int i, int j, String expected, String detail) {
        String actual = Blocks.state(world, x + i, y, z + j);
        test.expect(expected.equals(actual), detail + " · expected " + expected + ", saw " + actual);
    }

    private int signal(int i, int j) {
        return SignalInputs.level(world, x + i, y, z + j);
    }

    private void build() {
        put(0, 0, LEVER);
        put(0, 1, WIRELESS);
        put(2, 0, CONSTANT);
        put(2, 1, WIRELESS);
        put(4, 1, WIRELESS);
        put(4, 2, DISPLAY);
        put(5, 1, DISPLAY);
        put(7, 1, WIRELESS);
        put(7, 2, DISPLAY);

        put(9, 0, "Furniture_Crude_Chest_Small");
        put(9, 1, OBSERVER);
        put(9, 2, LINK);
        test.place(x + 11, y, z, MOTOR, SOUTH);
        put(11, 1, BOARD);
        put(12, 1, BOARD);
        put(14, 1, TUBE);
        put(15, 1, TUBE);
        put(10, 4, LAMP);
        put(10, 5, DISPLAY);

        put(0, 5, "Circuitry_Battery");
        put(0, 6, LINK);
        put(3, 5, "Circuitry_Fluid_Tank");
        put(3, 6, LINK);
        test.expect(Blocks.place(world, x + 4, y, z + 5, OBSERVER, SignalPlacement.along(1, 0)),
            "turn a second observer to face east, with the tank behind it");
        put(5, 5, DISPLAY);
        test.place(x + 6, y, z + 5, MOTOR, SOUTH);
        put(6, 6, CLOCK);
        put(6, 7, LINK);
        put(9, 6, LEVER);
        put(9, 7, LINK);
        put(11, 7, TUBE);
        put(12, 7, TUBE);
        put(14, 7, LAMP);
        put(15, 7, LAMP);
        test.place(x + 2, y, z + 8, MOTOR, SOUTH);
        put(2, 9, LINK);
    }

    private ItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 9, y, z).getItemContainer();
    }

    private void filter(String item) {
        InstrumentUse.adjust(world, x + 9, y, z + 1, false, new ItemStack(item, 1), false);
    }

    private Instrument reload(int i, int j) {
        var data = Instrument.CODEC.encode(at(i, j), new ExtraInfo());
        test.expect(Instrument.CODEC.encode(at(i, j).clone(), new ExtraInfo()).equals(data),
            "copying the instrument keeps its settings at " + i + ", " + j);
        return Instrument.CODEC.decode(data, new ExtraInfo());
    }

    private void configure() {
        Controls.configure(world, x, y, z, 9);
        use(4, 1, false);
        use(7, 1, false);
        tune(7, 1, 2, true);
        chest().setItemStackForSlot((short) 0, new ItemStack(STICK, 34));
        chest().setItemStackForSlot((short) 1, new ItemStack(IRON, 3));
        chest().setItemStackForSlot((short) 2, new ItemStack(STICK, 8));
        filter(STICK);
        KineticSource.set(world, x + 11, y, z, 32);
        tune(0, 6, 2, true);
        tune(3, 6, 3, true);
        tune(6, 7, 4, true);
        tune(9, 7, 5, true);
        tune(11, 7, 5, false);
        tune(2, 9, 7, true);
        for (int n = 0; n < 9; n++) {
            use(9, 7, false);
        }
        for (int i = 14; i <= 15; i++) {
            tune(i, 7, 6, true);
            for (int n = 0; n < 5; n++) {
                wrench(i, 7);
            }
        }
        put(14, 6, CONSTANT);
        var battery = EnergyLookup.find(world, x, y, z + 5, null);
        for (int n = 0; n < 30 && battery.getAmount() < 4321; n++) {
            battery.insert(4321 - battery.getAmount(), false);
        }
        InstrumentUse.adjust(world, x + 4, y, z + 5, false, new ItemStack(FluidContainers.WATER, 1), false);
        var tank = FluidLookup.find(world, x + 3, y, z + 5, null);
        test.expect(tank.insert("Water", 8765, false) == 8765, "fill a tank for the display link");
        int hour = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime().getHour();
        for (int n = 0; n < 24 && at(6, 6).alarm() != hour; n++) {
            use(6, 6, false);
        }
    }

    private void measure() {
        test.expect(signal(4, 2) == 15 && signal(5, 1) == 0 && signal(7, 2) == 0,
            "the strongest wireless sender wins on the receiving face only, with a quiet second channel");
        state(4, 1, "ReceiveOn", "wireless receiver shows reception");
        test.expect(reload(7, 1).channel() == 2, "the receiver keeps its frequency");
        test.expect(at(9, 1).value() == 42 && signal(9, 2) == 15 && STICK.equals(reload(9, 1).filter()),
            "observer sees both matching stacks, skips iron, remembers its filter and powers the link");
        test.expect(chest().getItemStack((short) 0).getQuantity() == 34 && chest().getItemStack((short) 2).getQuantity() == 8,
            "watching the chest takes no items");
        state(9, 2, "On", "link transmits the filtered count");
        state(12, 1, "Value42", "the driven board shows the linked item count");
        state(14, 1, "Value4", "the left tube shows the tens");
        state(15, 1, "Value2", "the right tube shows the units");
        state(10, 4, "Green", "the indicator shows a high reading");
        test.expect(signal(10, 5) == 15, "the indicator drives a circuit from the front");
        test.expect(at(0, 6).value() == 4321 && at(3, 6).value() == 8765 && at(2, 9).value() == 16,
            "linked battery, tank and motor report actual energy, millibuckets and RPM");
        test.expect(at(4, 5).value() == 8765 && signal(5, 5) == 15, "a water sample matches the tank behind a rotated observer");
        InstrumentUse.adjust(world, x + 4, y, z + 5, false, new ItemStack(FluidContainers.LAVA, 1), false);
        var clock = at(6, 6);
        long time = clock.value();
        var output = SignalOutputs.source(Blocks.type(world, x + 6, y, z + 6)).sample(world, x + 6, y, z + 6);
        test.expect(time >= 0 && time <= 2359 && at(6, 7).value() == time && output.face() == DOWN
            && output.level() == (time / 100 == clock.alarm() ? 15 : 0) && reload(6, 6).alarm() == clock.alarm(),
            "the driven clock shares hours and minutes, remembers the alarm and sends it down");
        state(14, 7, "Blue", "the first lamp in a latching bank is selected");
        put(2, 1, "air");
        put(14, 6, "air");
        filter(IRON);
        use(10, 4, false);
        Controls.configure(world, x + 9, y, z + 6, 8);
        var remote = RemoteControl.tuned(new ItemStack(RemoteControl.ITEM, 1), 2);
        RemoteControl.press(world, BlockPos.pack(x + 7 + 256, y, z + 1), new UUID(0, 1), remote);
    }

    private void remote() {
        test.expect(signal(4, 2) == 9 && signal(7, 2) == 0, "breaking a transmitter restores the quieter signal, distant handset out of range");
        state(15, 1, "Value3", "a new observer filter reaches the tube");
        test.expect(at(4, 5).value() == 0 && signal(5, 5) == 0 && FluidLookup.find(world, x + 3, y, z + 5, null).amount() == 8765,
            "a different canister rejects the water without draining it");
        state(10, 4, Blocks.DEFAULT_STATE, "a minimum of five rejects three");
        test.expect(at(9, 7).count() == 1 && at(12, 7).value() == 1, "one long pulse counts once across the whole row");
        state(14, 7, "Blue", "the selected lamp stays on after release");
        put(15, 6, CONSTANT);
        var original = new ItemStack(RemoteControl.ITEM, 1);
        var remote = RemoteControl.tuned(original, 2);
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(remote, new ExtraInfo()), new ExtraInfo());
        test.expect(RemoteControl.channel(saved) == 2 && RemoteControl.channel(original) == 1,
            "each remote keeps its own frequency after saving");
        RemoteControl.press(world, BlockPos.pack(x, y, z), new UUID(0, 2), saved);
        RemoteControl.press(world, BlockPos.pack(x - 300, y, z), new UUID(0, 3), saved);
        Controls.configure(world, x + 9, y, z + 6, 0);
        use(12, 1, false);
        use(14, 1, false);
    }

    private void retune() {
        test.expect(signal(7, 2) == 15 && signal(4, 2) == 9, "a nearby player's remote powers only channel two");
        state(11, 1, "Value43", "turning one board tunes both to the battery's thousands and hundreds");
        state(12, 1, "Value21", "battery tens and units");
        state(14, 1, "Value2", "short row shows trailing digits");
        test.expect(Inspector.inspect(world, x + 15, y, z + 1).stream().anyMatch(line -> line.contains("4,321")),
            "the probe shows the whole reading even on a short row");
        state(14, 7, Blocks.DEFAULT_STATE, "another edge releases the last latch");
        state(15, 7, "Blue", "the second lamp is selected");
        Controls.configure(world, x + 9, y, z + 6, 11);
        use(11, 1, false);
        KineticSource.set(world, x + 11, y, z, 16);
        chest().clear();
    }

    private void count() {
        test.expect(at(9, 1).output() == 0 && signal(9, 2) == 0, "observer drops its output after the last matching stack leaves");
        state(11, 1, Blocks.DEFAULT_STATE, "the board goes blank below 30 RPM");
        state(12, 7, "Value2", "two separate rising edges count twice");
        var saved = reload(9, 7);
        test.expect(saved.count() == 2 && saved.mode() == Instrument.Mode.PULSES && saved.channel() == 5,
            "counter settings and count survive saving");
        wrench(9, 7);
        KineticSource.set(world, x + 11, y, z, -32);
    }

    private void reset() {
        test.expect(at(9, 7).count() == 0 && at(12, 7).value() == 0, "reset during a held input does not count a fresh edge");
        state(11, 1, "Value87", "reverse drive restores the board with the tank reading");
        state(12, 1, "Value65", "the four digits come from one source");
        put(3, 6, "air");
        put(0, 6, "air");
        put(15, 0, CONSTANT);
        put(6, 5, "air");
    }

    private void unplug() {
        state(11, 1, Blocks.DEFAULT_STATE, "removing the display link clears its row");
        state(14, 1, "Value1", "unlinked tubes read their rear signal together");
        state(15, 1, "Value5", "unlinked tubes show fifteen");
        test.expect(at(6, 6).value() == -1 && at(6, 6).output() == 0, "a stopped clock stops the alarm");
        put(0, 0, "air");
    }

    private void quiet() {
        test.expect(signal(4, 2) == 0 && signal(7, 2) == 0, "both a broken feed and an expired remote leave their receivers off");
    }
}
