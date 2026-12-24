package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import java.util.List;
import org.bson.BsonString;
import static com.hytaleinfinite.api.world.Direction.*;

/** Inlet, holding, burner and return tray are separate. Run the factory without a player. */
record GeneratorContainerTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> FUELS = List.of("CrudeOil", "HeavyOil", "Naphtha", "Biofuel", "Diesel",
        "Turbofuel", "Lava", "SheolFire");

    void schedule() {
        for (int i = 0; i < FUELS.size(); i++) {
            var rig = new Rig(x + 3 + i % 4 * 7, z + 5 + i / 4 * 11, FUELS.get(i));
            test.step(2, rig::place);
            test.step(11, rig::assemble);
            int ready = 7 * world.getTps() + 17;
            test.step(ready, rig::hold);
            test.step(ready + 8, rig::load);
            test.step(ready + 13, rig::collect);
            test.step(ready + 18, rig::blocked);
            test.step(ready + 27, rig::partial);
            test.step(ready + 34, rig::released);
            test.step(ready + 39, rig::burn);
            test.step(ready + 47, rig::progress);
        }
    }

    private final class Rig {
        final int a, b;
        final String liquid;
        final boolean large;
        boolean supported;
        double progress;

        Rig(int a, int b, String liquid) {
            this.a = a;
            this.b = b;
            this.liquid = liquid;
            large = Generator.liquidSeconds(liquid) > 0;
        }

        ItemStack can() { return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid); }
        ItemPort items() { return ItemLookup.find(world, a, y, b, NORTH); }
        FluidPort tank() { return FluidLookup.find(world, a, y, b, SOUTH); }
        MachineModule control() { return MachineModule.at(world, a, y - 1, b); }
        boolean select(ControlMode mode) { return control() != null && control().select(world, a, y - 1, b, mode); }
        int signal() {
            var source = com.hytaleinfinite.api.signal.SignalOutputs.source(Blocks.type(world, a, y - 1, b));
            return source == null ? -1 : source.sample(world, a, y - 1, b).level();
        }
        long energy() {
            return large ? Generators.at(world, a, y, b).getAmount() : CompactGenerators.at(world, a, y, b).getAmount();
        }
        SimpleItemContainer fuel() {
            return large ? Generators.at(world, a, y, b).fuel() : CompactGenerators.at(world, a, y, b).fuel();
        }

        void place() { test.place(a, y, b, large ? "Circuitry_Large_Generator" : CompactGenerators.LAVA, UP); }
        void assemble() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }
        void hold() {
            test.expect(Assemblies.isReady(world, a, y, b)
                && Blocks.place(world, a, y - 1, b, "Circuitry_Control_Module", ModulePlacement.rotation(UP)),
                liquid + " assembles with a real run-high gate");
        }
        void load() {
            var p = items();
            var reservoir = PortableTank.unpack(new ItemStack(PortableTank.LARGE));
            reservoir.insert(liquid, 3750, false);
            var data = PortableTank.CODEC.encode(reservoir, new ExtraInfo()).asDocument();
            data.put("Valve", new BsonString("Off"));
            var shut = PortableTank.CODEC.decode(data, new ExtraInfo());
            test.expect(p != null && p.insert(new ItemStack(FluidContainers.WATER), true) == 0
                    && p.insert(shut.packed(), false) == 0 && p.insert(new ItemStack(PortableTank.SMALL), false) == 0
                    && fuel().isEmpty(), liquid + " rejects water, empty and closed reservoirs");
            test.expect(p != null && p.insert(reservoir.packed(), true) == 1 && fuel().isEmpty(),
                liquid + " takes a portable source without mutating it during preview");
            supported = test.expect(p != null && p.insert(can(), true) == 1 && tank().amount() == 0 && fuel().isEmpty()
                && p.insert(can(), false) == 1 && p.canExtract(), liquid + " accepts one filled container from an item port");
            if (supported) test.expect(select(ControlMode.INPUT_1) && signal() > 0 && select(ControlMode.OUTPUT_1)
                && signal() == 0 && select(ControlMode.HIGH), liquid + " reads queued fuel independently of the return tray");
        }
        void collect() {
            if (!supported) return;
            var result = items().extract(64, s -> true, true);
            test.expect(tank().amount() == 1_000 && tank().fluid().equals(liquid) && energy() == 0 && fuel().isEmpty()
                && FluidContainers.empty(result) && result.getQuantity() == 1 && select(ControlMode.INPUT_1) && signal() == 0
                && select(ControlMode.OUTPUT_1) && signal() > 0 && select(ControlMode.HIGH),
                liquid + " moves one whole dose to the tank while paused and leaves exactly one empty");
            if (large) {
                var g = Generators.at(world, a, y, b);
                var copy = Generator.CODEC.decode(Generator.CODEC.encode(g, new ExtraInfo()), new ExtraInfo());
                test.expect(copy != null && copy.port(null).extract(1, FluidContainers::empty, false) != null
                    && copy.port(null).extract(1, s -> true, false) == null && copy.liquid().amount() == 1000
                    && g.clone().port(null).extract(1, FluidContainers::empty, true) != null,
                    liquid + " keeps its return and liquid independently through save and clone");
            }
            var partial = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
            partial.insert(liquid, 3_700, false);
            supported = test.expect(items().insert(partial.packed(), false) == 1, liquid + " queues a partly filled reservoir");
        }
        void blocked() {
            if (!supported) return;
            var held = PortableTank.unpack(fuel().getItemStack((short) 0));
            test.expect(tank().amount() == 1_000 && energy() == 0 && held != null && held.amount() == 3700
                && FluidContainers.empty(items().extract(1, s -> true, false)), liquid + " waits for return space before draining");
        }
        void partial() {
            if (!supported) return;
            var result = items().extract(1, s -> true, false);
            var tank = ItemStack.isEmpty(result) ? null : PortableTank.unpack(result);
            test.expect(tank != null && tank.fluid().equals(liquid) && tank.amount() == 700 && tank.capacity() == PortableTank.STANDARD
                && tank().amount() == 4000 && fuel().isEmpty() && items().extract(1, s -> true, false) == null,
                liquid + " returns the same reservoir with only its undelivered 700 mB");
            test.expect(items().insert(can(), false) == 1, liquid + " queues one final whole measure");
        }
        void released() {
            if (!supported) return;
            test.expect(can().equals(fuel().getItemStack((short) 0)) && tank().amount() == 4000
                && items().extract(1, s -> true, true) == null && energy() == 0 && select(ControlMode.LOW),
                liquid + " full buffer holds the container intact, then run-low releases the burner");
        }
        void burn() {
            if (!supported) return;
            var reading = SignalReadings.read(world, a, y, b, Kind.PROGRESS);
            progress = reading == null ? -1 : reading.fraction();
            test.expect(energy() > 0 && tank().amount() == 3900 && can().equals(fuel().getItemStack((short) 0))
                && select(ControlMode.ACTIVE) && signal() == 15 && progress > 0 && progress < 1 && select(ControlMode.PROGRESS)
                && signal() == reading.level(), liquid + " exports a separate live cycle reading without splitting a canister");
        }
        void progress() {
            if (!supported) return;
            var reading = SignalReadings.read(world, a, y, b, Kind.PROGRESS);
            test.expect(reading != null && reading.fraction() > progress && signal() == reading.level(),
                liquid + " progress advances independently of active state");
        }
    }
}
